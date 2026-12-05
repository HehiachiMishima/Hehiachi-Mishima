package oracle.admin.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Cambios del tablero de permisos de un rol, guardados de una vez: los
 * permisos que se le agregan y los que se le quitan. Todo o nada.
 */
public record RolPermisosLoteRequest(
        @Size(max = MAXIMO, message = "Se pueden agregar hasta " + MAXIMO + " permisos a la vez.")
        List<@NotNull(message = "Hay un permiso sin id.") Long> agregar,
        @Size(max = MAXIMO, message = "Se pueden quitar hasta " + MAXIMO + " permisos a la vez.")
        List<@NotNull(message = "Hay un permiso sin id.") Long> quitar) {

    public static final int MAXIMO = 500;

    public RolPermisosLoteRequest {
        agregar = agregar == null ? List.of() : agregar;
        quitar = quitar == null ? List.of() : quitar;
    }
}
