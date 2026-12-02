export type UserRole =
  | 'PLAYER'
  | 'OWNER'
  | 'dueno'
  | 'cliente'
  | 'userPremium'
  | 'operador'
  | 'admin'
  | 'superadmin'
  | 'caja'
  | 'cajero'
  | 'almacen'
  | 'ayudante';

export interface User {
  id: string;
  id_usuario?: string;
  nombre: string;
  apellido?: string;
  correo?: string;
  email: string;
  rol: UserRole;
  verificacionDuenoRequerida?: boolean;
  id_rol?: number;
  telefono?: string;
  password?: string;
  password_hash?: string;
  estado?: string;
}
