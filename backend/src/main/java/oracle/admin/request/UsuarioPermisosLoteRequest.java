package oracle.admin.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Cambios del tablero de permisos individuales de un usuario, guardados de
 * una vez: los que se le conceden, los que se le deniegan y los que vuelven
 * a heredarse de sus roles (se borra el ajuste). Todo o nada.
 */
public record UsuarioPermisosLoteRequest(
        @Size(max = MAXIMO, message = "Se pueden conceder hasta " + MAXIMO + " permisos a la vez.")
        List<@NotNull(message = "Hay un permiso sin id.") Long> conceder,
        @Size(max = MAXIMO, message = "Se pueden denegar hasta " + MAXIMO + " permisos a la vez.")
        List<@NotNull(message = "Hay un permiso sin id.") Long> denegar,
        @Size(max = MAXIMO, message = "Se pueden devolver a su rol hasta " + MAXIMO + " permisos a la vez.")
        List<@NotNull(message = "Hay un permiso sin id.") Long> heredar) {

    public static final int MAXIMO = 500;

    public UsuarioPermisosLoteRequest {
        conceder = conceder == null ? List.of() : conceder;
        denegar = denegar == null ? List.of() : denegar;
        heredar = heredar == null ? List.of() : heredar;
    }
}
