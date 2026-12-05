package oracle.admin.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import oracle.admin.model.Permiso;
import oracle.admin.model.Rol;
import oracle.admin.model.RolPermiso;
import oracle.admin.repository.PermisoRepository;
import oracle.admin.repository.RolPermisoRepository;
import oracle.admin.repository.RolRepository;
import oracle.admin.repository.TableroAccesosRepository;
import oracle.admin.repository.TableroAccesosRepository.PermisoBasico;
import oracle.admin.request.RolPermisoAsignarRequest;
import oracle.admin.request.RolPermisosLoteRequest;
import oracle.admin.response.PermisoDelRolResponse;
import oracle.admin.response.PermisoResponse;
import oracle.admin.response.PermisosRolTableroResponse;
import oracle.admin.response.RolPermisoResponse;
import oracle.admin.response.RolResponse;
import oracle.auditoria.AccionAuditoria;
import oracle.auditoria.ContextoAuditoria;
import oracle.auditoria.Detalle;
import oracle.auditoria.EntidadAuditoria;
import oracle.auditoria.RegistroAuditoria;
import oracle.common.config.Transacciones;
import oracle.common.exception.ConflictoException;
import oracle.common.exception.OperacionNoPermitidaException;
import oracle.common.exception.RecursoNoEncontradoException;
import oracle.common.response.ApiResponse;
import oracle.common.security.AutorizacionCache;
import oracle.common.support.ActorActual;
import oracle.common.support.Listas;
import oracle.common.support.Trazas;
import org.springframework.stereotype.Service;

/**
 * Plantilla RBAC rol-permiso (roles_permisos). ADMINISTRADOR solo recibe
 * permisos (y solo de otro ADMINISTRADOR); quitarlos queda bloqueado, igual
 * que el trigger de la base. Nadie concede ni retira un permiso que no tiene
 * ni altera un rol propio.
 */
@Slf4j
@Service
public class RolPermisoService {

    private final RolRepository rolRepository;
    private final PermisoRepository permisoRepository;
    private final RolPermisoRepository rolPermisoRepository;
    private final AutorizacionCache autorizacionCache;
    private final Transacciones transacciones;
    private final GuardiaPrivilegios guardia;
    private final RegistroAuditoria auditoria;
    private final TableroAccesosRepository tableros;

    public RolPermisoService(
            RolRepository rolRepository,
            PermisoRepository permisoRepository,
            RolPermisoRepository rolPermisoRepository,
            AutorizacionCache autorizacionCache,
            Transacciones transacciones,
            GuardiaPrivilegios guardia,
            RegistroAuditoria auditoria,
            TableroAccesosRepository tableros) {
        this.rolRepository = rolRepository;
        this.permisoRepository = permisoRepository;
        this.rolPermisoRepository = rolPermisoRepository;
        this.autorizacionCache = autorizacionCache;
        this.transacciones = transacciones;
        this.guardia = guardia;
        this.auditoria = auditoria;
        this.tableros = tableros;
    }

    private static final String ADMIN_SOLO_AGREGA =
            "Al rol ADMINISTRADOR no se le pueden quitar permisos. Solo se pueden agregar.";

    /**
     * Tablero de permisos del rol: el catalogo marcando los suyos, a cuantos
     * usuarios afecta y, para quien mira, que puede mover.
     */
    public ApiResponse<PermisosRolTableroResponse> tablero(Long rolId) {
        Long actor = ActorActual.id();
        var tablero = Trazas.medir(log, "RolPermisoService.tablero", () -> transacciones.consultar(() ->
                armarTablero(obtenerRol(rolId), guardia.actor(actor))));
        return ApiResponse.ok("Tablero de permisos del rol.", tablero);
    }

    /**
     * Guarda de una vez los cambios del tablero: agrega y quita permisos con las
     * mismas reglas que asignar/quitar, todo o nada. Lo que ya estaba asi no
     * cuenta como cambio. Devuelve el tablero actualizado.
     */
    public ApiResponse<PermisosRolTableroResponse> actualizarLote(Long rolId, RolPermisosLoteRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Set<Long> agregar = Lotes.unicos(peticion.agregar());
        Set<Long> quitar = Lotes.unicos(peticion.quitar());
        Lotes.exigirCambios(agregar.size() + quitar.size());
        Lotes.exigirDisjuntos(agregar, "agregar", quitar, "quitar");
        return Trazas.medir(log, "RolPermisoService.actualizarLote", () -> transacciones.ejecutar(() -> {
            Rol rol = obtenerRol(rolId);
            tableros.bloquearRol(rolId);
            GuardiaPrivilegios.Actor quien = guardia.actor(actor);
            // Quien no puede tocar el rol recibe 403 aunque el lote no cambie nada.
            GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.motivoRolAdmin(quien, rol.getNombre()));
            GuardiaPrivilegios.lanzarSi(guardia.motivoRolAjeno(quien, rolId));

            Set<Long> pedidos = Lotes.union(agregar, quitar);
            Map<Long, PermisoBasico> permisos = Lotes.exigirExistentes(pedidos,
                    tableros.permisosPorId(pedidos), PermisoBasico::id, "permiso");
            Set<Long> actuales = tableros.permisosDelRol(rolId);
            List<PermisoBasico> altas = agregar.stream().filter(id -> !actuales.contains(id))
                    .map(permisos::get).toList();
            List<PermisoBasico> bajas = quitar.stream().filter(actuales::contains).map(permisos::get).toList();
            if (!bajas.isEmpty() && Protecciones.esRolAdministrador(rol.getNombre())) {
                throw new OperacionNoPermitidaException(ADMIN_SOLO_AGREGA);
            }
            if (altas.isEmpty() && bajas.isEmpty()) {
                return ApiResponse.ok("Sin cambios: el rol ya estaba así.", armarTablero(rol, quien));
            }
            for (PermisoBasico p : altas) {
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.faltante(quien::tiene, List.of(p.nombre())));
            }
            for (PermisoBasico p : bajas) {
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.faltante(quien::tiene, List.of(p.nombre())));
            }

            if (!altas.isEmpty()) {
                tableros.agregarPermisos(rolId, altas.stream().map(PermisoBasico::id).toList(), actor);
            }
            if (!bajas.isEmpty()) {
                tableros.quitarPermisos(rolId, bajas.stream().map(PermisoBasico::id).toList());
            }
            autorizacionCache.invalidarTodo();

            for (PermisoBasico p : altas) {
                auditoria.exito(ctx, AccionAuditoria.PERMISO_ASIGNADO_ROL, EntidadAuditoria.ROL_PERMISO,
                        rolId + ":" + p.id(), Detalle.de("rol", rol.getNombre(), "permiso", p.nombre()));
            }
            for (PermisoBasico p : bajas) {
                auditoria.exito(ctx, AccionAuditoria.PERMISO_REVOCADO_ROL, EntidadAuditoria.ROL_PERMISO,
                        rolId + ":" + p.id(), Detalle.de("rol", rol.getNombre(), "permiso", p.nombre()));
            }
            String mensaje = "Permisos del rol guardados: " + Lotes.resumen(
                    Lotes.cuenta(altas.size(), "agregado", "agregados"),
                    Lotes.cuenta(bajas.size(), "quitado", "quitados")) + ".";
            return ApiResponse.ok(mensaje, armarTablero(rol, quien));
        }));
    }

    private PermisosRolTableroResponse armarTablero(Rol rol, GuardiaPrivilegios.Actor quien) {
        List<PermisoDelRolResponse> permisos = tableros.permisosParaRol(rol.getId()).stream()
                .map(f -> new PermisoDelRolResponse(f.id(), f.nombre(), f.descripcion(), f.activo(),
                        f.asignado(), f.roles(), quien.tiene(f.nombre())))
                .toList();
        Listas.avisarSiCorto(log, permisos.size(), "RolPermisoService.tablero");
        return new PermisosRolTableroResponse(rol.getId(), rol.getNombre(), Boolean.TRUE.equals(rol.getActivo()),
                Protecciones.esRolAdministrador(rol.getNombre()), tableros.usuariosConRol(rol.getId()),
                bloqueo(rol, quien), permisos);
    }

    /** Por que quien mira no puede cambiar ningun permiso de este rol (null = puede). */
    private String bloqueo(Rol rol, GuardiaPrivilegios.Actor quien) {
        if (!quien.tiene("ASIGNAR_PERMISOS")) {
            return "No tienes permiso para cambiar los permisos de los roles.";
        }
        String motivo = GuardiaPrivilegios.motivoRolAdmin(quien, rol.getNombre());
        return motivo != null ? motivo : guardia.motivoRolAjeno(quien, rol.getId());
    }

    /** Agregar un permiso al rol (unico por par). */
    public ApiResponse<RolPermisoResponse> asignar(Long rolId, RolPermisoAsignarRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        return Trazas.medir(log, "RolPermisoService.asignar", () -> transacciones.ejecutar(() -> {
            Rol rol = obtenerRol(rolId);
            Permiso permiso = obtenerPermiso(peticion.permisoId());
            guardia.exigirAdministradorSiRolAdmin(actor, rol.getNombre());
            guardia.exigirRolAjeno(actor, rolId);
            guardia.exigirPoseer(actor, List.of(permiso.getNombre()));

            if (rolPermisoRepository.existsByRolIdAndPermisoId(rolId, permiso.getId())) {
                throw new ConflictoException("El rol '" + rol.getNombre()
                        + "' ya tiene el permiso '" + permiso.getNombre() + "'.");
            }

            RolPermiso plantilla = new RolPermiso();
            plantilla.setRol(rol);
            plantilla.setPermiso(permiso);
            plantilla.setCreadoPor(actor);
            plantilla.setCreadoEn(LocalDateTime.now());
            rolPermisoRepository.save(plantilla);
            autorizacionCache.invalidarTodo();

            auditoria.exito(ctx, AccionAuditoria.PERMISO_ASIGNADO_ROL, EntidadAuditoria.ROL_PERMISO,
                    rolId + ":" + permiso.getId(),
                    Detalle.de("rol", rol.getNombre(), "permiso", permiso.getNombre()));
            return ApiResponse.ok("Permiso agregado al rol.", RolPermisoResponse.of(plantilla));
        }));
    }

    /** Quitar un permiso del rol (bloqueado para ADMINISTRADOR). */
    public ApiResponse<Void> quitar(Long rolId, Long permisoId) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Trazas.medir(log, "RolPermisoService.quitar", () -> transacciones.ejecutar(() -> {
            Rol rol = obtenerRol(rolId);
            if (Protecciones.esRolAdministrador(rol.getNombre())) {
                throw new OperacionNoPermitidaException(ADMIN_SOLO_AGREGA);
            }
            Permiso permiso = obtenerPermiso(permisoId);
            guardia.exigirRolAjeno(actor, rolId);
            guardia.exigirPoseer(actor, List.of(permiso.getNombre()));
            if (!rolPermisoRepository.existsByRolIdAndPermisoId(rolId, permisoId)) {
                throw new RecursoNoEncontradoException("El rol '" + rol.getNombre()
                        + "' no tiene el permiso '" + permiso.getNombre() + "'.");
            }
            rolPermisoRepository.eliminarPar(rolId, permisoId);
            autorizacionCache.invalidarTodo();
            auditoria.exito(ctx, AccionAuditoria.PERMISO_REVOCADO_ROL, EntidadAuditoria.ROL_PERMISO,
                    rolId + ":" + permisoId,
                    Detalle.de("rol", rol.getNombre(), "permiso", permiso.getNombre()));
            return null;
        }));
        return ApiResponse.<Void>ok("Permiso quitado del rol.", null);
    }

    /** Permisos de un rol. */
    public ApiResponse<List<PermisoResponse>> listarPorRol(Long rolId) {
        var lista = Trazas.medir(log, "RolPermisoService.listarPorRol", () -> {
            obtenerRol(rolId);
            return rolPermisoRepository.permisosDeRol(rolId).stream().map(PermisoResponse::of).toList();
        });
        return ApiResponse.ok("Permisos del rol.", lista);
    }

    /** Roles que tienen un permiso. */
    public ApiResponse<List<RolResponse>> listarPorPermiso(Long permisoId) {
        var lista = Trazas.medir(log, "RolPermisoService.listarPorPermiso", () -> {
            if (!permisoRepository.existsById(permisoId)) {
                throw new RecursoNoEncontradoException("No existe el permiso con id " + permisoId + ".");
            }
            return rolPermisoRepository.rolesConPermiso(permisoId).stream().map(RolResponse::of).toList();
        });
        return ApiResponse.ok("Roles con el permiso.", lista);
    }

    private Rol obtenerRol(Long id) {
        return rolRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el rol con id " + id + "."));
    }

    private Permiso obtenerPermiso(Long id) {
        return permisoRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el permiso con id " + id + "."));
    }
}
