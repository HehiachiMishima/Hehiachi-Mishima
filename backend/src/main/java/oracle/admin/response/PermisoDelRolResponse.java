package oracle.admin.response;

/** Permiso visto desde un rol. roles: en cuantos roles esta. otorgable: quien mira puede moverlo. */
public record PermisoDelRolResponse(
        Long id,
        String nombre,
        String descripcion,
        boolean activo,
        boolean asignado,
        int roles,
        boolean otorgable) {
}
