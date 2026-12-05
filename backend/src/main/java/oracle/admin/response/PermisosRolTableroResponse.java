package oracle.admin.response;

import java.util.List;

/**
 * Tablero de permisos de un rol. protegido = ADMINISTRADOR (solo recibe
 * permisos). usuarios: a cuantos afecta guardar. bloqueo: por que no se puede
 * editar (null = editable).
 */
public record PermisosRolTableroResponse(
        Long rolId,
        String nombre,
        boolean activo,
        boolean protegido,
        int usuarios,
        String bloqueo,
        List<PermisoDelRolResponse> permisos) {
}
