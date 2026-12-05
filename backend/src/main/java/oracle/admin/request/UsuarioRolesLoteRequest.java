package oracle.admin.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Cambios del tablero de roles de un usuario, guardados de una vez: los
 * roles que se le agregan y los que se le quitan. Todo o nada.
 */
public record UsuarioRolesLoteRequest(
        @Size(max = MAXIMO, message = "Se pueden agregar hasta " + MAXIMO + " roles a la vez.")
        List<@NotNull(message = "Hay un rol sin id.") Long> agregar,
        @Size(max = MAXIMO, message = "Se pueden quitar hasta " + MAXIMO + " roles a la vez.")
        List<@NotNull(message = "Hay un rol sin id.") Long> quitar) {

    public static final int MAXIMO = 200;

    public UsuarioRolesLoteRequest {
        agregar = agregar == null ? List.of() : agregar;
        quitar = quitar == null ? List.of() : quitar;
    }
}
