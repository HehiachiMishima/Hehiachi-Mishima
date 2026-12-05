package oracle.admin.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import oracle.admin.model.Rol;
import oracle.admin.model.Usuario;
import oracle.admin.model.UsuarioRol;
import oracle.admin.repository.RolRepository;
import oracle.admin.repository.TableroAccesosRepository;
import oracle.admin.repository.TableroAccesosRepository.FilaRol;
import oracle.admin.repository.UsuarioRepository;
import oracle.admin.repository.UsuarioRolRepository;
import oracle.admin.request.UsuarioRolAsignarRequest;
import oracle.admin.request.UsuarioRolesLoteRequest;
import oracle.admin.response.RolResponse;
import oracle.admin.response.RolTableroResponse;
import oracle.admin.response.RolesUsuarioTableroResponse;
import oracle.admin.response.UsuarioResponse;
import oracle.admin.response.UsuarioRolResponse;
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
 * Asignacion usuario-rol (usuarios_roles): dar y quitar roles. Solo sobre
 * usuarios con menos o iguales privilegios que el actor, y solo roles cuyos
 * permisos el actor tiene (ADMINISTRADOR: solo otro ADMINISTRADOR).
 */
@Slf4j
@Service
public class UsuarioRolService {

    private final UsuarioRepository usuarioRepository;
    private final RolRepository rolRepository;
    private final UsuarioRolRepository usuarioRolRepository;
    private final AutorizacionCache autorizacionCache;
    private final Transacciones transacciones;
    private final Protecciones protecciones;
    private final GuardiaPrivilegios guardia;
    private final RegistroAuditoria auditoria;
    private final TableroAccesosRepository tableros;

    public UsuarioRolService(
            UsuarioRepository usuarioRepository,
            RolRepository rolRepository,
            UsuarioRolRepository usuarioRolRepository,
            AutorizacionCache autorizacionCache,
            Transacciones transacciones,
            Protecciones protecciones,
            GuardiaPrivilegios guardia,
            RegistroAuditoria auditoria,
            TableroAccesosRepository tableros) {
        this.usuarioRepository = usuarioRepository;
        this.rolRepository = rolRepository;
        this.usuarioRolRepository = usuarioRolRepository;
        this.autorizacionCache = autorizacionCache;
        this.transacciones = transacciones;
        this.protecciones = protecciones;
        this.guardia = guardia;
        this.auditoria = auditoria;
        this.tableros = tableros;
    }

    /**
     * Tablero de roles del usuario: el catalogo marcando los suyos y, para quien
     * mira, por que no puede editar (bloqueo) o pasar cada rol de lado.
     */
    public ApiResponse<RolesUsuarioTableroResponse> tablero(Long usuarioId) {
        Long actor = ActorActual.id();
        var tablero = Trazas.medir(log, "UsuarioRolService.tablero", () -> transacciones.consultar(() ->
                armarTablero(obtenerUsuario(usuarioId), guardia.actor(actor))));
        return ApiResponse.ok("Tablero de roles del usuario.", tablero);
    }

    /**
     * Guarda de una vez los cambios del tablero: agrega y quita roles con las
     * mismas reglas que asignar/quitar, todo o nada. Lo que ya estaba asi no
     * cuenta como cambio. Devuelve el tablero actualizado.
     */
    public ApiResponse<RolesUsuarioTableroResponse> actualizarLote(Long usuarioId, UsuarioRolesLoteRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Set<Long> agregar = Lotes.unicos(peticion.agregar());
        Set<Long> quitar = Lotes.unicos(peticion.quitar());
        Lotes.exigirCambios(agregar.size() + quitar.size());
        Lotes.exigirDisjuntos(agregar, "agregar", quitar, "quitar");
        return Trazas.medir(log, "UsuarioRolService.actualizarLote", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            tableros.bloquearUsuario(usuarioId);
            verificarNoProtegido(usuario);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            GuardiaPrivilegios.Actor quien = guardia.actor(actor);
            GuardiaPrivilegios.lanzarSi(guardia.motivoAutoridadSobre(quien, usuarioId));

            Set<Long> pedidos = Lotes.union(agregar, quitar);
            Map<Long, FilaRol> roles = Lotes.exigirExistentes(pedidos,
                    tableros.rolesPorId(usuarioId, pedidos), FilaRol::id, "rol");
            Set<Long> actuales = tableros.rolesAsignados(usuarioId);
            List<FilaRol> altas = agregar.stream().filter(id -> !actuales.contains(id)).map(roles::get).toList();
            List<FilaRol> bajas = quitar.stream().filter(actuales::contains).map(roles::get).toList();
            for (FilaRol rol : altas) {
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.motivoRolAdmin(quien, rol.nombre()));
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.motivoPoseerRol(
                        quien, rol.permisosActivos(), rol.permisosInactivos()));
            }
            for (FilaRol rol : bajas) {
                GuardiaPrivilegios.lanzarSi(GuardiaPrivilegios.motivoRolAdmin(quien, rol.nombre()));
            }
            if (altas.isEmpty() && bajas.isEmpty()) {
                return ApiResponse.ok("Sin cambios: el usuario ya estaba así.", armarTablero(usuario, quien));
            }

            if (!altas.isEmpty()) {
                tableros.agregarRoles(usuarioId, altas.stream().map(FilaRol::id).toList(), actor);
            }
            if (!bajas.isEmpty()) {
                tableros.quitarRoles(usuarioId, bajas.stream().map(FilaRol::id).toList());
            }
            autorizacionCache.invalidar(usuarioId);

            for (FilaRol rol : altas) {
                auditoria.exito(ctx, AccionAuditoria.ROL_ASIGNADO, EntidadAuditoria.USUARIO_ROL,
                        usuarioId + ":" + rol.id(), Detalle.de("usuario", usuario.getUsuario(), "rol", rol.nombre()));
            }
            for (FilaRol rol : bajas) {
                auditoria.exito(ctx, AccionAuditoria.ROL_REVOCADO, EntidadAuditoria.USUARIO_ROL,
                        usuarioId + ":" + rol.id(), Detalle.de("usuario", usuario.getUsuario(), "rol", rol.nombre()));
            }
            String mensaje = "Roles guardados: " + Lotes.resumen(
                    Lotes.cuenta(altas.size(), "agregado", "agregados"),
                    Lotes.cuenta(bajas.size(), "quitado", "quitados")) + ".";
            return ApiResponse.ok(mensaje, armarTablero(usuario, quien));
        }));
    }

    /** Asignar un rol al usuario (unico por par). */
    public ApiResponse<UsuarioRolResponse> asignar(Long usuarioId, UsuarioRolAsignarRequest peticion) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        return Trazas.medir(log, "UsuarioRolService.asignar", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            verificarNoProtegido(usuario);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            Rol rol = obtenerRol(peticion.rolId());
            guardia.exigirAutoridadSobre(actor, usuarioId);
            guardia.exigirAdministradorSiRolAdmin(actor, rol.getNombre());
            guardia.exigirPoseerPermisosDeRol(actor, rol.getId());

            if (usuarioRolRepository.existsByUsuarioIdAndRolId(usuarioId, rol.getId())) {
                throw new ConflictoException("El usuario '" + usuario.getUsuario()
                        + "' ya tiene el rol '" + rol.getNombre() + "'.");
            }

            UsuarioRol asignacion = new UsuarioRol();
            asignacion.setUsuario(usuario);
            asignacion.setRol(rol);
            asignacion.setCreadoPor(actor);
            asignacion.setCreadoEn(LocalDateTime.now());
            usuarioRolRepository.save(asignacion);
            autorizacionCache.invalidar(usuarioId);

            auditoria.exito(ctx, AccionAuditoria.ROL_ASIGNADO, EntidadAuditoria.USUARIO_ROL,
                    usuarioId + ":" + rol.getId(),
                    Detalle.de("usuario", usuario.getUsuario(), "rol", rol.getNombre()));
            return ApiResponse.ok("Rol asignado.", UsuarioRolResponse.of(asignacion));
        }));
    }

    /** Quitar un rol al usuario. */
    public ApiResponse<Void> quitar(Long usuarioId, Long rolId) {
        Long actor = ActorActual.id();
        ContextoAuditoria ctx = ContextoAuditoria.actual();
        Trazas.medir(log, "UsuarioRolService.quitar", () -> transacciones.ejecutar(() -> {
            Usuario usuario = obtenerUsuario(usuarioId);
            Protecciones.verificarNoAutoGestion(usuarioId, actor);
            verificarNoProtegido(usuario);
            Rol rol = obtenerRol(rolId);
            guardia.exigirAutoridadSobre(actor, usuarioId);
            guardia.exigirAdministradorSiRolAdmin(actor, rol.getNombre());
            if (!usuarioRolRepository.existsByUsuarioIdAndRolId(usuarioId, rolId)) {
                throw new RecursoNoEncontradoException("El usuario '" + usuario.getUsuario()
                        + "' no tiene el rol '" + rol.getNombre() + "'.");
            }
            usuarioRolRepository.eliminarPar(usuarioId, rolId);
            autorizacionCache.invalidar(usuarioId);
            auditoria.exito(ctx, AccionAuditoria.ROL_REVOCADO, EntidadAuditoria.USUARIO_ROL,
                    usuarioId + ":" + rolId,
                    Detalle.de("usuario", usuario.getUsuario(), "rol", rol.getNombre()));
            return null;
        }));
        return ApiResponse.<Void>ok("Rol quitado.", null);
    }

    /** Roles del usuario. */
    public ApiResponse<List<RolResponse>> listarPorUsuario(Long usuarioId) {
        var lista = Trazas.medir(log, "UsuarioRolService.listarPorUsuario", () -> {
            obtenerUsuario(usuarioId);
            return usuarioRolRepository.rolesDeUsuario(usuarioId).stream()
                    .map(RolResponse::of)
                    .toList();
        });
        return ApiResponse.ok("Roles del usuario.", lista);
    }

    /** Usuarios que tienen un rol (impacto antes de desactivarlo o quitarle permisos). */
    public ApiResponse<List<UsuarioResponse>> listarPorRol(Long rolId) {
        Long actor = ActorActual.id();
        var resultado = Trazas.medir(log, "UsuarioRolService.listarPorRol", () -> {
            if (!rolRepository.existsById(rolId)) {
                throw new RecursoNoEncontradoException("No existe el rol con id " + rolId + ".");
            }
            List<UsuarioResponse> lista = usuarioRolRepository.usuariosDeRol(rolId, Listas.limitado()).stream()
                    .map(u -> UsuarioResponse.of(u,
                            protecciones.esUsuarioProtegido(u.getUsuario()) || u.getId().equals(actor)))
                    .toList();
            Listas.avisarSiCorto(log, lista.size(), "UsuarioRolService.listarPorRol");
            return lista;
        });
        return ApiResponse.ok("Usuarios con el rol.", resultado);
    }

    private RolesUsuarioTableroResponse armarTablero(Usuario usuario, GuardiaPrivilegios.Actor quien) {
        List<RolTableroResponse> roles = tableros.rolesParaUsuario(usuario.getId()).stream()
                .map(f -> {
                    String rolAdmin = GuardiaPrivilegios.motivoRolAdmin(quien, f.nombre());
                    String dar = rolAdmin != null ? rolAdmin
                            : GuardiaPrivilegios.motivoPoseerRol(quien, f.permisosActivos(), f.permisosInactivos());
                    return new RolTableroResponse(f.id(), f.nombre(), f.descripcion(), f.activo(),
                            Protecciones.esRolAdministrador(f.nombre()), f.asignado(),
                            f.permisosActivos().size() + f.permisosInactivos().size(), f.usuarios(),
                            f.permisosActivos(), dar, rolAdmin);
                })
                .toList();
        Listas.avisarSiCorto(log, roles.size(), "UsuarioRolService.tablero");
        return new RolesUsuarioTableroResponse(usuario.getId(), usuario.getUsuario(),
                bloqueo(usuario, quien), roles);
    }

    /** Por que quien mira no puede cambiar ningun rol de este usuario (null = puede). */
    private String bloqueo(Usuario usuario, GuardiaPrivilegios.Actor quien) {
        if (!quien.tiene("ASIGNAR_ROLES")) {
            return "No tienes permiso para asignar roles.";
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

    private Rol obtenerRol(Long id) {
        return rolRepository.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el rol con id " + id + "."));
    }

    private void verificarNoProtegido(Usuario usuario) {
        if (protecciones.esUsuarioProtegido(usuario.getUsuario())) {
            throw new OperacionNoPermitidaException(motivoProtegido(usuario));
        }
    }

    private static String motivoProtegido(Usuario usuario) {
        return "El usuario '" + usuario.getUsuario() + "' está protegido: no se pueden cambiar sus roles.";
    }
}
