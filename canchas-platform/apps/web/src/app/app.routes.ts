import { Routes } from '@angular/router';
import { MainLayout } from './shared/components/main-layout/main-layout';
import { authGuard, sessionGuard } from './core/guards/auth.guard';
import { superadminGuard, adminHomeGuard } from './core/guards/superadmin.guard';
import { profileCompletionGuard } from './core/guards/profile-completion.guard';

export const routes: Routes = [
  {
    path: '',
    component: MainLayout,
    canActivateChild: [profileCompletionGuard],
    children: [
      {
        path: 'mensajes',
        loadComponent: () => import('./features/jugador/mensajes/mensajes').then((m) => m.Mensajes),
      },
      {
        path: 'notificaciones',
        canActivate: [sessionGuard],
        loadComponent: () =>
          import('./features/jugador/notificaciones/notificaciones').then(
            (m) => m.NotificacionesPage,
          ),
      },
      {
        path: '',
        loadComponent: () => import('./features/jugador/home/home').then((m) => m.Home),
        data: {
          seo: {
            title: 'Canchero · Reserva tu cancha fácil y rápido',
            description:
              'Encuentra complejos deportivos verificados en Lima y Perú. Compara horarios reales, tarifas y reserva al instante.',
          },
        },
      },
      {
        path: 'buscar',
        loadComponent: () => import('./features/jugador/buscar/buscar').then((m) => m.Buscar),
        data: {
          seo: {
            title: 'Buscar canchas y jugadores | Canchero',
            description: 'Busca canchas sintéticas, sedes deportivas y jugadores en Canchero.',
          },
        },
      },
      {
        path: 'sedes',
        loadComponent: () => import('./features/jugador/sedes/sedes').then((m) => m.Sedes),
        data: {
          seo: {
            title: 'Sedes y canchas disponibles | Canchero',
            description:
              'Explora canchas de Fútbol 5, Fútbol 7, Vóley, Básquet, Pádel y Tenis verificadas en Lima y Perú.',
          },
        },
      },
      {
        path: 'canchas/:deporte',
        loadComponent: () => import('./features/jugador/sedes/sedes').then((m) => m.Sedes),
        data: {
          seo: {
            title: 'Canchas por deporte | Canchero',
            description:
              'Encuentra y reserva canchas verificadas por deporte en Lima y Perú al instante.',
          },
        },
      },
      {
        path: 'canchas/:deporte/:distrito',
        loadComponent: () => import('./features/jugador/sedes/sedes').then((m) => m.Sedes),
        data: {
          seo: {
            title: 'Canchas por deporte y distrito | Canchero',
            description:
              'Compara precios y horarios disponibles por deporte y distrito en complejos verificados.',
          },
        },
      },
      {
        path: 'torneos',
        loadComponent: () =>
          import('./features/jugador/torneos/torneos').then((m) => m.TorneosPage),
        data: {
          seo: {
            title: 'Torneos deportivos (Próximamente) | Canchero',
            description:
              'Regístrate para enterarte cuando lancemos ligas y torneos deportivos en complejos verificados de Canchero.',
          },
        },
      },
      {
        path: 'sedes/:id',
        loadComponent: () => import('./features/jugador/detalle/detalle').then((m) => m.Detalle),
      },
      {
        path: 'accesos',
        loadComponent: () =>
          import('./features/admin/reservas/access-check').then((m) => m.AccessCheck),
      },
      {
        path: 'pago/tarjeta',
        canActivate: [sessionGuard],
        loadComponent: () =>
          import('./features/jugador/checkout/card-payment').then((m) => m.CardPayment),
      },
      {
        path: 'pago/resultado',
        loadComponent: () =>
          import('./features/jugador/checkout/payment-result').then((m) => m.PaymentResult),
      },
      {
        path: 'checkout',
        loadComponent: () => import('./features/jugador/checkout/checkout').then((m) => m.Checkout),
      },
      {
        path: 'historial-pagos',
        canActivate: [sessionGuard],
        loadComponent: () =>
          import('./features/jugador/historial-pagos/historial-pagos').then(
            (m) => m.PaymentHistory,
          ),
      },
      {
        path: 'itinerario',
        loadComponent: () =>
          import('./features/jugador/itinerario/itinerario').then((m) => m.Itinerario),
        data: {
          seo: {
            title: 'Mi Itinerario | Canchero',
            description: 'Consulta tus reservas activas, reprogramaciones y pases digitales QR.',
          },
        },
      },
      {
        path: 'login',
        loadComponent: () => import('./features/jugador/auth/login/login').then((m) => m.Login),
        data: {
          seo: {
            title: 'Iniciar sesión | Canchero',
            description: 'Ingresa a tu cuenta de Canchero con correo o Google para reservar.',
          },
        },
      },
      {
        path: 'recuperar',
        loadComponent: () =>
          import('./features/jugador/auth/recuperar/recuperar').then((m) => m.Recuperar),
      },
      {
        path: 'auth/google/callback',
        loadComponent: () =>
          import('./features/jugador/auth/google-callback').then((m) => m.GoogleCallback),
      },
      {
        path: 'perfil',
        loadComponent: () =>
          import('./features/jugador/auth/player-profile').then((m) => m.PlayerProfilePage),
      },
      {
        path: 'perfiles/:id',
        loadComponent: () =>
          import('./features/jugador/auth/community-profile').then((m) => m.CommunityProfilePage),
      },
      {
        path: 'registro',
        loadComponent: () =>
          import('./features/jugador/auth/registro/registro').then((m) => m.Registro),
      },
      {
        path: 'registrar-sede',
        canActivate: [sessionGuard],
        loadComponent: () =>
          import('./features/jugador/owner-verification/owner-verification').then(
            (m) => m.OwnerVerificationPage,
          ),
        data: {
          seo: {
            title: 'Registra tu complejo deportivo | Canchero',
            description:
              'Afilia tu sede deportiva en Canchero con nuestro flujo de verificación y recibe reservas en línea.',
          },
        },
      },
      {
        path: 'cuenta',
        loadComponent: () =>
          import('./features/jugador/cuenta/cuenta').then((m) => m.AccountSettingsPage),
      },
      {
        path: 'ayuda',
        loadComponent: () => import('./features/jugador/ayuda/ayuda').then((m) => m.HelpCenterPage),
        data: {
          seo: {
            title: 'Preguntas frecuentes y ayuda | Canchero',
            description:
              'Resuelve dudas sobre pagos con Mercado Pago, cancelaciones, política de lluvia y verificación de canchas.',
          },
        },
      },
      {
        path: 'terminos',
        loadComponent: () => import('./features/jugador/legal/terminos').then((m) => m.TermsPage),
        data: {
          seo: {
            title: 'Términos y condiciones | Canchero',
            description:
              'Condiciones de uso, reservas y pagos en Canchero (borrador pendiente de revisión legal).',
          },
        },
      },
      {
        path: 'privacidad',
        loadComponent: () =>
          import('./features/jugador/legal/privacidad').then((m) => m.PrivacyPage),
        data: {
          seo: {
            title: 'Política de privacidad (Ley 29733) | Canchero',
            description:
              'Tratamiento de datos personales y derechos ARCO bajo la Ley N.° 29733 en Canchero.',
          },
        },
      },
      {
        path: 'libro-reclamaciones',
        loadComponent: () =>
          import('./features/jugador/legal/libro-reclamaciones').then(
            (m) => m.LibroReclamacionesPage,
          ),
        data: {
          seo: {
            title: 'Libro de Reclamaciones virtual | Canchero',
            description:
              'Registra reclamos o quejas conforme al Código de Protección y Defensa del Consumidor.',
          },
        },
      },
    ],
  },
  {
    path: 'superadmin',
    loadComponent: () =>
      import('./features/superadmin/layout/superadmin-layout').then((m) => m.SuperadminLayout),
    canActivate: [superadminGuard],
    canActivateChild: [superadminGuard],
    children: [
      {
        path: 'verificaciones',
        canActivate: [superadminGuard],
        loadComponent: () =>
          import('./features/admin/verificaciones/admin-verificaciones').then(
            (m) => m.AdminVerificaciones,
          ),
      },
      { path: '', redirectTo: 'dashboard', pathMatch: 'full' },
      {
        path: 'dashboard',
        loadComponent: () =>
          import('./features/superadmin/dashboard/superadmin-dashboard').then(
            (m) => m.SuperadminDashboard,
          ),
      },
      {
        path: 'sedes',
        loadComponent: () => import('./features/admin/sedes/admin-sedes').then((m) => m.AdminSedes),
      },
      {
        path: 'canchas',
        loadComponent: () =>
          import('./features/admin/canchas/admin-canchas').then((m) => m.AdminCanchas),
      },
      {
        path: 'moderacion',
        loadComponent: () =>
          import('./features/admin/moderacion/moderacion').then((m) => m.Moderacion),
      },
      {
        path: 'usuarios',
        loadComponent: () =>
          import('./features/admin/usuarios/admin-usuarios').then((m) => m.AdminUsuarios),
      },
      {
        path: 'pagos',
        loadComponent: () =>
          import('./features/superadmin/finance/platform-finance').then((m) => m.PlatformFinance),
      },
      {
        path: 'auditoria',
        loadComponent: () =>
          import('./features/superadmin/audit/platform-audit').then((m) => m.PlatformAudit),
      },
      {
        path: 'terminos',
        loadComponent: () =>
          import('./features/superadmin/terms/terms-editor').then((m) => m.TermsEditorComponent),
      },
      {
        path: 'apariencia',
        loadComponent: () =>
          import('./features/superadmin/appearance/platform-appearance').then(
            (m) => m.PlatformAppearance,
          ),
      },
    ],
  },
  {
    path: 'admin',
    loadComponent: () => import('./features/admin/layout/admin-layout').then((m) => m.AdminLayout),
    canActivate: [authGuard, profileCompletionGuard],
    canActivateChild: [authGuard, profileCompletionGuard],
    children: [
      {
        path: '',
        pathMatch: 'full',
        canActivate: [adminHomeGuard],
        loadComponent: () =>
          import('./features/admin/dashboard/global-dashboard').then((m) => m.GlobalDashboard),
      },
      {
        path: 'moderacion',
        loadComponent: () =>
          import('./features/admin/moderacion/moderacion').then((m) => m.Moderacion),
      },
      {
        path: 'accesos',
        loadComponent: () =>
          import('./features/admin/reservas/access-check').then((m) => m.AccessCheck),
      },
      {
        path: 'sedes',
        loadComponent: () => import('./features/admin/sedes/admin-sedes').then((m) => m.AdminSedes),
      },
      {
        path: 'canchas',
        loadComponent: () =>
          import('./features/admin/canchas/admin-canchas').then((m) => m.AdminCanchas),
      },
      {
        path: 'reservas',
        loadComponent: () =>
          import('./features/admin/reservas/admin-reservas').then((m) => m.AdminReservas),
      },
      {
        path: 'caja',
        loadComponent: () => import('./features/admin/caja/admin-caja').then((m) => m.AdminCaja),
      },
      {
        path: 'pos',
        loadComponent: () => import('./features/admin/pos/admin-pos').then((m) => m.AdminPos),
      },
      {
        path: 'catalogo',
        loadComponent: () =>
          import('./features/admin/catalogo/admin-catalogo').then((m) => m.AdminCatalogo),
      },
      {
        path: 'inventario',
        loadComponent: () =>
          import('./features/admin/inventario/admin-inventario').then((m) => m.AdminInventario),
      },
      {
        path: 'compras',
        loadComponent: () =>
          import('./features/admin/compras/admin-compras').then((m) => m.AdminCompras),
      },
      {
        path: 'creditos',
        loadComponent: () =>
          import('./features/admin/creditos/admin-creditos').then((m) => m.AdminCreditos),
      },
      {
        path: 'finanzas',
        loadComponent: () =>
          import('./features/admin/finanzas/admin-finanzas').then((m) => m.AdminFinanzas),
      },
      {
        path: 'personalizacion',
        loadComponent: () =>
          import('./features/admin/personalizacion/admin-personalizacion').then(
            (m) => m.AdminPersonalizacion,
          ),
      },
      {
        path: 'configuracion',
        loadComponent: () =>
          import('./features/admin/configuracion/admin-configuracion').then(
            (m) => m.AdminConfiguracion,
          ),
      },
      {
        path: 'reportes',
        loadComponent: () =>
          import('./features/admin/reportes/admin-reportes').then((m) => m.AdminReportes),
      },
      {
        path: 'personal',
        loadComponent: () =>
          import('./features/admin/personal/admin-personal').then((m) => m.AdminPersonal),
      },
      {
        path: 'usuarios',
        loadComponent: () =>
          import('./features/admin/usuarios/admin-usuarios').then((m) => m.AdminUsuarios),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];
