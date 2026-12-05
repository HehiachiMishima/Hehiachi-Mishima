package oracle.admin.response;

import java.util.List;

/** Tablero de roles de un usuario. bloqueo: por que no se puede editar nada (null = editable). */
public record RolesUsuarioTableroResponse(
        Long usuarioId,
        String usuario,
        String bloqueo,
        List<RolTableroResponse> roles) {
}
