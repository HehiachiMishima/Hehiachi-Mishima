package oracle.admin.controller;

import jakarta.validation.Valid;
import oracle.admin.request.UsuarioRolAsignarRequest;
import oracle.admin.request.UsuarioRolesLoteRequest;
import oracle.common.response.ApiResponse;
import oracle.admin.response.RolResponse;
import oracle.admin.response.RolesUsuarioTableroResponse;
import oracle.admin.response.UsuarioResponse;
import oracle.admin.response.UsuarioRolResponse;
import oracle.admin.service.UsuarioRolService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Asignacion de roles a usuarios y consulta inversa. */
@RestController
@RequestMapping("/api")
public class UsuarioRolController {

    private final UsuarioRolService usuarioRolService;

    public UsuarioRolController(UsuarioRolService usuarioRolService) {
        this.usuarioRolService = usuarioRolService;
    }

    @GetMapping("/usuarios/{usuarioId}/roles")
    @PreAuthorize("hasAuthority('VER_USUARIOS') and hasAuthority('VER_ROLES')")
    public ApiResponse<List<RolResponse>> rolesDeUsuario(@PathVariable Long usuarioId) {
        return usuarioRolService.listarPorUsuario(usuarioId);
    }

    /** Tablero de roles del usuario (catalogo + asignados + que puede mover quien mira). */
    @GetMapping("/usuarios/{usuarioId}/roles/tablero")
    @PreAuthorize("hasAuthority('VER_USUARIOS') and hasAuthority('VER_ROLES')")
    public ApiResponse<RolesUsuarioTableroResponse> tablero(@PathVariable Long usuarioId) {
        return usuarioRolService.tablero(usuarioId);
    }

    /** Guarda los cambios del tablero en lote (agregar / quitar), todo o nada. */
    @PatchMapping("/usuarios/{usuarioId}/roles")
    @PreAuthorize("hasAuthority('ASIGNAR_ROLES') and hasAuthority('VER_USUARIOS') and hasAuthority('VER_ROLES')")
    public ApiResponse<RolesUsuarioTableroResponse> actualizarLote(@PathVariable Long usuarioId,
            @Valid @RequestBody UsuarioRolesLoteRequest peticion) {
        return usuarioRolService.actualizarLote(usuarioId, peticion);
    }

    @PostMapping("/usuarios/{usuarioId}/roles")
    @PreAuthorize("hasAuthority('ASIGNAR_ROLES')")
    public ApiResponse<UsuarioRolResponse> asignar(@PathVariable Long usuarioId,
            @Valid @RequestBody UsuarioRolAsignarRequest peticion) {
        return usuarioRolService.asignar(usuarioId, peticion);
    }

    @DeleteMapping("/usuarios/{usuarioId}/roles/{rolId}")
    @PreAuthorize("hasAuthority('ASIGNAR_ROLES')")
    public ApiResponse<Void> quitar(@PathVariable Long usuarioId, @PathVariable Long rolId) {
        return usuarioRolService.quitar(usuarioId, rolId);
    }

    @GetMapping("/roles/{rolId}/usuarios")
    @PreAuthorize("hasAuthority('VER_ROLES') and hasAuthority('VER_USUARIOS')")
    public ApiResponse<List<UsuarioResponse>> usuariosDeRol(@PathVariable Long rolId) {
        return usuarioRolService.listarPorRol(rolId);
    }
}
