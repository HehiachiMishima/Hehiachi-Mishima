import { Service, inject } from '@angular/core';
import { Observable } from 'rxjs';
import {
  CambiosLote,
  Permiso,
  PermisosRolTablero,
  Rol,
  RolActualizarRequest,
  RolCrearRequest,
  RolFiltro,
  Usuario,
} from '../models';
import { Api } from './api';

@Service()
export class RolesApi {
  private readonly api = inject(Api);

  listar(): Observable<Rol[]> {
    return this.api.get<Rol[]>('/roles');
  }

  buscar(filtro: RolFiltro): Observable<Rol[]> {
    return this.api.get<Rol[]>('/roles/buscar', { ...filtro });
  }

  obtener(id: number): Observable<Rol> {
    return this.api.get<Rol>(`/roles/${id}`);
  }

  crear(peticion: RolCrearRequest): Observable<Rol> {
    return this.api.post<Rol>('/roles', peticion);
  }

  actualizar(id: number, peticion: RolActualizarRequest): Observable<Rol> {
    return this.api.put<Rol>(`/roles/${id}`, peticion);
  }

  eliminar(id: number): Observable<void> {
    return this.api.delete<void>(`/roles/${id}`);
  }

  /** `motivo` (opcional, máx. 200) queda en el detalle de la auditoría. */
  cambiarActivo(id: number, activo: boolean, motivo?: string): Observable<Rol> {
    return this.api.patch<Rol>(`/roles/${id}/activo`, motivo ? { activo, motivo } : { activo });
  }

  /** Tablero de permisos del rol: catálogo, los del rol y qué puede mover quien mira. */
  tableroPermisos(id: number): Observable<PermisosRolTablero> {
    return this.api.get<PermisosRolTablero>(`/roles/${id}/permisos/tablero`);
  }

  /** Guarda en una sola petición los permisos movidos en el tablero (todo o nada). */
  actualizarPermisos(id: number, cambios: CambiosLote): Observable<PermisosRolTablero> {
    return this.api.patch<PermisosRolTablero>(`/roles/${id}/permisos`, cambios);
  }

  permisos(id: number): Observable<Permiso[]> {
    return this.api.get<Permiso[]>(`/roles/${id}/permisos`);
  }

  asignarPermiso(id: number, permisoId: number): Observable<unknown> {
    return this.api.post(`/roles/${id}/permisos`, { permisoId });
  }

  quitarPermiso(id: number, permisoId: number): Observable<void> {
    return this.api.delete<void>(`/roles/${id}/permisos/${permisoId}`);
  }

  usuarios(id: number): Observable<Usuario[]> {
    return this.api.get<Usuario[]>(`/roles/${id}/usuarios`);
  }
}
