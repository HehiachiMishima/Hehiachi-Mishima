package oracle.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import oracle.soporte.ApiPrueba;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Tableros de accesos (arrastrar y guardar en lote): roles de un usuario,
 * permisos de un rol y ajustes individuales. Cada lote aplica las MISMAS
 * reglas anti-escalada que las operaciones sueltas y es todo o nada: si una
 * ficha no se puede mover, no se guarda ninguna.
 */
class TablerosAccesosTest extends ApiPrueba {

    private int filas(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    /** null en el JSON (o ausente, si el serializador omite los nulos). */
    private static boolean sinValor(JsonNode n) {
        return n.isNull() || n.isMissingNode();
    }

    private static JsonNode porId(JsonNode lista, long id) {
        for (JsonNode n : lista) {
            if (n.path("id").asLong() == id) {
                return n;
            }
        }
        throw new AssertionError("No vino el id " + id + " en " + lista);
    }

    // ---------------------------------------------------------------- roles de un usuario

    @Test
    void rolesDelUsuario_loteEsTodoONadaYRespetaLaEscalada() {
        UsuarioPrueba soporte = crearUsuario("ASIGNAR_ROLES", "VER_USUARIOS", "VER_ROLES");
        long rolMenor = crearRol(unico("MENOR").toUpperCase(), "VER_ROLES");
        long rolPoderoso = crearRol(unico("PODER").toUpperCase(), "ELIMINAR_USUARIOS");
        long victima = crearUsuarioApi(unico("v"), CONTRASENA_VALIDA);
        String ruta = "/api/usuarios/" + victima + "/roles";

        // Uno de los dos no se puede dar: no se guarda ninguno.
        esperarStatus(patch(ruta, m("agregar", List.of(rolMenor, rolPoderoso)), soporte.token()), 403);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_roles WHERE usuario_id = ?", victima)).isZero();

        // Legitimo.
        Respuesta ok = patch(ruta, m("agregar", List.of(rolMenor)), soporte.token());
        esperarStatus(ok, 200);
        assertThat(porId(ok.datos().path("roles"), rolMenor).path("asignado").asBoolean()).isTrue();
        assertThat(filas("SELECT COUNT(*) FROM usuarios_roles WHERE usuario_id = ?", victima)).isEqualTo(1);
        esperarEventos("actorId=" + soporte.id() + "&accion=ROL_ASIGNADO", l -> !l.isEmpty());

        // Repetirlo no es un cambio.
        Respuesta igual = patch(ruta, m("agregar", List.of(rolMenor)), soporte.token());
        esperarStatus(igual, 200);
        assertThat(igual.mensaje()).startsWith("Sin cambios");

        // El rol ADMINISTRADOR solo lo da otro ADMINISTRADOR.
        esperarStatus(patch(ruta, m("agregar", List.of(idRolAdministrador())), soporte.token()), 403);
        // Ni sobre si mismo.
        esperarStatus(patch("/api/usuarios/" + soporte.id() + "/roles", m("quitar", List.of(soporte.rolId())),
                soporte.token()), 403);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_roles WHERE usuario_id = ?", soporte.id())).isEqualTo(1);

        // Quitar.
        esperarStatus(patch(ruta, m("quitar", List.of(rolMenor)), soporte.token()), 200);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_roles WHERE usuario_id = ?", victima)).isZero();
    }

    @Test
    void rolesDelUsuario_tableroExplicaQueSePuedeMover() {
        UsuarioPrueba soporte = crearUsuario("ASIGNAR_ROLES", "VER_USUARIOS", "VER_ROLES");
        long rolMenor = crearRol(unico("MENOR").toUpperCase(), "VER_ROLES");
        long rolPoderoso = crearRol(unico("PODER").toUpperCase(), "ELIMINAR_USUARIOS");
        long victima = crearUsuarioApi(unico("v"), CONTRASENA_VALIDA);

        Respuesta r = get("/api/usuarios/" + victima + "/roles/tablero", soporte.token());
        esperarStatus(r, 200);
        assertThat(sinValor(r.datos().path("bloqueo"))).isTrue();
        JsonNode roles = r.datos().path("roles");
        assertThat(sinValor(porId(roles, rolMenor).path("motivoDar"))).isTrue();
        assertThat(porId(roles, rolPoderoso).path("motivoDar").asString()).contains("ELIMINAR_USUARIOS");
        JsonNode admin = porId(roles, idRolAdministrador());
        assertThat(admin.path("protegido").asBoolean()).isTrue();
        assertThat(admin.path("motivoDar").asString()).contains("ADMINISTRADOR");
        assertThat(admin.path("motivoQuitar").asString()).contains("ADMINISTRADOR");

        // Su propia cuenta: todo el tablero bloqueado.
        Respuesta propio = get("/api/usuarios/" + soporte.id() + "/roles/tablero", soporte.token());
        esperarStatus(propio, 200);
        assertThat(propio.datos().path("bloqueo").asString()).isNotBlank();
    }

    // ---------------------------------------------------------------- permisos de un rol

    @Test
    void permisosDelRol_loteEsTodoONadaYRespetaLaEscalada() {
        UsuarioPrueba soporte = crearUsuario("ASIGNAR_PERMISOS", "VER_PERMISOS", "VER_ROLES");
        long otro = crearRol(unico("OTRO").toUpperCase());
        String ruta = "/api/roles/" + otro + "/permisos";

        esperarStatus(patch(ruta, m("agregar", List.of(idPermiso("VER_ROLES"), idPermiso("ELIMINAR_USUARIOS"))),
                soporte.token()), 403);
        assertThat(filas("SELECT COUNT(*) FROM roles_permisos WHERE rol_id = ?", otro)).isZero();

        Respuesta ok = patch(ruta, m("agregar", List.of(idPermiso("VER_ROLES"), idPermiso("VER_PERMISOS"))),
                soporte.token());
        esperarStatus(ok, 200);
        assertThat(filas("SELECT COUNT(*) FROM roles_permisos WHERE rol_id = ?", otro)).isEqualTo(2);
        assertThat(porId(ok.datos().path("permisos"), idPermiso("VER_ROLES")).path("asignado").asBoolean()).isTrue();

        // Su propio rol: ni agregar ni quitar.
        String propio = "/api/roles/" + soporte.rolId() + "/permisos";
        esperarStatus(patch(propio, m("quitar", List.of(idPermiso("VER_ROLES"))), soporte.token()), 403);
        assertThat(filas("SELECT COUNT(*) FROM roles_permisos WHERE rol_id = ?", soporte.rolId())).isEqualTo(3);
        Respuesta tablero = get(propio + "/tablero", soporte.token());
        esperarStatus(tablero, 200);
        assertThat(tablero.datos().path("bloqueo").asString()).contains("asignado");

        // El rol ADMINISTRADOR: un no administrador no lo amplia y nadie le quita permisos.
        String rutaAdmin = "/api/roles/" + idRolAdministrador() + "/permisos";
        esperarStatus(patch(rutaAdmin, m("agregar", List.of(idPermiso("VER_ROLES"))), soporte.token()), 403);
        UsuarioPrueba admin = crearAdministrador();
        esperarStatus(patch(rutaAdmin, m("quitar", List.of(idPermiso("VER_ROLES"))), admin.token()), 403);
        Respuesta tableroAdmin = get(rutaAdmin + "/tablero", admin.token());
        esperarStatus(tableroAdmin, 200);
        assertThat(tableroAdmin.datos().path("protegido").asBoolean()).isTrue();
    }

    // ---------------------------------------------------------------- ajustes individuales

    @Test
    void ajustesDelUsuario_loteConcedeDeniegaYDevuelveASuRol() {
        UsuarioPrueba soporte = crearUsuario("ASIGNAR_PERMISOS", "VER_PERMISOS", "VER_USUARIOS");
        long titere = crearUsuarioApi(unico("t"), CONTRASENA_VALIDA);
        String ruta = "/api/usuarios/" + titere + "/permisos";

        // Denegar un permiso que no tiene tambien es escalada: no se guarda nada.
        esperarStatus(patch(ruta, m("conceder", List.of(idPermiso("VER_PERMISOS")),
                "denegar", List.of(idPermiso("ELIMINAR_ROLES"))), soporte.token()), 403);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_permisos WHERE usuario_id = ?", titere)).isZero();

        Respuesta ok = patch(ruta, m("conceder", List.of(idPermiso("VER_PERMISOS")),
                "denegar", List.of(idPermiso("VER_USUARIOS"))), soporte.token());
        esperarStatus(ok, 200);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_permisos WHERE usuario_id = ? AND otorgado", titere))
                .isEqualTo(1);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_permisos WHERE usuario_id = ? AND NOT otorgado", titere))
                .isEqualTo(1);
        JsonNode permisos = ok.datos().path("permisos");
        assertThat(porId(permisos, idPermiso("VER_PERMISOS")).path("excepcion").asBoolean()).isTrue();
        assertThat(porId(permisos, idPermiso("VER_USUARIOS")).path("excepcion").asBoolean()).isFalse();
        assertThat(porId(permisos, idPermiso("ELIMINAR_ROLES")).path("otorgable").asBoolean()).isFalse();
        assertThat(porId(permisos, idPermiso("VER_PERMISOS")).path("otorgable").asBoolean()).isTrue();

        esperarStatus(patch(ruta, m("heredar", List.of(idPermiso("VER_PERMISOS"))), soporte.token()), 200);
        assertThat(filas("SELECT COUNT(*) FROM usuarios_permisos WHERE usuario_id = ?", titere)).isEqualTo(1);
        esperarEventos("actorId=" + soporte.id() + "&accion=OVERRIDE_ELIMINADO", l -> !l.isEmpty());

        // Sobre si mismo, no.
        esperarStatus(patch("/api/usuarios/" + soporte.id() + "/permisos",
                m("conceder", List.of(idPermiso("VER_USUARIOS"))), soporte.token()), 403);
        Respuesta propio = get("/api/usuarios/" + soporte.id() + "/permisos/tablero", soporte.token());
        esperarStatus(propio, 200);
        assertThat(propio.datos().path("bloqueo").asString()).isNotBlank();
    }

    // ---------------------------------------------------------------- validaciones

    @Test
    void lotes_validanLaPeticion() {
        String admin = admin();
        long victima = crearUsuarioApi(unico("v"), CONTRASENA_VALIDA);
        long rol = crearRol(unico("VAL").toUpperCase(), "VER_ROLES");
        long permiso = idPermiso("VER_ROLES");

        esperarStatus(patch("/api/usuarios/" + victima + "/roles", m(), admin), 400);
        esperarStatus(patch("/api/usuarios/" + victima + "/roles",
                m("agregar", List.of(rol), "quitar", List.of(rol)), admin), 400);
        esperarStatus(patch("/api/usuarios/" + victima + "/roles", m("agregar", List.of(987654321L)), admin), 404);
        esperarStatus(patch("/api/usuarios/" + victima + "/permisos",
                m("conceder", List.of(permiso), "heredar", List.of(permiso)), admin), 400);
        esperarStatus(patch("/api/roles/" + rol + "/permisos", m("quitar", List.of(987654321L)), admin), 404);
        esperarStatus(patch("/api/roles/987654321/permisos", m("agregar", List.of(permiso)), admin), 404);
    }
}
