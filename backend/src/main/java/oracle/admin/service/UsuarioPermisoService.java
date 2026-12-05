package oracle.admin.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import oracle.admin.model.Permiso;
import oracle.admin.model.Usuario;
import oracle.admin.model.UsuarioPermiso;
import oracle.admin.repository.PermisoRepository;
import oracle.admin.repository.TableroAccesosRepository;
import oracle.admin.repository.TableroAccesosRepository.PermisoBasico;
import oracle.admin.repository.UsuarioPermisoRepository;
import oracle.admin.repository.UsuarioRepository;
import oracle.admin.request.UsuarioPermisoOverrideRequest;
import oracle.admin.request.UsuarioPermisosLoteRequest;
import oracle.admin.response.PermisoDelUsuarioResponse;
import oracle.admin.response.PermisoResponse;
import oracle.admin.response.PermisosUsuarioTableroResponse;
import oracle.admin.response.UsuarioPermisoResponse;
import oracle.auditoria.AccionAuditoria;
import oracle.auditoria.ContextoAuditoria;
import oracle.auditoria.Detalle;
import oracle.auditoria.EntidadAuditoria;
import oracle.auditoria.RegistroAuditoria;
import oracle.common.config.Transacciones;
import oracle.common.exception.OperacionNoPermitidaException;
import oracle.common.exception.RecursoNoEncontradoException;
import oracle.common.response.ApiResponse;
import oracle.common.security.AutorizacionCache;
import oracle.common.support.ActorActual;
import oracle.common.support.Listas;
import oracle.common.support.Trazas;
import org.springframework.stereotype.Service;

/**
 * Overrides individuales (usuarios_permisos): otorgado=true es un grant y
 * false un deny. Con MIN(otorgado) en la vista, el deny siempre gana. Tanto
 * el grant como el deny exigen que el actor tenga el permiso y autoridad
 * sobre el usuario (GuardiaPrivilegios).
 */
@Slf4j
@Service
public class UsuarioPermisoService {

    private final UsuarioRepository usuarioRepository;
    private final PermisoRepository permisoRepository;
    private final UsuarioPermisoRepository usuarioPermisoRepository;
    private final AutorizacionCache autorizacionCache;
    private final Transacciones transacciones;
    private final Protecciones protecciones;
    private final GuardiaPrivilegios guardia;
    private final RegistroAuditoria auditoria;
    private final TableroAccesosRepository tableros;

    public UsuarioPermisoService(
            UsuarioRepository usuarioRepository,
            PermisoRepository permisoRepository,
            UsuarioPermisoRepository usuarioPermisoRepository,
            AutorizacionCache autorizacionCache,
            Transacciones transacciones,
            Protecciones protecciones,
            GuardiaPrivilegios guardia,
            RegistroAuditoria auditoria,
            TableroAccesosRepository tableros) {
        this.usuarioRepository = usuarioRepository;
        this.permisoRepository = permisoRepository;
        this.usuarioPermisoRepository = usuarioPermisoRepository;
        this.autorizacionCache = autorizacionCache;
        this.transacciones = transacciones;
        this.protecciones = protecciones;
        this.guardia = guardia;
        this.auditoria = auditoria;
        this.tableros = tableros;
    }

    /** Un cambio del lote: el permiso, su ajuste antes (null = hereda) y despues. */
    private record Cambio(PermisoBasico permiso, Boolean antes, Boolean despues) {
    }

    /**
     * Tablero de ajustes individuales: cada permiso con lo que le dan sus roles,
     * su ajuste y si quien mira puede cambiarlo (debe tener el permiso).
     */
    public ApiResponse<PermisosUsuarioTableroResponse> tablero(Long usuarioId) {
        Long actor = ActorActual.id();
        var tablero = Trazas.medir(log, "UsuarioPermisoService.tablero", () -> transacciones.consultar(() ->
                armarTablero(obtenerUsuario(usuarioId), guardia.actor(actor))));
        return ApiResponse.ok("Tablero de permisos del usuario.", tablero);
    }

    /**
     * Guarda de una vez los ajustes del tablero: concede, deniega o devuelve a
     * su rol, con las mismas reglas que otorgar/eliminar, todo o nada. Lo que ya
     * estaba asi no cuenta como cambio. Devuelve el tablero actualizado.
     */
    public ApiResponse<PermisosUsuarioTableroResponse> actualizarLote(Long usuarioId,
                                                                      UsuarioPermisosLoteRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Set<Long> conceder = Lotes.unicos(peticion.conceder());
        Set<Long> denegar = Lotes.unicos(peticion.denegar());
        Set<Long> heredar = Lotes.unicos(peticion.heredar());
        Lotes.exigirCambios(conceder.size() + denegar.size() + heredar.size());
        Lotes.exigirDisjuntos(conceder, "conceder", denegar, "denegar");
        Lotes.exigirDisjuntos(conceder, "conceder", heredar, "heredar");
        Lotes.exigirDisjuntos(denegar, "denegar", heredar, "heredar");
        return Trazas.medir(log, "UsuarioPermisoService.actualizarLote", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            tableros.bloquearUsuario(usuarioId);
            verificarNoProtegido(usuario);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            GuardiaPrivilegios.Actor quien = guardia.actor(actor);
            GuardiaPrivilegios.lanzarSi(guardia.motivoAutoridadSobre(quien, usuarioId));

            Set<Long> pedidos = Lotes.union(Lotes.union(conceder, denegar), heredar);
            Map<Long, PermisoBasico> permisos = Lotes.exigirExistentes(pedidos,
                    tableros.permisosPorId(pedidos), PermisoBasico::id, "permiso");
            Map<Long, Boolean> actuales = tableros.ajustes(usuarioId);
            List<Cambio> cambios = new ArrayList<>();
            for (Long id : conceder) {
                if (!Boolean.TRUE.equals(actuales.get(id))) {
                    cambios.add(new Cambio(permisos.get(id), actuales.get(id), Boolean.TRUE));
                }
            }
            for (Long id : denegar) {
                if (!Boolean.FALSE.equals(actuales.get(id))) {
                    cambios.add(new Cambio(permisos.get(id), actuales.get(id), Boolean.FALSE));
                }
            }
            for (Long id : heredar) {
                if (actuales.containsKey(id)) {
                    cambios.add(new Cambio(permisos.get(id), actuales.get(id), null));
                }
            }
            for (Cambio c : cambios) {
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.faltante(quien::tiene, List.of(c.permiso().nombre())));
            }
            if (cambios.isEmpty()) {
                return ApiResponse.ok("Sin cambios: el usuario ya estaba así.", armarTablero(usuario, quien));
            }

            List<Long> concedidos = ids(cambios, Boolean.TRUE);
            List<Long> denegados = ids(cambios, Boolean.FALSE);
            List<Long> heredados = ids(cambios, null);
            if (!concedidos.isEmpty()) {
                tableros.fijarAjustes(usuarioId, concedidos, true, actor);
            }
            if (!denegados.isEmpty()) {
                tableros.fijarAjustes(usuarioId, denegados, false, actor);
            }
            if (!heredados.isEmpty()) {
                tableros.borrarAjustes(usuarioId, heredados);
            }
            autorizacionCache.invalidar(usuarioId);

            for (Cambio c : cambios) {
                String entidadId = usuarioId + ":" + c.permiso().id();
                Map<String, Object> antes = c.antes() == null ? null : Detalle.de("usuario", usuario.getUsuario(),
                        "permiso", c.permiso().nombre(), "otorgado", c.antes());
                if (c.despues() == null) {
                    auditoria.exito(ctx, AccionAuditoria.OVERRIDE_ELIMINADO, EntidadAuditoria.USUARIO_PERMISO,
                            entidadId, Detalle.baja(antes));
                } else {
                    auditoria.exito(ctx, AccionAuditoria.OVERRIDE_ESTABLECIDO, EntidadAuditoria.USUARIO_PERMISO,
                            entidadId, Detalle.cambio(c.antes() == null ? null : Detalle.de("otorgado", c.antes()),
                                    Detalle.de("usuario", usuario.getUsuario(), "permiso", c.permiso().nombre(),
                                            "otorgado", c.despues())));
                }
            }
            String mensaje = "Ajustes guardados: " + Lotes.resumen(
                    Lotes.cuenta(concedidos.size(), "concedido", "concedidos"),
                    Lotes.cuenta(denegados.size(), "denegado", "denegados"),
                    Lotes.cuenta(heredados.size(), "devuelto a su rol", "devueltos a su rol")) + ".";
            return ApiResponse.ok(mensaje, armarTablero(usuario, quien));
        }));
    }

    /** Crear o actualizar el override del permiso para el usuario. */
    public ApiResponse<UsuarioPermisoResponse> otorgar(Long usuarioId, UsuarioPermisoOverrideRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        return Trazas.medir(log, "UsuarioPermisoService.otorgar", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            verificarNoProtegido(usuario);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            Permiso permiso = permisoRepository.findById(peticion.permisoId())
                    .orElseThrow(() -> new RecursoNoEncontradoException(
                            "No existe el permiso con id " + peticion.permisoId() + "."));
            guardia.exigirAutoridadSobre(actor, usuarioId);
            guardia.exigirPoseer(actor, List.of(permiso.getNombre()));

            boolean otorgado = peticion.otorgado();
            UsuarioPermiso override = usuarioPermisoRepository
                    .findByUsuarioIdAndPermisoId(usuarioId, permiso.getId())
                    .orElse(null);
            Map<String, Object> antes = override == null ? null : Detalle.de("otorgado", override.getOtorgado());
            LocalDateTime ahora = LocalDateTime.now();

            String mensaje;
            if (override == null) {
                override = new UsuarioPermiso();
                override.setUsuario(usuario);
                override.setPermiso(permiso);
                override.setCreadoPor(actor);
                override.setCreadoEn(ahora);
                mensaje = otorgado ? "Permiso concedido al usuario." : "Permiso denegado al usuario.";
            } else {
                mensaje = otorgado
                        ? "Ajuste actualizado: el permiso queda concedido."
                        : "Ajuste actualizado: el permiso queda denegado.";
            }
            override.setOtorgado(otorgado);
            override.setActualizadoPor(actor);
            override.setActualizadoEn(ahora);
            usuarioPermisoRepository.save(override);
            autorizacionCache.invalidar(usuarioId);

            Map<String, Object> despues = Detalle.de("usuario", usuario.getUsuario(),
                    "permiso", permiso.getNombre(), "otorgado", otorgado);
            auditoria.exito(ctx, AccionAuditoria.OVERRIDE_ESTABLECIDO, EntidadAuditoria.USUARIO_PERMISO,
                    usuarioId + ":" + permiso.getId(), Detalle.cambio(antes, despues));
            return ApiResponse.ok(mensaje, UsuarioPermisoResponse.of(override));
        }));
    }

    /** Eliminar el override y volver al calculo por rol. */
    public ApiResponse<Void> eliminar(Long usuarioId, Long permisoId) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Trazas.medir(log, "UsuarioPermisoService.eliminar", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            verificarNoProtegido(usuario);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            UsuarioPermiso override = usuarioPermisoRepository.findByUsuarioIdAndPermisoId(usuarioId, permisoId)
                    .orElseThrow(() -> new RecursoNoEncontradoException(
                            "El usuario no tiene un ajuste individual para el permiso con id " + permisoId + "."));
            String nombrePermiso = override.getPermiso().getNombre();
            guardia.exigirAutoridadSobre(actor, usuarioId);
            guardia.exigirPoseer(actor, List.of(nombrePermiso));
            Map<String, Object> antes = Detalle.de("usuario", usuario.getUsuario(),
                    "permiso", nombrePermiso, "otorgado", override.getOtorgado());
            usuarioPermisoRepository.eliminarPar(usuarioId, permisoId);
            autorizacionCache.invalidar(usuarioId);
            auditoria.exito(ctx, AccionAuditoria.OVERRIDE_ELIMINADO, EntidadAuditoria.USUARIO_PERMISO,
                    usuarioId + ":" + permisoId, Detalle.baja(antes));
            return null;
        }));
        return ApiResponse.<Void>ok("Ajuste individual eliminado.", null);
    }

    /** Overrides del usuario (grant y deny). */
    public ApiResponse<List<UsuarioPermisoResponse>> listarPorUsuario(Long usuarioId) {
        var lista = Trazas.medir(log, "UsuarioPermisoService.listarPorUsuario", () -> {
            obtenerUsuario(usuarioId);
            return usuarioPermisoRepository.deUsuario(usuarioId).stream()
                    .map(UsuarioPermisoResponse::of)
                    .toList();
        });
        return ApiResponse.ok("Ajustes individuales del usuario.", lista);
    }

    /** Solo los overrides deny (otorgado=FALSE). */
    public ApiResponse<List<UsuarioPermisoResponse>> listarDenegados(Long usuarioId) {
        var lista = Trazas.medir(log, "UsuarioPermisoService.listarDenegados", () -> {
            obtenerUsuario(usuarioId);
            return usuarioPermisoRepository.deUsuarioPorTipo(usuarioId, Boolean.FALSE).stream()
                    .map(UsuarioPermisoResponse::of)
                    .toList();
        });
        return ApiResponse.ok("Permisos denegados al usuario.", lista);
    }

    /** Permisos (entidad) sobre los que el usuario tiene un override. */
    public ApiResponse<List<PermisoResponse>> permisosConOverride(Long usuarioId) {
        var lista = Trazas.medir(log, "UsuarioPermisoService.permisosConOverride", () -> {
            obtenerUsuario(usuarioId);
            return usuarioPermisoRepository.deUsuario(usuarioId).stream()
                    .map(up -> PermisoResponse.of(up.getPermiso()))
                    .toList();
        });
        return ApiResponse.ok("Permisos con ajuste individual del usuario.", lista);
    }

    private static List<Long> ids(List<Cambio> cambios, Boolean despues) {
        return cambios.stream()
                .filter(c -> despues == null ? c.despues() == null : despues.equals(c.despues()))
                .map(c -> c.permiso().id())
                .toList();
    }

    private PermisosUsuarioTableroResponse armarTablero(Usuario usuario, GuardiaPrivilegios.Actor quien) {
        List<PermisoDelUsuarioResponse> permisos = tableros.permisosParaUsuario(usuario.getId()).stream()
                .map(f -> new PermisoDelUsuarioResponse(f.id(), f.nombre(), f.descripcion(), f.activo(),
                        f.roles() != null, f.roles(), f.excepcion(), quien.tiene(f.nombre())))
                .toList();
        Listas.avisarSiCorto(log, permisos.size(), "UsuarioPermisoService.tablero");
        return new PermisosUsuarioTableroResponse(usuario.getId(), usuario.getUsuario(),
                bloqueo(usuario, quien), permisos);
    }

    /** Por que quien mira no puede cambiar ningun ajuste de este usuario (null = puede). */
    private String bloqueo(Usuario usuario, GuardiaPrivilegios.Actor quien) {
        if (!quien.tiene("ASIGNAR_PERMISOS")) {
            return "No tienes permiso para modificar ajustes individuales.";
        }
        if (protecciones.esUsuarioProtegido(usuario.getUsuario())) {
            return motivoProtegido(usuario);
        }
        if (Protecciones.esAutoGestion(usuario.getId(), quien.id())) {
            return Protecciones.AUTO_GESTION;
        }
        return guardia.motivoAutoridadSobre(quien, usuario.getId());
    }

    private Usuario obtenerUsuario(Long id) {
        return usuarioRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario con id " + id + "."));
    }

    private void verificarNoProtegido(Usuario usuario) {
        if (protecciones.esUsuarioProtegido(usuario.getUsuario())) {
            throw new OperacionNoPermitidaException(motivoProtegido(usuario));
        }
    }

    private static String motivoProtegido(Usuario usuario) {
        return "El usuario '" + usuario.getUsuario()
                + "' está protegido: no se le pueden conceder ni quitar permisos individuales.";
    }
}
