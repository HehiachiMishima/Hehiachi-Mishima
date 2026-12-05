package oracle.admin.response;

import java.util.List;

/** Tablero de ajustes individuales de un usuario. bloqueo: por que no se puede editar (null = editable). */
public record PermisosUsuarioTableroResponse(
        Long usuarioId,
        String usuario,
        String bloqueo,
        List<PermisoDelUsuarioResponse> permisos) {
}
