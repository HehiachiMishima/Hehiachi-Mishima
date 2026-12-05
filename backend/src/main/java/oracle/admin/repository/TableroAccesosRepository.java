package oracle.admin.repository;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import oracle.common.support.Listas;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Lecturas y escrituras en lote de los tableros de accesos (roles de un
 * usuario, permisos de un rol y ajustes individuales). Cada tablero sale de
 * UNA consulta y cada lote es una sentencia por tipo de cambio: los ids
 * viajan como un solo parametro bigint[] (= ANY / unnest).
 */
@Repository
public class TableroAccesosRepository {

    /** Rol con lo necesario para dibujarlo y decidir si el actor puede darlo. */
    public record FilaRol(Long id, String nombre, String descripcion, boolean activo, boolean asignado,
                          int usuarios, List<String> permisosActivos, List<String> permisosInactivos) {
    }

    /** Permiso visto desde un usuario: roles activos que se lo dan y su ajuste individual. */
    public record FilaPermisoUsuario(Long id, String nombre, String descripcion, boolean activo,
                                     List<String> roles, Boolean excepcion) {
    }

    /** Permiso visto desde un rol: si lo tiene y en cuantos roles esta. */
    public record FilaPermisoRol(Long id, String nombre, String descripcion, boolean activo, boolean asignado,
                                 int roles) {
    }

    /** Lo minimo de un permiso para validar un lote y auditarlo. */
    public record PermisoBasico(Long id, String nombre) {
    }

    private static final String ROLES = """
            SELECT r.id, r.nombre, r.descripcion, r.activo,
                   EXISTS (SELECT 1 FROM usuarios_roles ur
                           WHERE ur.usuario_id = ? AND ur.rol_id = r.id) AS asignado,
                   (SELECT count(*) FROM usuarios_roles ur WHERE ur.rol_id = r.id) AS usuarios,
                   COALESCE(array_agg(p.nombre::text ORDER BY p.nombre) FILTER (WHERE p.activo),
                            '{}'::text[]) AS activos,
                   COALESCE(array_agg(p.nombre::text ORDER BY p.nombre) FILTER (WHERE NOT p.activo),
                            '{}'::text[]) AS inactivos
            FROM roles r
            LEFT JOIN roles_permisos rp ON rp.rol_id = r.id
            LEFT JOIN permisos p ON p.id = rp.permiso_id
            """;

    private static final RowMapper<FilaRol> FILA_ROL = (rs, n) -> new FilaRol(
            rs.getLong("id"),
            rs.getString("nombre"),
            rs.getString("descripcion"),
            rs.getBoolean("activo"),
            rs.getBoolean("asignado"),
            rs.getInt("usuarios"),
            textos(rs.getArray("activos")),
            textos(rs.getArray("inactivos")));

    private final JdbcTemplate jdbc;

    public TableroAccesosRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ roles de un usuario

    /** Catalogo de roles marcando los del usuario, con sus permisos activos e inactivos. */
    public List<FilaRol> rolesParaUsuario(Long usuarioId) {
        return jdbc.query(ROLES + " GROUP BY r.id ORDER BY r.nombre LIMIT ?", FILA_ROL,
                usuarioId, Listas.MAX_FILAS);
    }

    /** Los roles pedidos en un lote (los que no existen no vuelven). */
    public List<FilaRol> rolesPorId(Long usuarioId, Collection<Long> ids) {
        return jdbc.query(ROLES + " WHERE r.id = ANY (?) GROUP BY r.id ORDER BY r.nombre", FILA_ROL,
                usuarioId, arreglo(ids));
    }

    public Set<Long> rolesAsignados(Long usuarioId) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT rol_id FROM usuarios_roles WHERE usuario_id = ?", Long.class, usuarioId));
    }

    public void agregarRoles(Long usuarioId, Collection<Long> rolIds, Long actor) {
        jdbc.update("""
                INSERT INTO usuarios_roles (usuario_id, rol_id, creado_por)
                SELECT ?, x, ? FROM unnest(CAST(? AS bigint[])) AS x
                ON CONFLICT DO NOTHING
                """, usuarioId, actor, arreglo(rolIds));
    }

    public void quitarRoles(Long usuarioId, Collection<Long> rolIds) {
        jdbc.update("DELETE FROM usuarios_roles WHERE usuario_id = ? AND rol_id = ANY (?)",
                usuarioId, arreglo(rolIds));
    }

    // ------------------------------------------------------------------ ajustes de un usuario

    /** Catalogo de permisos con lo que le dan sus roles activos y su ajuste individual. */
    public List<FilaPermisoUsuario> permisosParaUsuario(Long usuarioId) {
        return jdbc.query("""
                WITH por_rol AS (
                    SELECT permiso_id, roles FROM v_permisos_efectivos
                    WHERE usuario_id = ? AND origen = 'ROL'
                )
                SELECT p.id, p.nombre, p.descripcion, p.activo, pr.roles, up.otorgado AS excepcion
                FROM permisos p
                LEFT JOIN por_rol pr ON pr.permiso_id = p.id
                LEFT JOIN usuarios_permisos up ON up.usuario_id = ? AND up.permiso_id = p.id
                ORDER BY p.nombre
                LIMIT ?
                """, (rs, n) -> new FilaPermisoUsuario(
                        rs.getLong("id"),
                        rs.getString("nombre"),
                        rs.getString("descripcion"),
                        rs.getBoolean("activo"),
                        rs.getArray("roles") == null ? null : textos(rs.getArray("roles")),
                        booleano(rs, "excepcion")),
                usuarioId, usuarioId, Listas.MAX_FILAS);
    }

    /** permisoId → otorgado de los ajustes actuales del usuario. */
    public Map<Long, Boolean> ajustes(Long usuarioId) {
        Map<Long, Boolean> m = new HashMap<>();
        jdbc.query("SELECT permiso_id, otorgado FROM usuarios_permisos WHERE usuario_id = ?",
                rs -> {
                    m.put(rs.getLong("permiso_id"), rs.getBoolean("otorgado"));
                }, usuarioId);
        return m;
    }

    public void fijarAjustes(Long usuarioId, Collection<Long> permisoIds, boolean otorgado, Long actor) {
        jdbc.update("""
                INSERT INTO usuarios_permisos (usuario_id, permiso_id, otorgado, creado_por, actualizado_por)
                SELECT ?, x, ?, ?, ? FROM unnest(CAST(? AS bigint[])) AS x
                ON CONFLICT (usuario_id, permiso_id) DO UPDATE
                SET otorgado = EXCLUDED.otorgado,
                    actualizado_por = EXCLUDED.actualizado_por,
                    actualizado_en = now()
                """, usuarioId, otorgado, actor, actor, arreglo(permisoIds));
    }

    public void borrarAjustes(Long usuarioId, Collection<Long> permisoIds) {
        jdbc.update("DELETE FROM usuarios_permisos WHERE usuario_id = ? AND permiso_id = ANY (?)",
                usuarioId, arreglo(permisoIds));
    }

    // ------------------------------------------------------------------ permisos de un rol

    /** Catalogo de permisos marcando los del rol, con en cuantos roles esta cada uno. */
    public List<FilaPermisoRol> permisosParaRol(Long rolId) {
        return jdbc.query("""
                SELECT p.id, p.nombre, p.descripcion, p.activo,
                       EXISTS (SELECT 1 FROM roles_permisos x
                               WHERE x.rol_id = ? AND x.permiso_id = p.id) AS asignado,
                       (SELECT count(*) FROM roles_permisos x WHERE x.permiso_id = p.id) AS roles
                FROM permisos p
                ORDER BY p.nombre
                LIMIT ?
                """, (rs, n) -> new FilaPermisoRol(
                        rs.getLong("id"),
                        rs.getString("nombre"),
                        rs.getString("descripcion"),
                        rs.getBoolean("activo"),
                        rs.getBoolean("asignado"),
                        rs.getInt("roles")),
                rolId, Listas.MAX_FILAS);
    }

    public int usuariosConRol(Long rolId) {
        Integer n = jdbc.queryForObject("SELECT count(*) FROM usuarios_roles WHERE rol_id = ?",
                Integer.class, rolId);
        return n == null ? 0 : n;
    }

    public Set<Long> permisosDelRol(Long rolId) {
        return Set.copyOf(jdbc.queryForList(
                "SELECT permiso_id FROM roles_permisos WHERE rol_id = ?", Long.class, rolId));
    }

    public void agregarPermisos(Long rolId, Collection<Long> permisoIds, Long actor) {
        jdbc.update("""
                INSERT INTO roles_permisos (rol_id, permiso_id, creado_por)
                SELECT ?, x, ? FROM unnest(CAST(? AS bigint[])) AS x
                ON CONFLICT DO NOTHING
                """, rolId, actor, arreglo(permisoIds));
    }

    public void quitarPermisos(Long rolId, Collection<Long> permisoIds) {
        jdbc.update("DELETE FROM roles_permisos WHERE rol_id = ? AND permiso_id = ANY (?)",
                rolId, arreglo(permisoIds));
    }

    // ------------------------------------------------------------------ comunes

    /** Los permisos pedidos en un lote (los que no existen no vuelven). */
    public List<PermisoBasico> permisosPorId(Collection<Long> ids) {
        return jdbc.query("SELECT id, nombre FROM permisos WHERE id = ANY (?)",
                (rs, n) -> new PermisoBasico(rs.getLong("id"), rs.getString("nombre")), arreglo(ids));
    }

    /**
     * Bloquea la fila del usuario hasta el fin de la transaccion: dos lotes
     * sobre el mismo usuario no calculan su diferencia a la vez.
     */
    public void bloquearUsuario(Long usuarioId) {
        jdbc.queryForList("SELECT id FROM usuarios WHERE id = ? FOR UPDATE", Long.class, usuarioId);
    }

    /** Igual que bloquearUsuario, para lotes sobre un rol. */
    public void bloquearRol(Long rolId) {
        jdbc.queryForList("SELECT id FROM roles WHERE id = ? FOR UPDATE", Long.class, rolId);
    }

    private static Object arreglo(Collection<Long> ids) {
        return ids.toArray(Long[]::new);
    }

    private static Boolean booleano(ResultSet rs, String columna) throws SQLException {
        boolean valor = rs.getBoolean(columna);
        return rs.wasNull() ? null : valor;
    }

    private static List<String> textos(Array arreglo) throws SQLException {
        if (arreglo == null) {
            return List.of();
        }
        try {
            return List.copyOf(Arrays.asList((String[]) arreglo.getArray()));
        } finally {
            arreglo.free();
        }
    }
}
