export type FaqCategory = 'todas' | 'reservas' | 'pagos' | 'sedes' | 'seguridad';

export interface FaqItem {
  id: string;
  category: Exclude<FaqCategory, 'todas'>;
  categoryLabel: string;
  question: string;
  answer: string;
  proposalNote?: string;
  keywords: string[];
}

export const SUPPORT_CONFIG = {
  supportEmail: 'soporte@canchero.pe',
  // El número oficial de WhatsApp está pendiente de configuración antes de habilitar atención por WhatsApp.
  whatsappNumber: null as string | null,
  supportHours: {
    start: 8,
    end: 23,
    timeZone: 'America/Lima',
  },
};

export const FAQ_ITEMS: FaqItem[] = [
  {
    id: 'reservar',
    category: 'reservas',
    categoryLabel: 'Reservas de Canchas',
    question: '¿Cómo reservo una cancha deportiva en Canchero?',
    answer:
      'Para reservar una cancha, ve a la sección "Sedes", selecciona el complejo deportivo de tu preferencia, elige la cancha (Fútbol 5, 7, 11, etc.), fecha y horario disponible. Haz clic en "Continuar al pago" para completar tu reserva en línea mediante pasarela segura o pago parcial según la sede. La reserva y el pase digital se habilitan en tu Itinerario después de verificar la aprobación del pago.',
    keywords: ['reservar', 'cancha', 'horario', 'alquilar', 'partido', 'cómo reservar', 'sedes'],
  },
  {
    id: 'cancelar',
    category: 'reservas',
    categoryLabel: 'Reservas de Canchas',
    question: '¿Cómo puedo cancelar o reprogramar mi partido?',
    answer:
      'Revisa la reserva en "Mis reservas" (Itinerario) y consulta las condiciones específicas de la sede antes de solicitar un cambio o cancelación. Los plazos y alternativas pueden variar por sede y tipo de pago; cancelar no confirma una devolución automática. Si la sede no puede prestar el servicio, contacta a la sede y a Canchero para registrar el caso.',
    keywords: [
      'cancelar',
      'reprogramar',
      'devolución',
      'anular',
      'cambiar hora',
      'cambio de fecha',
    ],
  },
  {
    id: 'pagos',
    category: 'pagos',
    categoryLabel: 'Pagos y seguridad',
    question: '¿Cómo pago y qué medios aceptan?',
    answer:
      'El pago en línea se procesa de forma cifrada mediante Mercado Pago con tarjetas de débito/crédito (Visa, Mastercard y demás marcas habilitadas) y las billeteras digitales activas en la pasarela según tu entorno. Canchero nunca almacena el número completo de tu tarjeta ni tu código CVV.',
    keywords: ['pagos', 'medios', 'tarjeta', 'visa', 'mastercard', 'yape', 'plin', 'mercado pago'],
  },
  {
    id: 'cancelar-reprogramar',
    category: 'reservas',
    categoryLabel: 'Reservas',
    question: '¿Puedo cancelar o reprogramar? ¿Hasta cuándo?',
    answer:
      'Sí. Puedes cancelar o reprogramar gratis hasta 24 horas antes del inicio del partido desde "Mi Itinerario" (sujeto a aprobación y revisión legal definitiva, y a las condiciones mostradas antes de pagar). Dentro de las últimas 24 horas aplican las condiciones particulares informadas por cada complejo.',
    proposalNote: 'Política propuesta · Pendiente de revisión legal',
    keywords: ['cancelar', 'reprogramar', '24 horas', 'anular', 'cambiar hora', 'itinerario'],
  },
  {
    id: 'lluvia',
    category: 'reservas',
    categoryLabel: 'Clima y lluvia',
    question: '¿Qué pasa si llueve?',
    answer:
      'Si la lluvia realmente impide jugar o vuelve insegura la cancha al aire libre, se reprograma sin penalidad (no te cobran por cambiar). Si eliges un horario más caro, pagas solo la diferencia; si eliges uno más barato, te devuelven la diferencia. Si no existe un horario razonable para reprogramar, corresponde la devolución del dinero. Además, usamos la API de clima para avisarte preventivamente si se espera lluvia en la ubicación y horario de la cancha (no la de tu teléfono) y ofrecerte "solicitar reprogramación"; luego el complejo revisa el estado real del campo para aplicar el cambio sin penalidad. El pronóstico es un aviso preventivo y no cancela ni devuelve dinero automáticamente. Todas estas condiciones se publican antes de pagar; cada complejo puede ofrecer reglas más favorables siempre mostrándolas antes de reservar.',
    proposalNote: 'Propuesta por lluvia · Pendiente de aprobación y revisión legal',
    keywords: [
      'lluvia',
      'clima',
      'reprogramar',
      'diferencia',
      'pronóstico',
      'aire libre',
      'insegura',
    ],
  },
  {
    id: 'cancha-real',
    category: 'seguridad',
    categoryLabel: 'Verificación',
    question: '¿Cómo sé que la cancha es real?',
    answer:
      'Solo publicamos como "Verificada" a complejos deportivos que aprobaron nuestro proceso anti-fraude por capas: validación de identidad con DNI y selfie, verificación de RUC cuando corresponde, documento del local (licencia, contrato o título), fotografía real con código único y ubicación GPS, recorrido en vivo por videollamada y validación de titularidad de la cuenta receptora.',
    keywords: ['real', 'verificada', 'estafa', 'fraude', 'dni', 'sunat', 'seguridad', 'confianza'],
  },
  {
    id: 'no-dejan-entrar',
    category: 'seguridad',
    categoryLabel: 'Protección al jugador',
    question: '¿Qué pasa si llego y no me dejan entrar?',
    answer:
      'Abre "Mi Itinerario" o la ficha de la sede y pulsa "Reportar problema" ("la cancha no existe" o "no me dejaron entrar"). Revisaremos la incidencia y, si corresponde una devolución, se mostrará como pendiente hasta recibir la confirmación de Mercado Pago. El bloqueo interno del saldo no equivale a retener dinero en el proveedor.',
    proposalNote: 'Las devoluciones requieren confirmación del proveedor',
    keywords: ['no me dejaron entrar', 'no existe', 'reportar problema', 'reembolso', 'retención'],
  },
  {
    id: 'registrar-cancha',
    category: 'sedes',
    categoryLabel: 'Dueños de sede',
    question: '¿Cómo registro mi cancha y cuánto cuesta?',
    answer:
      'Inicia sesión y entra a "Registrar mi sede" (/registrar-sede) para completar el formulario guiado por pasos con tu identidad, documento del complejo, fotos de la cancha con código de verificación y cuenta bancaria o billetera del titular. La evaluación y verificación inicial no tienen costo de inscripción; las condiciones comerciales vigentes se informan antes de activar tu sede.',
    keywords: ['registrar', 'dueño', 'complejo', 'cuánto cuesta', 'costo', 'afiliar', 'sede'],
  },
  {
    id: 'cuando-devuelven-dinero',
    category: 'pagos',
    categoryLabel: 'Devoluciones',
    question: '¿Cuándo me devuelven el dinero?',
    answer:
      'Corresponde devolución cuando cancelas dentro del plazo permitido (hasta 24 horas antes del partido), cuando la lluvia impide jugar con seguridad y no existe un horario razonable para reprogramar (o queda diferencia a favor), o tras confirmarse un reporte de incidencia en el ingreso. La devolución se gestiona por el mismo medio de pago según los tiempos de acreditación de Mercado Pago y tu entidad bancaria.',
    proposalNote: 'Plazos de devolución sujetos a revisión legal y pasarela',
    keywords: ['devuelven', 'dinero', 'reembolso', 'devolución', 'diferencia', 'plazo'],
  },
  {
    id: 'pase-digital',
    category: 'reservas',
    categoryLabel: 'Acceso QR',
    question: '¿Qué debo presentar al llegar al complejo deportivo?',
    answer:
      'Solo muestra tu Pase Digital con código QR desde "Mi Itinerario" en tu celular. El personal autorizado de la sede lo escanea en recepción desde 15 minutos antes de tu turno para registrar tu ingreso.',
    keywords: ['pase', 'código qr', 'ingreso', 'llegar', 'entrada', 'recepción'],
  },
];

export function buildFaqJsonLd(items: readonly FaqItem[]): string {
  const payload = {
    '@context': 'https://schema.org',
    '@type': 'FAQPage',
    mainEntity: items.map((item) => ({
      '@type': 'Question',
      name: item.question,
      acceptedAnswer: {
        '@type': 'Answer',
        text: item.proposalNote ? `${item.answer} (${item.proposalNote}).` : item.answer,
      },
    })),
  };
  return JSON.stringify(payload);
}

export function getSupportAvailability(): { active: boolean; message: string; submessage: string } {
  try {
    const now = new Date();
    const formatter = new Intl.DateTimeFormat('es-PE', {
      timeZone: SUPPORT_CONFIG.supportHours.timeZone,
      hour: 'numeric',
      minute: 'numeric',
      hour12: false,
    });
    const parts = formatter.formatToParts(now);
    const hour = parseInt(parts.find((p) => p.type === 'hour')?.value || '12', 10);

    const { start, end } = SUPPORT_CONFIG.supportHours;
    const isActive = hour >= start && hour < end;

    if (isActive) {
      return {
        active: true,
        message: 'Soporte por correo activo',
        submessage: 'Horario referencial: Lun–Dom 08:00 a 23:00 (America/Lima)',
      };
    }
    return {
      active: false,
      message: 'Fuera de horario',
      submessage: 'Responderemos tu correo desde las 08:00 a. m.',
    };
  } catch {
    return {
      active: true,
      message: 'Soporte por correo',
      submessage: 'Horario referencial: Lun–Dom 08:00 a 23:00',
    };
  }
}

export function buildSupportMailtoUrl(bookingCode?: string): string {
  const subject = bookingCode
    ? `Consulta sobre reserva #${bookingCode} - Canchero`
    : 'Consulta de soporte - Canchero';
  return `mailto:${SUPPORT_CONFIG.supportEmail}?subject=${encodeURIComponent(subject)}`;
}
