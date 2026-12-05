package oracle.admin.response;

import java.util.List;

/**
 * Ficha de rol en el tablero de roles de un usuario. permisosActivos sirve
 * para dibujar a que modulos da acceso; motivoDar / motivoQuitar dicen por que
 * quien mira no puede pasarlo de lado (null = puede).
 */
public record RolTableroResponse(
        Long id,
        String nombre,
        String descripcion,
        boolean activo,
        boolean protegido,
        boolean asignado,
        int permisos,
        int usuarios,
        List<String> permisosActivos,
        String motivoDar,
        String motivoQuitar) {
}
