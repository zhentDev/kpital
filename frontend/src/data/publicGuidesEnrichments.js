/**
 * Enriquecimiento editorial (E-E-A-T), tablas comparativas, casos prácticos numéricos,
 * fuentes normativas oficiales y 4 nuevas guías técnicas de finanzas personales en Colombia.
 */

export const GUIDE_ENRICHMENTS = {
  "cdt-colombia": {
    datePublished: "2026-08-18",
    dateModified: "2026-12-18",
    table: {
      title: "Comparativa práctica: $10.000.000 COP en CDT a distintos plazos (Base 365, ReteFuente 4%, IPC 5.2%)",
      headers: ["Plazo", "Tasa Bruta E.A.", "Interés Bruto", "ReteFuente (4%)", "Interés Neto", "Tasa Real Anual (Fisher)"],
      rows: [
        ["90 días", "10.20% E.A.", "$242.596", "-$9.704", "$232.892", "+4.37% real"],
        ["180 días", "11.00% E.A.", "$528.596", "-$21.144", "$507.452", "+5.09% real"],
        ["360 días", "11.50% E.A.", "$1.133.429", "-$45.337", "$1.088.092", "+5.54% real"],
        ["540 días", "11.20% E.A.", "$1.701.142", "-$68.046", "$1.633.096", "+5.27% real"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: ¿Conviene mover $15.000.000 COP desde una cuenta no exenta para ganar +0.8% E.A. a 90 días?",
      paragraphs: [
        "Supón que tienes $15.000.000 COP en un banco tradicional que te ofrece un CDT a 90 días al 10.0% E.A. (neto aproximado tras 4% de ReteFuente: $342.490 COP). Otro banco digital ofrece 10.8% E.A. a 90 días (neto aproximado: $368.920 COP), es decir, $26.430 COP adicionales.",
        "Sin embargo, si transfieres desde una cuenta que NO está marcada como exenta de 4x1000, el GMF te descuenta $60.000 COP de entrada (0.4% × $15.000.000). Resultado neto real del cambio: +$26.430 − $60.000 = -$33.570 COP de pérdida. Para plazos cortos menores a 120 días, el 4x1000 suele destruir diferenciales de tasa menores a 1.5% E.A.; solo compensa cuando transfieres desde tu cuenta exenta (hasta 350 UVT/mes) o alargas el horizonte a 180–360 días.",
      ],
    },
    sources: [
      "Superintendencia Financiera de Colombia (SFC) — Tasas de captación de CDTs y entidades vigiladas.",
      "Estatuto Tributario de Colombia (Arts. 395 y 396) — Retención en la fuente del 4% sobre rendimientos financieros.",
      "FOGAFIN — Cobertura del seguro de depósitos hasta $50.000.000 COP por depositante y entidad inscrita.",
    ],
  },
  "inflacion-real": {
    datePublished: "2026-08-25",
    dateModified: "2026-12-18",
    table: {
      title: "Efecto compuesto a 5 años: tasa nominal vs. poder adquisitivo real (IPC promedio 5.5% anual)",
      headers: ["Instrumento", "Retorno Nominal E.A.", "Retorno Real (Fisher)", "Valor Nominal ($10M)", "Poder de Compra Real ($10M hoy)"],
      rows: [
        ["Cuenta ahorro tradicional", "1.50%", "-3.79% anual", "$10.772.840", "$8.242.900 (-17.6%)"],
        ["Cuenta remunerada neta", "9.60%", "+3.89% anual", "$15.814.900", "$12.100.600 (+21.0%)"],
        ["CDT neto promedio", "10.60%", "+4.83% anual", "$16.549.500", "$12.662.700 (+26.6%)"],
        ["Portafolio ETF global (COP)", "13.00%", "+7.11% anual", "$18.424.350", "$14.097.200 (+41.0%)"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Doble deflactación de un ETF en USD para un inversionista que vive en Colombia",
      paragraphs: [
        "Si compraste un ETF del S&P 500 por $2.000 USD cuando la TRM estaba en $4.000 COP ($8.000.000 COP) y un año después el ETF subió +12% a $2.240 USD mientras la TRM pasó a $4.160 COP (+4% de depreciación del peso), tu capital en pesos equivale a $9.318.400 COP (+16.48% nominal en COP).",
        "Al deflactar por la inflación colombiana del 5.5% mediante la ecuación de Fisher: (1.1648 / 1.055) − 1 = +10.41% de rentabilidad real en tu moneda de consumo. En contraste, si la TRM hubiera caído 8% a $3.680 COP, tu retorno nominal en COP habría sido apenas +3.04% y tu retorno real negativo (-2.33%) pese a ver +12% verde en dólares.",
      ],
    },
    sources: [
      "DANE — Índice de Precios al Consumidor (IPC) mensual y variación anual en Colombia.",
      "Banco de la República — Series históricas de TRM (USD/COP) e inflación básica.",
    ],
  },
  "interes-compuesto-dca": {
    datePublished: "2026-09-02",
    dateModified: "2026-12-19",
    table: {
      title: "Proyección DCA: aporte mensual constante de $500.000 COP a distintas tasas reales compuestas",
      headers: ["Horizonte", "Capital Aportado", "Al 5% Real Anual", "Al 7% Real Anual", "Al 9% Real Anual"],
      rows: [
        ["5 años (60 meses)", "$30.000.000", "$34.003.000", "$35.796.000", "$37.712.000"],
        ["10 años (120 meses)", "$60.000.000", "$77.641.000", "$86.542.000", "$96.757.000"],
        ["15 años (180 meses)", "$90.000.000", "$133.644.000", "$158.481.000", "$189.203.000"],
        ["20 años (240 meses)", "$120.000.000", "$205.517.000", "$260.463.000", "$333.943.000"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Por qué el tiempo vence al monto inicial en interés compuesto",
      paragraphs: [
        "Compara dos inversionistas al 7% real anual: Ana empieza a los 25 años aportando $400.000 COP/mes durante 10 años ($48 millones aportados) y luego deja el capital invertido sin aportar un peso más hasta los 55 años. Al llegar a los 55, su capital real supera los $268 millones COP.",
        "Carlos empieza a los 35 años aportando los mismos $400.000 COP/mes durante 20 años seguidos ($96 millones aportados — el doble de esfuerzo de bolsillo). A los 55 años acumula cerca de $208 millones COP. Iniciar 10 años antes produjo más patrimonio aportando la mitad del dinero gracias a la exponencialidad del exponente temporal.",
      ],
    },
    sources: [
      "CFA Institute — Performance Evaluation: Time-Weighted Return, Sharpe Ratio y Maximum Drawdown.",
      "S&P Dow Jones Indices — Informes históricos SPIVA sobre gestión pasiva vs. activa.",
    ],
  },
  "nomina-presupuesto": {
    datePublished: "2026-09-10",
    dateModified: "2026-12-19",
    table: {
      title: "Comparativa de deducciones mensuales: Contrato Laboral Dependiente vs. Prestación de Servicios (PILA IBC 40%)",
      headers: ["Concepto", "Dependiente (Salario $3.500.000)", "Independiente (Honorarios $3.500.000)", "Base Legal"],
      rows: [
        ["Base de cotización (IBC)", "$3.500.000 (100%)", "$1.400.000 (40%, min 1 SMLMV)", "Ley 100 / Ley 1955"],
        ["Aporte Salud", "-$140.000 (4%)", "-$175.000 (12.5% sobre IBC)", "SGSSS Colombia"],
        ["Aporte Pensión", "-$140.000 (4%)", "-$224.000 (16% sobre IBC)", "Sistema General Pensiones"],
        ["ARL (Riesgo I - 0.522%)", "$0 (paga empleador)", "-$7.400 (sobre IBC)", "Decreto 1072"],
        ["Prestaciones sociales adicionales", "Prima + Cesantías + Vacaciones", "No incluidas (debes provisionar ~21%)", "CST Colombia"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: ¿Cuánto debe cobrar un contratista independiente para empatar un salario laboral de $4.000.000?",
      paragraphs: [
        "Un trabajador dependiente con salario de $4.000.000 COP recibe $3.680.000 netos mensuales tras descontar 4% salud y 4% pensión, pero además su empleador le paga prima (1 salario/año), cesantías (1 salario/año), intereses (12%) y 15 días hábiles de vacaciones pagas. Su compensación anualizada real ronda los $52.5 millones COP.",
        "Para igualar esa misma compensación neta anual después de pagar planilla PILA sobre el 40% (~11.6% efectivo en Riesgo I) y aprovisionar sus propias vacaciones y fondo de cesantías, un contratista independiente necesita facturar aproximadamente entre $5.200.000 y $5.500.000 COP mensuales (un factor de 1.30x a 1.38x sobre el salario laboral equivalente).",
      ],
    },
    sources: [
      "Código Sustantivo del Trabajo de Colombia — Salario, prestaciones y deducciones legales.",
      "Ministerio de Salud y UGPP — Normativa de liquidación de planilla PILA para independientes (IBC 40%).",
    ],
  },
  "cuentas-remuneradas-vs-cdt": {
    datePublished: "2026-09-18",
    dateModified: "2026-12-20",
    table: {
      title: "Cajita / Cuenta Remunerada vs. CDT Digital en Colombia: Matriz de decisión",
      headers: ["Criterio", "Cuenta / Cajita Remunerada", "CDT Digital a Plazo Fijo", "Ventaja Práctica"],
      rows: [
        ["Liquidez", "Inmediata 24/7 sin penalización", "Bloqueado hasta vencimiento", "Cuenta remunerada"],
        ["Estabilidad de tasa", "Variable (el banco puede bajarla)", "Fija garantizada todo el plazo", "CDT en ciclos bajistas"],
        ["Capitalización", "Diaria o mensual automática", "Al vencimiento (o cupón periódico)", "Ambas compiten en E.A."],
        ["ReteFuente", "4% sobre intereses (con base diaria)", "4% sobre intereses al pago", "Similar efecto neto"],
        ["Cobertura FOGAFIN", "Hasta $50M por entidad inscrita", "Hasta $50M por entidad inscrita", "Empate en bancos inscritos"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Estrategia híbrida para $20.000.000 COP de ahorro de corto/mediano plazo",
      paragraphs: [
        "En lugar de elegir todo en CDT o todo en cajita remunerada, dividir $20.000.000 COP en $8.000.000 (40%) en cuenta remunerada líquida para imprevistos y oportunidades, y $12.000.000 (60%) en dos CDTs escalonados a 180 y 360 días permite amarrar tasa fija ante eventuales recortes del Banco de la República sin sacrificar liquidez inmediata ni pagar penalizaciones.",
      ],
    },
    sources: [
      "Superintendencia Financiera de Colombia (SFC) — Comparativo de tasas de captación y ahorro.",
      "FOGAFIN — Listado oficial de instituciones financieras inscritas al seguro de depósitos.",
    ],
  },
  "etfs-ucits-irlanda": {
    datePublished: "2026-09-26",
    dateModified: "2026-12-20",
    table: {
      title: "Comparativa fiscal y operativa: ETFs EE.UU. (VOO/QQQ) vs. ETFs UCITS Irlanda (CSPX/VUAA/CNDX)",
      headers: ["Característica", "ETF Domiciliado en EE.UU.", "ETF UCITS Acumulativo (Irlanda)", "Diferencia Clave"],
      rows: [
        ["Retención dividendos EE.UU.", "30% (NRA sin tratado CO–US)", "15% (Tratado Irlanda–EE.UU.)", "Ahorro del 50% en retención"],
        ["Distribución de dividendos", "Reparte efectivo (evento gravable)", "Reinvierte internamente (Acc)", "Mayor diferimiento fiscal"],
        ["Estate Tax EE.UU. (> $60k USD)", "Expuesto hasta 40% sobre exceso", "Exento (activo no situs EE.UU.)", "Protección sucesoral crítica"],
        ["TER promedio S&P 500", "0.03% anual (VOO)", "0.07% anual (CSPX / VUAA)", "Diferencia mínima de 0.04%"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Impacto a 20 años del 15% vs. 30% en retención de dividendos",
      paragraphs: [
        "Con un rendimiento por dividendo del 1.5% anual en el S&P 500, un ETF domiciliado en EE.UU. pierde 0.45% anual por la retención del 30% (más 0.03% de TER = 0.48% de fricción anual). Un ETF acumulativo irlandés como CSPX o VUAA pierde 0.225% por retención del 15% (más 0.07% de TER = 0.295% total).",
        "Ese ahorro neto de ~0.185% anual compuesto durante 20 años sobre un portafolio de $100.000 USD con crecimiento del 8% anual equivale a más de $16.000 USD adicionales sin asumir riesgo extra, además de eliminar la exposición al Estate Tax estadounidense para patrimonios superiores a $60.000 USD.",
      ],
    },
    sources: [
      "IRS Publication 515 — Withholding of Tax on Nonresident Aliens and Foreign Entities (30% default rate).",
      "Tratado Tributario Irlanda–Estados Unidos — Tasa reducida del 15% para fondos UCITS irlandeses.",
    ],
  },
  "gmf-4x1000-colombia": {
    datePublished: "2026-10-04",
    dateModified: "2026-12-20",
    table: {
      title: "Costo real del 4x1000 (GMF) en movimientos frecuentes de capital",
      headers: ["Monto Movido", "Costo 1 Salida (0.4%)", "Ida y Vuelta (0.8%)", "Días de CDT al 10.5% E.A. para recuperarlo"],
      rows: [
        ["$2.000.000 COP", "$8.000", "$16.000", "~29 días de intereses netos"],
        ["$5.000.000 COP", "$20.000", "$40.000", "~29 días de intereses netos"],
        ["$20.000.000 COP", "$80.000", "$160.000", "~29 días de intereses netos"],
        ["$50.000.000 COP", "$200.000", "$400.000", "~29 días de intereses netos"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Cómo ahorrar más de $300.000 COP al año organizando tu cuenta exenta y depósitos de bajo monto",
      paragraphs: [
        "Si recibes $6.000.000 COP mensuales de ingresos y los repartes entre pagos de tarjeta, transferencias a CDT y gastos diarios desde una cuenta NO exenta, pagas $24.000 COP cada mes ($288.000 COP/año) únicamente en GMF. Al marcar tu cuenta principal de flujo diario como exenta (tope mensual de 350 UVT) y canalizar transferencias internas dentro de la misma entidad hacia cajitas o CDTs, reduces esa fuga prácticamente a cero de manera 100% legal.",
      ],
    },
    sources: [
      "Estatuto Tributario de Colombia (Arts. 870–879) — Gravamen a los Movimientos Financieros y exención de 350 UVT.",
      "Ley 2277 de 2022 (Art. 65) — Control unificado del tope mensual exento de GMF entre entidades financieras.",
    ],
  },
  "fondo-emergencia-escalera-cdts": {
    datePublished: "2026-10-12",
    dateModified: "2026-12-20",
    table: {
      title: "Arquitectura de 3 capas para un Fondo de Emergencia de $18.000.000 COP (6 meses de gastos)",
      headers: ["Capa", "Asignación", "Monto", "Vehículo Sugerido", "Disponibilidad"],
      rows: [
        ["Capa 1 · Choque inmediato", "25%", "$4.500.000", "Cuenta remunerada / cajita 24/7", "Inmediata (minutos)"],
        ["Capa 2 · Escalera corta", "40%", "$7.200.000", "3 CDTs a 30, 60 y 90 días", "Liquidez cada 30 días"],
        ["Capa 3 · Reserva blindada", "35%", "$6.300.000", "2 CDTs a 180 y 270 días", "Protección de tasa fija"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Cómo funciona la rotación automática de una escalera de CDTs",
      paragraphs: [
        "Con $12.000.000 COP divididos en 4 tramos de $3.000.000 (90, 180, 270 y 360 días), cada trimestre se libera un título junto con sus intereses netos. Si no ocurre ninguna emergencia, renuevas el título vencido nuevamente a 360 días capturando la tasa larga; si surge un imprevisto, utilizas primero tu Capa 1 líquida y en menos de 90 días recibes el siguiente vencimiento sin pagar penalidades por cancelación anticipada.",
      ],
    },
    sources: [
      "FOGAFIN — Educación financiera y gestión del ahorro de emergencia en Colombia.",
      "Superintendencia Financiera de Colombia — Condiciones de redención y endoso de CDTs.",
    ],
  },
  "tarjetas-credito-usura-colombia": {
    datePublished: "2026-10-20",
    dateModified: "2026-12-21",
    table: {
      title: "Costo total de diferir una compra de $2.000.000 COP al 27.5% E.A. (2.04% M.V.) según el plazo",
      headers: ["Plazo", "Cuota Mensual Aprox.", "Total Pagado", "Intereses Pagados", "Sobrecosto %"],
      rows: [
        ["1 cuota (sin interés)", "$2.000.000", "$2.000.000", "$0", "0.0%"],
        ["6 cuotas", "$357.500", "$2.145.000", "$145.000", "+7.3%"],
        ["12 cuotas", "$189.400", "$2.272.800", "$272.800", "+13.6%"],
        ["24 cuotas", "$106.200", "$2.548.800", "$548.800", "+27.4%"],
        ["36 cuotas", "$79.000", "$2.844.000", "$844.000", "+42.2%"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Método Avalancha vs. Pago Mínimo en dos tarjetas activas",
      paragraphs: [
        "Si tienes Tarjeta A con $3.000.000 al 28% E.A. y Tarjeta B con $1.500.000 al 19% E.A., y dispones de $500.000 COP extra mensuales para acelerar el pago, dirigir todo el excedente a la Tarjeta A (mayor tasa) mientras mantienes el pago mínimo de la Tarjeta B reduce los intereses totales en más de $420.000 COP frente a repartir el excedente por partes iguales. Además, recuerda que el pago mínimo estándar suele diferir el saldo a 36 meses, multiplicando el costo financiero.",
      ],
    },
    sources: [
      "Superintendencia Financiera de Colombia (SFC) — Certificación mensual de Interés Bancario Corriente y Tasa de Usura.",
    ],
  },
  "tributacion-inversiones-uvt-colombia": {
    datePublished: "2026-10-28",
    dateModified: "2026-12-21",
    table: {
      title: "Tratamiento tributario orientativo por tipo de rendimiento financiero en personas naturales (Colombia)",
      headers: ["Tipo de Rendimiento", "Regla Clave en Renta", "Impuesto / Retención de Referencia", "Documentación Necesaria"],
      rows: [
        ["Intereses de CDT / Ahorros", "Aplica componente inflacionario anual", "ReteFuente 4% (descontable en renta)", "Certificado anual de rendimientos"],
        ["Ganancia venta acciones < 2 años", "Renta ordinaria (cédula general)", "Tarifa marginal progresiva Art. 241 ET", "Extracto bróker y costo fiscal"],
        ["Ganancia venta acciones ≥ 2 años", "Ganancia ocasional", "Tarifa fija 15% (Art. 314 ET)", "Comprobantes compra/venta + TRM"],
        ["Dividendos extranjeros", "Renta líquida de dividendos", "Descuento por impuesto pagado en exterior (Art. 254 ET)", "Formulario 1042-S / extracto bróker"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Cómo el componente inflacionario reduce tu base gravable en CDTs",
      paragraphs: [
        "Supón que tus CDTs y cuentas remuneradas generaron $4.000.000 COP de intereses en el año gravable y el decreto anual fija el componente inflacionario en 50%. En tu declaración de renta declaras $4.000.000 en ingresos brutos y restas $2.000.000 como ingreso no constitutivo de renta ni ganancia ocasional; solo los $2.000.000 restantes suman a tu renta líquida, y además acreditas los $160.000 COP que ya te retuvieron (4% de ReteFuente) contra el impuesto a cargo.",
      ],
    },
    sources: [
      "DIAN — Estatuto Tributario de Colombia (Arts. 38, 241, 254, 300, 314 y 592).",
      "Ministerio de Hacienda — Decreto reglamentario anual del componente inflacionario de rendimientos financieros.",
    ],
  },
  "rebalanceo-portafolio-multiactivo": {
    datePublished: "2026-11-05",
    dateModified: "2026-12-21",
    table: {
      title: "Ejemplo de rebalanceo por bandas (±5%) en un portafolio objetivo 60% Renta Variable USD / 40% Renta Fija COP",
      headers: ["Clase de Activo", "Peso Objetivo", "Valor Inicial ($50M)", "Tras Rally Acciones (+25%)", "Peso Actual", "Acción de Rebalanceo"],
      rows: [
        ["Renta Variable (ETFs USD)", "60%", "$30.000.000", "$37.500.000", "64.9% (+4.9%)", "Mantener o frenar aportes"],
        ["Renta Fija (CDTs / Cajitas)", "40%", "$20.000.000", "$20.300.000", "35.1% (-4.9%)", "Dirigir nuevos aportes aquí"],
        ["Total Portafolio", "100%", "$50.000.000", "$57.800.000", "100.0%", "Rebalanceo por flujo (0 impuestos)"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Rebalancear con nuevos aportes en vez de vender",
      paragraphs: [
        "Vender activos ganadores cada mes activa comisiones, diferencial cambiario (spread USD/COP) y posible impuesto sobre ganancias de capital. Cuando tu portafolio está en fase de acumulación, redirigir los aportes mensuales nuevos hacia el activo rezagado (rebalanceo por flujo de caja) devuelve los pesos a su objetivo sin generar eventos tributarios ni costos de transacción innecesarios.",
      ],
    },
    sources: [
      "Vanguard Research — Best Practices for Portfolio Rebalancing (calendario vs. bandas de tolerancia).",
    ],
  },
  "libertad-financiera-regla-4-swr": {
    datePublished: "2026-11-12",
    dateModified: "2026-12-22",
    table: {
      title: "Capital objetivo de retiro según tasa segura (SWR) para un gasto mensual de $4.000.000 COP ($48M/año)",
      headers: ["Tasa de Retiro (SWR)", "Multiplicador del Gasto Anual", "Capital Objetivo (COP)", "Horizonte Típico Recomendado"],
      rows: [
        ["4.0% anual", "25.0× gasto anual", "$1.200.000.000", "Retiro estándar (30 años)"],
        ["3.5% anual", "28.6× gasto anual", "$1.371.400.000", "Retiro temprano (40+ años)"],
        ["3.0% anual", "33.3× gasto anual", "$1.600.000.000", "Alta seguridad / baja volatilidad"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Cómo mitigar el riesgo de secuencia de retornos en los primeros 5 años de retiro",
      paragraphs: [
        "El mayor enemigo de un portafolio de retiro no es el promedio de 30 años, sino una caída bursátil del -30% justo en el año 1 o 2 de jubilación mientras retiras efectivo. Mantener una reserva de 2 a 3 años de gastos básicos en renta fija escalonada (CDTs indexados / cuentas remuneradas) permite cubrir tus gastos sin malvender acciones en el fondo del ciclo bajista.",
      ],
    },
    sources: [
      "William Bengen (1994) y Trinity Study — Investigación empírica sobre tasas de retiro sostenibles (SWR).",
    ],
  },
};

export const EXTRA_PUBLIC_GUIDES = [
  {
    slug: "guia-cesantias-intereses-liquidacion-colombia.html",
    id: "cesantias-intereses-colombia",
    category: "Prestaciones & Laboral",
    readTime: "8 min de lectura",
    datePublished: "2026-11-24",
    dateModified: "2026-12-22",
    title: "Cesantías e Intereses sobre Cesantías (12%) en Colombia: Fórmula Exacta, Fechas Límite y Portafolios",
    summary:
      "Guía matemática completa para liquidar tus cesantías e intereses del 12% anual por días laborados, verificar las fechas límite legales (31 de enero y 14 de febrero) y elegir entre portafolio de corto o largo plazo.",
    keywords:
      "cesantias colombia calculo, intereses sobre cesantias 12%, fecha limite cesantias 14 febrero, portafolio largo vs corto plazo cesantias",
    highlights: [
      "Fórmulas legales exactas de cesantías e intereses sobre cesantías proporcionales por días.",
      "Calendario obligatorio: pago directo de intereses (31 de enero) y consignación al fondo (14 de febrero).",
      "Diferencia entre portafolio de Corto Plazo y Largo Plazo según tu horizonte de retiro.",
    ],
    table: {
      title: "Ejemplos de liquidación de Cesantías e Intereses (12%) según salario y días laborados",
      headers: ["Salario Base + Aux. Transp.", "Días Trabajados", "Cesantías Consignadas", "Intereses (12% prop.)", "Total Prestación"],
      rows: [
        ["$2.000.000 COP", "360 días (año completo)", "$2.000.000", "$240.000", "$2.240.000"],
        ["$3.500.000 COP", "360 días (año completo)", "$3.500.000", "$420.000", "$3.920.000"],
        ["$3.500.000 COP", "180 días (6 meses)", "$1.750.000", "$105.000", "$1.855.000"],
        ["$5.000.000 COP", "240 días (8 meses)", "$3.333.333", "$266.667", "$3.600.000"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Verificación paso a paso con 210 días laborados y salario de $3.200.000",
      paragraphs: [
        "Si ingresaste a trabajar el 1 de junio y cerraste el año con 210 días laborados bajo un salario mensual fijo de $3.200.000 COP (sin auxilio de transporte por superar 2 SMLMV), tus cesantías se liquidan así: ($3.200.000 × 210) / 360 = $1.866.667 COP.",
        "Los intereses sobre cesantías NO son el 12% plano sobre $1.866.667, sino proporcionales al tiempo trabajado: ($1.866.667 × 210 × 0.12) / 360 = $130.667 COP. Este dinero debe llegar directamente a tu cuenta de nómina a más tardar el 31 de enero, mientras los $1.866.667 se consignan a tu fondo (Porvenir, Protección, Colfondos, Skandia o FNA) antes del 14 de febrero.",
      ],
    },
    sections: [
      {
        heading: "¿Qué son las cesantías y qué elementos del salario las integran?",
        paragraphs: [
          "El auxilio de cesantías es una prestación social obligatoria en Colombia contemplada en el Código Sustantivo del Trabajo (Arts. 249–254) y regulada bajo el régimen de liquidación anual de la Ley 50 de 1990. Equivale a un mes de salario por cada año de servicios prestados o proporcional por fracción de año, y su propósito original es actuar como respaldo económico ante terminación laboral, financiación de vivienda o educación superior.",
          "Para calcular la base salarial se toma el último salario mensual devengado si no ha tenido variaciones en los últimos 3 meses. Si el salario es variable (por comisiones, horas extras o recargos nocturnos/dominicales) o cambió durante el último trimestre, se calcula el promedio devengado durante todo el año o el tiempo laborado. Adicionalmente, si el trabajador devenga hasta 2 SMLMV y recibe Auxilio de Transporte, dicho auxilio SÍ se suma a la base para liquidar cesantías.",
        ],
      },
      {
        heading: "Fórmulas matemáticas exactas (base comercial de 360 días)",
        paragraphs: [
          "En derecho laboral colombiano los meses se computan comercialmente de 30 días (año de 360 días). La fórmula para las cesantías causadas al 31 de diciembre es directa:",
          "Cesantías = (Salario Base Mensual × Días Trabajados) / 360",
          "Sobre el saldo de cesantías causadas, el empleador debe reconocer adicionalmente un interés legal del 12% anual proporcional al tiempo laborado:",
          "Intereses de Cesantías = (Cesantías × Días Trabajados × 0.12) / 360",
          "Nota importante: cuando trabajas menos de un año, la proporción entra dos veces (una en las cesantías y otra en los intereses), por lo que en 180 días los intereses equivalen al 6% de las cesantías liquidadas, no al 12%.",
        ],
        formula: "Cesantías = (Salario × Días) / 360  |  Intereses = (Cesantías × Días × 0.12) / 360",
      },
      {
        heading: "Fechas límite obligatorias y sanciones por mora del empleador",
        paragraphs: [
          "El calendario legal contempla dos hitos distintos que conviene auditar cada comienzo de año:",
          "1. Hasta el 31 de enero: el empleador debe pagar los intereses sobre cesantías directamente al trabajador (en nómina o transferencia bancaria). Si no los paga a tiempo, la Ley 52 de 1975 contempla una indemnización equivalente a otro tanto del valor de los intereses.",
          "2. Hasta el 14 de febrero: el empleador debe consignar el capital de las cesantías en el fondo elegido por el trabajador. Por cada día de retraso después del 14 de febrero, el artículo 99 de la Ley 50 de 1990 establece una sanción moratoria de un día de salario a favor del trabajador (salvo terminación previa del contrato, donde se pagan directamente en la liquidación final).",
        ],
      },
      {
        heading: "Portafolio de Corto Plazo vs. Largo Plazo en tu fondo de cesantías",
        paragraphs: [
          "Cuando tus cesantías llegan al fondo privado, se ubican inicialmente en el Portafolio de Corto Plazo (más conservador, orientado a liquidez y baja volatilidad) y hacia agosto pasan al Portafolio de Largo Plazo salvo instrucción diferente del afiliado.",
          "Si planeas retirar las cesantías en los próximos 6 a 12 meses (por ejemplo, para cuota inicial de vivienda, remodelación o matrícula universitaria), permanecer en Corto Plazo protege tu capital frente a caídas temporales de bonos o acciones. Si las vas a mantener como reserva patrimonial por varios años, el Portafolio de Largo Plazo tiene mayor exposición a activos de crecimiento y suele ofrecer mejores rendimientos reales en horizontes de 3+ años.",
        ],
      },
      {
        heading: "Casos legales autorizados para retiro parcial o total",
        paragraphs: [
          "En Colombia las cesantías no son de libre disponibilidad mientras el contrato esté vigente. Solo pueden retirarse parcialmente con autorización del empleador (o directamente ante el fondo en casos habilitados) para: compra, construcción o mejora de vivienda, liberación de gravamen hipotecario, pago de impuesto predial/valorización de vivienda propia, y pago de educación superior del trabajador, cónyuge o hijos (incluido ahorro programado educativo). Ante terminación del contrato laboral o disminución demostrada de ingresos prevista en ley, procede el retiro por desempleo.",
        ],
      },
    ],
    faq: [
      {
        q: "¿Los trabajadores con salario integral reciben cesantías aparte?",
        a: "No. El salario integral (a partir de 13 SMLMV) incluye un factor prestacional mínimo del 30% que ya cubre cesantías, intereses sobre cesantías y prima de servicios; solo las vacaciones se causan aparte.",
      },
      {
        q: "¿Las cesantías y sus intereses pagan Retención en la Fuente?",
        a: "Están exentas del impuesto sobre la renta para trabajadores cuyo ingreso mensual promedio en los últimos 6 meses no exceda 350 UVT; por encima de ese umbral aplica exención parcial escalonada según el artículo 206 del Estatuto Tributario.",
      },
      {
        q: "¿Puedo cambiarme de fondo de cesantías sin perder rendimientos?",
        a: "Sí. El traslado entre fondos administrados es gratuito y transfiere el saldo total con sus rendimientos acumulados; únicamente verifica los tiempos operativos antes de programar un retiro de vivienda o educación.",
      },
    ],
    sources: [
      "Código Sustantivo del Trabajo de Colombia (Arts. 249–256) y Ley 50 de 1990 (Art. 99).",
      "Superintendencia Financiera de Colombia — Régimen de multifondos de cesantías (Corto y Largo Plazo).",
      "Estatuto Tributario (Art. 206, numeral 4) — Exención tributaria de auxilio de cesantías e intereses.",
    ],
  },
  {
    slug: "guia-prima-servicios-liquidacion-colombia.html",
    id: "prima-servicios-colombia",
    category: "Prestaciones & Laboral",
    readTime: "7 min de lectura",
    datePublished: "2026-12-02",
    dateModified: "2026-12-22",
    title: "Prima de Servicios en Colombia: Cálculo Exacto por Días Trabajados, Salario Variable y Estrategia",
    summary:
      "Aprende a calcular exactamente cuánto te corresponde de prima legal en junio y diciembre (incluyendo auxilio de transporte y comisiones) y cómo asignarla inteligentemente entre deudas, reserva e inversión.",
    keywords:
      "prima de servicios colombia calculo, formula prima junio diciembre, prima auxilio transporte, como invertir la prima colombia",
    highlights: [
      "Fórmula semestral exacta en base 360 días (15 días por semestre trabajado).",
      "Reglas claras para salario variable, incapacidades, licencias y auxilio de transporte.",
      "Marco práctico 40/40/20 para convertir tu prima en patrimonio real en vez de gasto impulsivo.",
    ],
    table: {
      title: "Cálculo orientativo de Prima Semestral (180 días completos vs. 90 días proporcionales)",
      headers: ["Salario Mensual Base", "Auxilio Transporte*", "Prima Semestre Completo (180 d)", "Prima Proporcional (90 d)"],
      rows: [
        ["$1.500.000 COP", "Sí incluye auxilio", "≈ $850.000+", "≈ $425.000+"],
        ["$2.800.000 COP", "Sí (si ≤ 2 SMLMV)", "≈ $1.500.000+", "≈ $750.000+"],
        ["$4.000.000 COP", "No aplica (> 2 SMLMV)", "$2.000.000", "$1.000.000"],
        ["$6.500.000 COP", "No aplica (> 2 SMLMV)", "$3.250.000", "$1.625.000"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Uso inteligente de una prima de $2.500.000 COP frente a deuda de tarjeta al 27% E.A.",
      paragraphs: [
        "Si recibes $2.500.000 COP de prima en diciembre y tienes un saldo diferido en tarjeta de crédito de $1.500.000 al 27% E.A., destinar $1.500.000 a cancelar esa tarjeta equivale a obtener una rentabilidad garantizada y libre de impuestos del 27% E.A. (imposible de igualar con un CDT del 10.5%).",
        "Con el $1.000.000 COP restante, asignar $600.000 a tu fondo de emergencia o aporte DCA en ETFs y $400.000 a disfrute navideño programado te permite celebrar sin endeudarte en enero y acelerar tu patrimonio neto en un solo movimiento.",
      ],
    },
    sections: [
      {
        heading: "¿Quiénes tienen derecho a la prima de servicios y cuándo se paga?",
        paragraphs: [
          "Según el artículo 306 del Código Sustantivo del Trabajo (modificado por la Ley 1788 de 2016), todo trabajador dependiente —incluidos empleados de tiempo parcial y trabajadores del servicio doméstico— tiene derecho a recibir 30 días de salario por cada año de servicio, pagados en dos cuotas semestrales de 15 días:",
          "• Primer semestre (1 de enero al 30 de junio): plazo legal máximo de pago el 30 de junio.",
          "• Segundo semestre (1 de julio al 31 de diciembre): plazo legal máximo de pago el 20 de diciembre.",
          "No tienen derecho a prima legal los contratistas por prestación de servicios ni quienes perciben salario integral (ya incorporado en el factor prestacional del 30%).",
        ],
      },
      {
        heading: "Fórmula matemática exacta y manejo de salario variable",
        paragraphs: [
          "La prima se liquida por cada semestre calendario de manera independiente tomando el salario base del semestre más el auxilio de transporte (cuando el trabajador tenga derecho a él por devengar hasta 2 SMLMV):",
          "Prima Semestral = (Salario Base Mensual × Días Trabajados en el Semestre) / 360",
          "Cuando trabajas el semestre completo (180 días), la fracción 180 / 360 equivale exactamente a 0.5 (medio salario). Si tuviste ingresos salariales variables (comisiones, horas extras, recargos dominicales o festivos), se promedia el salario total devengado durante los meses trabajados del semestre respectivo.",
        ],
        formula: "Prima Semestral = (Salario Base + Aux. Transporte) × Días_Semestre / 360",
      },
      {
        heading: "¿Qué descuentos aplican y cómo afecta la Retención en la Fuente?",
        paragraphs: [
          "Sobre la prima de servicios NO se descuentan aportes obligatorios de Salud (4%) ni Pensión (4%), porque las prestaciones sociales no forman parte del Ingreso Base de Cotización (IBC). Sin embargo, en salarios altos sujetos a Retención en la Fuente por ingresos laborales (Procedimiento 1 o 2), la prima puede estar sometida a retención según el artículo 385 del Estatuto Tributario.",
          "Además, las incapacidades médicas de origen común o laboral y las licencias de maternidad/paternidad NO suspenden el contrato de trabajo, por lo que esos días SÍ cuentan como tiempo trabajado para liquidar la prima completa; únicamente las licencias no remuneradas o suspensiones disciplinarias se descuentan de los días del semestre.",
        ],
      },
      {
        heading: "Estrategia patrimonial 40/40/20 para no diluir tu prima",
        paragraphs: [
          "El error más frecuente con la prima de junio y diciembre es absorberla por completo en consumo de temporada sin mejorar el balance personal. Una regla disciplinada y realista consiste en definir antes de recibirla una distribución explícita:",
          "• 40% para eliminar deuda cara (tarjetas de crédito o créditos de consumo > 18% E.A.) o fortalecer tu fondo de emergencia si aún no cubre 4 a 6 meses de gastos fijos.",
          "• 40% para inversión productiva de mediano/largo plazo (escalera de CDTs o aportes extraordinarios a portafolio diversificado de ETFs).",
          "• 20% para disfrute consciente (viajes, regalos o compras planeadas sin recurrir a cuotas con interés).",
        ],
      },
    ],
    faq: [
      {
        q: "¿Si renuncio antes de junio o diciembre pierdo la prima?",
        a: "No. Al terminar el contrato laboral por cualquier causa, el empleador debe pagarte la prima proporcional a los días trabajados en el semestre en curso dentro de tu liquidación final.",
      },
      {
        q: "¿Las bonificaciones no salariales suman para calcular la prima?",
        a: "No, siempre que el pacto de desalarización cumpla la ley y no exceda los límites del artículo 128 del CST y la Ley 1393 de 2010. Todo pago que remunere directamente el servicio (comisiones, horas extras) sí constituye salario y suma a la base.",
      },
      {
        q: "¿Qué pasa si la empresa paga la prima después del 20 de diciembre?",
        a: "El incumplimiento del plazo legal faculta al trabajador a presentar reclamo ante el empleador o acudir al Ministerio del Trabajo; si ocurre al finalizar el contrato, puede dar lugar a indemnización moratoria del artículo 65 del CST.",
      },
    ],
    sources: [
      "Código Sustantivo del Trabajo de Colombia (Art. 306) y Ley 1788 de 2016.",
      "Ministerio del Trabajo de Colombia — Cartilla laboral sobre liquidación de prestaciones sociales.",
    ],
  },
  {
    slug: "guia-credito-hipotecario-uvr-vs-pesos-colombia.html",
    id: "credito-hipotecario-uvr-pesos",
    category: "Crédito & Vivienda",
    readTime: "9 min de lectura",
    datePublished: "2026-12-10",
    dateModified: "2026-12-22",
    title: "Crédito Hipotecario en Colombia: UVR vs. Tasa Fija en Pesos y Matemática de Abonos a Capital",
    summary:
      "Comparativa matemática rigurosa entre hipoteca en Pesos (tasa fija) y UVR (indexada al IPC), cómo funciona la amortización francesa y cuánto ahorras realmente al abonar a capital reduciendo plazo vs. cuota.",
    keywords:
      "credito hipotecario colombia uvr vs pesos, abono a capital reducir plazo o cuota, formula amortizacion francesa, tasa fija vivienda colombia",
    highlights: [
      "Diferencia real entre cuota constante en pesos y saldo indexado diariamente a la inflación (UVR).",
      "Fórmula de anualidad francesa y por qué los primeros años pagas mayoritariamente intereses.",
      "Simulación comparativa de abonos extraordinarios: reducción de plazo vs. reducción de cuota.",
    ],
    table: {
      title: "Crédito de $150.000.000 COP a 15 años (180 meses): Tasa Fija Pesos vs. UVR con IPC 5.5%",
      headers: ["Modalidad", "Tasa Referencia", "Cuota Inicial (sin seguros)", "Evolución del Saldo", "Riesgo Principal"],
      rows: [
        ["Pesos Tasa Fija (Cuota Fija)", "12.0% E.A. (0.949% M.V.)", "$1.741.800 COP fija", "Baja desde la cuota 1", "Tasa inicial más alta si baja la inflación"],
        ["UVR Cuota Constante en UVR", "UVR + 7.0% E.A.", "≈ $1.318.000 COP (crece con IPC)", "Puede subir en pesos los primeros años", "Choques de inflación disparan cuota y saldo"],
        ["UVR Abono Constante a Capital", "UVR + 7.0% E.A.", "≈ $1.680.000 COP (arranca más alta)", "Baja en UVR más rápido", "Menor riesgo de capitalización, mayor esfuerzo inicial"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Efecto de abonar $15.000.000 COP extra en el mes 24 de una hipoteca de $150M a 15 años (12% E.A.)",
      paragraphs: [
        "Al llegar al mes 24 de un crédito fijo de $150.000.000 al 12% E.A., aún debes aproximadamente $141.1 millones y te faltan 156 cuotas de $1.741.800. Si realizas un abono extraordinario de $15.000.000 COP pidiendo REDUCCIÓN DE PLAZO (manteniendo la cuota de $1.741.800), eliminas cerca de 32 cuotas completas (2 años y 8 meses) y te ahorras más de $40.700.000 COP en intereses futuros.",
        "Si eliges el mismo abono de $15.000.000 pidiendo REDUCCIÓN DE CUOTA (manteniendo los 13 años restantes), tu cuota baja unos $185.000 COP/mes, pero el ahorro total en intereses es de apenas ~$13.900.000 COP — casi un tercio de lo que ahorras reduciendo plazo.",
      ],
    },
    sections: [
      {
        heading: "Tasa Fija en Pesos vs. UVR: la diferencia estructural que debes entender",
        paragraphs: [
          "En Colombia los créditos de vivienda y leasing habitacional se pactan en dos sistemas principales: Pesos (tasa fija en E.A. durante toda la vida del crédito) o UVR (Unidad de Valor Real, certificada diariamente por el Banco de la República con base en el IPC del mes anterior, más un margen fijo llamado spread).",
          "En Pesos a tasa fija conoces exactamente el valor de tu cuota de capital e intereses desde el mes 1 hasta el último mes; con el paso de los años, la inflación juega a tu favor porque tus ingresos tienden a subir mientras la cuota permanece igual. En UVR la cuota inicial suele ser entre 18% y 25% más baja —lo que facilita aprobar el crédito—, pero tanto la cuota como el saldo en pesos se reajustan cada mes con la inflación.",
        ],
      },
      {
        heading: "Fórmula de amortización francesa y el costo real de los primeros años",
        paragraphs: [
          "Los bancos calculan la cuota fija de capital e intereses mediante la fórmula de anualidad vencida (sistema francés), convirtiendo primero la tasa Efectiva Anual (E.A.) a Tasa Mensual Vencida i = (1 + E.A.)^(1/12) − 1:",
          "Cuota = Capital × [ i × (1 + i)^n ] / [ (1 + i)^n − 1 ]",
          "En un crédito a 15 o 20 años al 12% E.A., durante los primeros 4 años entre el 75% y el 85% de cada cuota se va únicamente a intereses (sin incluir seguros de vida deudores e incendio/terremoto). Por eso los abonos extraordinarios a capital tienen su mayor poder multiplicador durante los primeros 5 años del crédito.",
        ],
        formula: "Cuota = P × [ i(1+i)^n ] / [ (1+i)^n − 1 ]  donde  i = (1 + r_EA)^(1/12) − 1",
      },
      {
        heading: "Abonos extraordinarios a capital: Reducción de Plazo vs. Reducción de Cuota",
        paragraphs: [
          "La Ley 546 de 1999 (Ley de Vivienda en Colombia) garantiza el derecho a realizar prepagos totales o abonos parciales a capital en cualquier momento sin penalizaciones ni sanciones. Al hacer un abono debes instruir expresamente al banco qué opción deseas:",
          "• Reducción de plazo (mantener cuota): maximiza el ahorro total en intereses y recorta años de deuda y seguros mensuales. Es la opción matemáticamente superior si tu flujo de caja soporta cómodamente la cuota actual.",
          "• Reducción de cuota (mantener plazo): reduce el compromiso mensual obligatorio, útil si buscas mejorar tu liquidez mes a mes o reducir tu nivel de endeudamiento para otro proyecto.",
        ],
      },
      {
        heading: "Costos ocultos que nunca debes dejar fuera del cálculo",
        paragraphs: [
          "Al comparar ofertas entre bancos o decidir entre comprar vivienda y arrendar, suma siempre tres componentes adicionales a la cuota base: 1) Seguros obligatorios (vida deudor e incendio/terremoto, que puedes endosar con una aseguradora externa más económica si cumple la cobertura exigida), 2) Gastos de escrituración, beneficencia y registro (~2.5% a 3.5% del valor del inmueble), y 3) Costos recurrentes de propiedad (administración, impuesto predial anual y mantenimiento).",
        ],
      },
    ],
    faq: [
      {
        q: "¿Puedo pasar mi crédito hipotecario de UVR a Pesos (compra de cartera)?",
        a: "Sí. Puedes solicitar cambio de modalidad en tu mismo banco o realizar una compra de cartera con otra entidad a tasa fija en pesos cuando las tasas del mercado bajen, comparando el ahorro en intereses frente a los gastos de estudio o avalúo.",
      },
      {
        q: "¿El banco puede cobrarme multa por hacer abonos a capital en mi crédito de vivienda?",
        a: "No. En Colombia está legalmente prohibido cobrar penalizaciones por prepago total o parcial en créditos de vivienda (Ley 546 de 1999 y Ley 1555 de 2012).",
      },
      {
        q: "¿Conviene más abonar a la hipoteca o invertir en un CDT?",
        a: "Compara tasas netas: si tu hipoteca cuesta 12% E.A. y un CDT te deja 10.5% E.A. neto después de ReteFuente, abonar a la hipoteca te da un retorno cierto y libre de impuestos del 12% E.A., superando al CDT sin riesgo de mercado.",
      },
    ],
    sources: [
      "Ley 546 de 1999 (Ley de Vivienda en Colombia) — Reglas de créditos UVR, pesos y derecho al prepago sin sanción.",
      "Banco de la República — Metodología y valor diario oficial de la Unidad de Valor Real (UVR).",
      "Superintendencia Financiera de Colombia — Tasas promedio de créditos de vivienda VIS y No VIS.",
    ],
  },
  {
    slug: "guia-pension-colombia-colpensiones-fondos-privados.html",
    id: "sistema-pensional-colombia",
    category: "Retiro & Pensión",
    readTime: "8 min de lectura",
    datePublished: "2026-12-16",
    dateModified: "2026-12-22",
    title: "Sistema Pensional en Colombia: Pilares, Cotización hasta 2.3 SMLMV, Semanas y Cálculo de Mesada",
    summary:
      "Explicación clara y estructurada del esquema de pilares pensionales en Colombia (Ley 2381), cómo se distribuye tu cotización del 16%, el papel de Colpensiones y las ACCAI, y por qué el ahorro propio sigue siendo indispensable.",
    keywords:
      "pension colombia pilares ley 2381, 2.3 smlmv colpensiones accai, calculo mesada pensional colombia, semanas cotizadas pension",
    highlights: [
      "Cómo funciona el sistema de pilares (Solidario, Semicontributivo, Contributivo y Ahorro Voluntario).",
      "Distribución de aportes obligatorios hasta 2.3 SMLMV en Colpensiones y excedente en ACCAI.",
      "Fórmula de tasa de reemplazo (r = 65.5 − 0.5 × s) y cálculo de la brecha pensional.",
    ],
    table: {
      title: "Estructura del Pilar Contributivo en Colombia según nivel de ingreso mensual (IBC)",
      headers: ["Nivel de Ingreso (IBC)", "Componente Prima Media (Colpensiones)", "Componente Ahorro Individual (ACCAI)", "Impacto Práctico"],
      rows: [
        ["1.0 a 2.3 SMLMV", "100% del IBC cotiza aquí", "$0 (no hay excedente)", "Mesada ligada a semanas y fórmula legal"],
        ["4.0 SMLMV", "Primeros 2.3 SMLMV", "Excedente de 1.7 SMLMV + FSP", "Pensión única combinada de ambos componentes"],
        ["8.0 SMLMV", "Primeros 2.3 SMLMV", "Excedente de 5.7 SMLMV + FSP", "Mayor peso del rendimiento del ahorro individual"],
      ],
    },
    caseStudy: {
      title: "Caso práctico: Cómo estimar la brecha pensional y cerrarla con ahorro paralelo",
      paragraphs: [
        "Supón que ganas $6.000.000 COP mensuales hoy y deseas mantener al menos el 75% de tu nivel de vida ($4.500.000 reales de hoy) al retirarte. Si tu pensión proyectada del sistema obligatorio cubre aproximadamente $3.000.000 reales (50% de tasa de reemplazo efectiva), enfrentas una brecha pensional de $1.500.000 COP mensuales ($18.000.000 reales al año).",
        "Aplicando una tasa de retiro segura del 4% (25× gasto anual), cerrar esa brecha requiere construir un portafolio propio de $450.000.000 COP en pesos reales de hoy. Con 20 años de horizonte al 7% real anual, ese objetivo equivale a invertir cerca de $865.000 COP/mes constantes — una meta alcanzable si se inicia con disciplina décadas antes de la edad de retiro.",
      ],
    },
    sections: [
      {
        heading: "Del esquema dual al sistema de pilares en Colombia",
        paragraphs: [
          "Históricamente el sistema pensional colombiano operó bajo dos regímenes excluyentes y competidores: el Régimen de Prima Media (RPM administrado por Colpensiones) y el Régimen de Ahorro Individual con Solidaridad (RAIS administrado por fondos privados como Porvenir, Protección, Colfondos y Skandia). La Ley 2381 de 2024 reordenó este diseño en un esquema unificado de cuatro pilares complementarios (sujeto a los regímenes de transición y controles constitucionales vigentes).",
          "Los cuatro pilares son: 1) Pilar Solidario (renta básica para adultos mayores en vulnerabilidad), 2) Pilar Semicontributivo (renta vitalicia para quienes cotizaron entre 300 y menos de las semanas requeridas), 3) Pilar Contributivo (obligatorio para todos los trabajadores activos), y 4) Pilar de Ahorro Voluntario (fondos voluntarios de pensión e inversión patrimonial privada).",
        ],
      },
      {
        heading: "Cómo se divide tu cotización del 16% en el Pilar Contributivo",
        paragraphs: [
          "En Colombia la cotización obligatoria general a pensión equivale al 16% del Ingreso Base de Cotización (en empleados dependientes, 12% lo aporta el empleador y 4% el trabajador; en independientes, el 16% se liquida sobre el 40% de los honorarios brutos). Quienes ganan desde 4 SMLMV aportan adicionalmente entre 1% y 2% al Fondo de Solidaridad Pensional.",
          "Bajo el esquema de pilares, la porción del ingreso hasta 2.3 SMLMV se aporta al Componente de Prima Media (Colpensiones) y el excedente por encima de 2.3 SMLMV se destina a una Administradora del Componente Complementario de Ahorro Individual (ACCAI) elegida por el trabajador. Al cumplir la edad (62 años hombres, 57 años mujeres) y semanas requeridas, ambos componentes se integran en una única mesada pensional.",
        ],
      },
      {
        heading: "Fórmula de tasa de reemplazo y semanas adicionales",
        paragraphs: [
          "En el componente de prima media, el porcentaje del Ingreso Base de Liquidación (IBL, promedio indexado de los últimos 10 años o de toda la vida laboral si es más favorable) que recibes como mesada se calcula mediante la fórmula de la Ley 797 de 2003:",
          "r = 65.50 − (0.50 × s)",
          "Donde s es el número de salarios mínimos equivalentes al IBL. Por cada 50 semanas adicionales a las 1.300 base (con la reducción progresiva de semanas para mujeres prevista por la Corte Constitucional y la ley), la tasa de reemplazo aumenta 1.5% hasta un tope máximo del 80%.",
        ],
        formula: "Tasa de Reemplazo Base = 65.50% − (0.50 × IBL_en_SMLMV)  [máx. 80%]",
      },
      {
        heading: "Por qué el cuarto pilar (ahorro voluntario e inversión propia) decide tu tranquilidad",
        paragraphs: [
          "Incluso cumpliendo todas las semanas obligatorias, la mesada pensional legal rara vez reemplaza el 100% de tu ingreso laboral activo —especialmente si superas 3 SMLMV o trabajas periodos como independiente cotizando sobre el 40%—. Además, los cambios demográficos (menor proporción de jóvenes cotizantes por cada pensionado) hacen prudente no depender exclusivamente del sistema estatal.",
          "Construir desde temprano tu cuarto pilar combinando renta fija local y activos globales diversificados (ETFs de bajo costo) te otorga liquidez, heredabilidad y control total sobre tu fecha real de retiro.",
        ],
      },
    ],
    faq: [
      {
        q: "¿Cuántas semanas necesito para acceder al régimen de transición?",
        a: "La Ley 2381 fijó un umbral de transición de 750 semanas cotizadas para mujeres y 900 semanas para hombres antes de su entrada en vigencia; verifica siempre tu historia laboral oficial actualizada en Colpensiones y tu AFP.",
      },
      {
        q: "¿Cómo puedo revisar cuántas semanas llevo cotizadas en Colombia?",
        a: "Puedes descargar tu historia laboral oficial directamente desde el portal de Colpensiones o tu AFP privada y auditar cada año que no existan periodos en mora o inconsistencias de tu empleador.",
      },
      {
        q: "¿Cotizar sobre el mínimo como independiente afecta mi pensión futura?",
        a: "Sí. Aunque cotizar sobre el 40% de los honorarios (mínimo 1 SMLMV) es legal para independientes, reduce directamente tu IBL futuro; por eso conviene destinar parte del flujo ahorrado a un portafolio de retiro propio.",
      },
    ],
    sources: [
      "Ley 100 de 1993, Ley 797 de 2003 y Ley 2381 de 2024 — Sistema General de Pensiones en Colombia.",
      "Corte Constitucional de Colombia (Sentencia C-197 de 2023) — Reducción progresiva de semanas de cotización para mujeres.",
    ],
  },
];
