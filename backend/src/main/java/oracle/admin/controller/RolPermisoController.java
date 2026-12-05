package oracle.admin.controller;

import jakarta.validation.Valid;
import oracle.admin.request.RolPermisoAsignarRequest;
import oracle.admin.request.RolPermisosLoteRequest;
import oracle.common.response.ApiResponse;
import oracle.admin.response.PermisoResponse;
import oracle.admin.response.PermisosRolTableroResponse;
import oracle.admin.response.RolPermisoResponse;
import oracle.admin.response.RolResponse;
import oracle.admin.service.RolPermisoService;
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

/** Asignacion de permisos a roles y consulta inversa. */
@RestController
@RequestMapping("/api")
public class RolPermisoController {

    private final RolPermisoService rolPermisoService;

    public RolPermisoController(RolPermisoService rolPermisoService) {
        this.rolPermisoService = rolPermisoService;
    }

    @GetMapping("/roles/{rolId}/permisos")
    @PreAuthorize("hasAuthority('VER_ROLES') and hasAuthority('VER_PERMISOS')")
    public ApiResponse<List<PermisoResponse>> permisosDeRol(@PathVariable Long rolId) {
        return rolPermisoService.listarPorRol(rolId);
    }

    /** Tablero de permisos del rol (catalogo + asignados + que puede mover quien mira). */
    @GetMapping("/roles/{rolId}/permisos/tablero")
    @PreAuthorize("hasAuthority('VER_ROLES') and hasAuthority('VER_PERMISOS')")
    public ApiResponse<PermisosRolTableroResponse> tablero(@PathVariable Long rolId) {
        return rolPermisoService.tablero(rolId);
    }

    /** Guarda los cambios del tablero en lote (agregar / quitar), todo o nada. */
    @PatchMapping("/roles/{rolId}/permisos")
    @PreAuthorize("hasAuthority('ASIGNAR_PERMISOS') and hasAuthority('VER_ROLES') and hasAuthority('VER_PERMISOS')")
    public ApiResponse<PermisosRolTableroResponse> actualizarLote(@PathVariable Long rolId,
            @Valid @RequestBody RolPermisosLoteRequest peticion) {
        return rolPermisoService.actualizarLote(rolId, peticion);
    }

    @PostMapping("/roles/{rolId}/permisos")
    @PreAuthorize("hasAuthority('ASIGNAR_PERMISOS')")
    public ApiResponse<RolPermisoResponse> asignar(@PathVariable Long rolId,
            @Valid @RequestBody RolPermisoAsignarRequest peticion) {
        return rolPermisoService.asignar(rolId, peticion);
    }

    @DeleteMapping("/roles/{rolId}/permisos/{permisoId}")
    @PreAuthorize("hasAuthority('ASIGNAR_PERMISOS')")
    public ApiResponse<Void> quitar(@PathVariable Long rolId, @PathVariable Long permisoId) {
        return rolPermisoService.quitar(rolId, permisoId);
    }

    /** Consulta de solo lectura sobre roles: basta VER_ROLES (ux H15). */
    @GetMapping("/permisos/{permisoId}/roles")
    @PreAuthorize("hasAuthority('VER_ROLES')")
    public ApiResponse<List<RolResponse>> rolesConPermiso(@PathVariable Long permisoId) {
        return rolPermisoService.listarPorPermiso(permisoId);
    }
}
