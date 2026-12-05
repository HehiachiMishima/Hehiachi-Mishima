package oracle.admin.response;

import java.util.List;

/**
 * Permiso visto desde un usuario. roles: roles activos que se lo dan (null =
 * ninguno). excepcion: ajuste individual (true concede, false deniega, null =
 * hereda). otorgable: quien mira puede cambiar su ajuste.
 */
public record PermisoDelUsuarioResponse(
        Long id,
        String nombre,
        String descripcion,
        boolean activo,
        boolean porRol,
        List<String> roles,
        Boolean excepcion,
        boolean otorgable) {
}
