/**
 * Deterministic, Light & Dark theme-aware color palette for rebalance periods.
 * Keeps period colors 100% synchronized across RebalanceManager, DynamicStrategyView,
 * Open Holdings, and Closed Positions.
 */

const MONTH_ABBR_ES = [
  "Ene",
  "Feb",
  "Mar",
  "Abr",
  "May",
  "Jun",
  "Jul",
  "Ago",
  "Sep",
  "Oct",
  "Nov",
  "Dic",
];

// High-contrast, distinct palette for Light & Dark modes
const PERIOD_PALETTE = [
  {
    name: "indigo",
    light: { accent: "#4f46e5", text: "#3730a3", bg: "rgba(79, 70, 229, 0.10)", border: "rgba(79, 70, 229, 0.32)", rowTint: "rgba(79, 70, 229, 0.035)" },
    dark: { accent: "#818cf8", text: "#c7d2fe", bg: "rgba(129, 140, 248, 0.16)", border: "rgba(129, 140, 248, 0.38)", rowTint: "rgba(129, 140, 248, 0.045)" },
  },
  {
    name: "teal",
    light: { accent: "#0d9488", text: "#115e59", bg: "rgba(13, 148, 136, 0.10)", border: "rgba(13, 148, 136, 0.34)", rowTint: "rgba(13, 148, 136, 0.035)" },
    dark: { accent: "#2dd4bf", text: "#99f6e4", bg: "rgba(45, 212, 191, 0.15)", border: "rgba(45, 212, 191, 0.38)", rowTint: "rgba(45, 212, 191, 0.045)" },
  },
  {
    name: "amber",
    light: { accent: "#d97706", text: "#92400e", bg: "rgba(217, 119, 6, 0.11)", border: "rgba(217, 119, 6, 0.36)", rowTint: "rgba(217, 119, 6, 0.035)" },
    dark: { accent: "#fbbf24", text: "#fde68a", bg: "rgba(251, 191, 36, 0.16)", border: "rgba(251, 191, 36, 0.40)", rowTint: "rgba(251, 191, 36, 0.045)" },
  },
  {
    name: "violet",
    light: { accent: "#7c3aed", text: "#5b21b6", bg: "rgba(124, 58, 237, 0.10)", border: "rgba(124, 58, 237, 0.34)", rowTint: "rgba(124, 58, 237, 0.035)" },
    dark: { accent: "#c084fc", text: "#e9d5ff", bg: "rgba(192, 132, 252, 0.16)", border: "rgba(192, 132, 252, 0.40)", rowTint: "rgba(192, 132, 252, 0.045)" },
  },
  {
    name: "cyan",
    light: { accent: "#0284c7", text: "#075985", bg: "rgba(2, 132, 199, 0.11)", border: "rgba(2, 132, 199, 0.36)", rowTint: "rgba(2, 132, 199, 0.04)" },
    dark: { accent: "#38bdf8", text: "#bae6fd", bg: "rgba(56, 189, 248, 0.16)", border: "rgba(56, 189, 248, 0.42)", rowTint: "rgba(56, 189, 248, 0.05)" },
  },
  {
    name: "rose",
    light: { accent: "#e11d48", text: "#9f1239", bg: "rgba(225, 29, 72, 0.10)", border: "rgba(225, 29, 72, 0.34)", rowTint: "rgba(225, 29, 72, 0.035)" },
    dark: { accent: "#fb7185", text: "#fecdd3", bg: "rgba(251, 113, 133, 0.16)", border: "rgba(251, 113, 133, 0.40)", rowTint: "rgba(251, 113, 133, 0.045)" },
  },
  {
    name: "emerald",
    light: { accent: "#059669", text: "#065f46", bg: "rgba(5, 150, 105, 0.10)", border: "rgba(5, 150, 105, 0.34)", rowTint: "rgba(5, 150, 105, 0.035)" },
    dark: { accent: "#34d399", text: "#a7f3d0", bg: "rgba(52, 211, 153, 0.15)", border: "rgba(52, 211, 153, 0.38)", rowTint: "rgba(52, 211, 153, 0.045)" },
  },
  {
    name: "orange",
    light: { accent: "#ea580c", text: "#9a3412", bg: "rgba(234, 88, 12, 0.10)", border: "rgba(234, 88, 12, 0.34)", rowTint: "rgba(234, 88, 12, 0.035)" },
    dark: { accent: "#fb923c", text: "#fed7aa", bg: "rgba(251, 146, 60, 0.16)", border: "rgba(251, 146, 60, 0.40)", rowTint: "rgba(251, 146, 60, 0.045)" },
  },
];

export function normalizePeriodDate(rawDate) {
  if (!rawDate) return "";
  return String(rawDate).trim().slice(0, 10);
}

export function getPeriodMonthKey(rawDate) {
  const norm = normalizePeriodDate(rawDate);
  return norm.length >= 7 ? norm.slice(0, 7) : norm;
}

export function formatPeriodShortLabel(rawDate) {
  const norm = normalizePeriodDate(rawDate);
  if (!norm || norm.length < 7) return norm || "—";
  const year = norm.slice(2, 4);
  const monthIdx = parseInt(norm.slice(5, 7), 10) - 1;
  const monthName = MONTH_ABBR_ES[monthIdx] || norm.slice(5, 7);
  return `${monthName} ${year}`;
}

/**
 * Computes a deterministic palette index from a YYYY-MM string (e.g. "2026-08" -> consistent slot),
 * guaranteeing the exact same color for a given month everywhere in the app even when different
 * components load subsets of periods.
 */
function getMonthPaletteIndex(rawDate) {
  const ym = getPeriodMonthKey(rawDate);
  if (!ym || ym.length < 7) return 0;
  const y = parseInt(ym.slice(0, 4), 10) || 2026;
  const m = parseInt(ym.slice(5, 7), 10) || 1;
  // Offset so 2026-08 = index 0 (indigo), 2026-09 = 1 (teal), 2026-10 = 2 (amber),
  // 2026-11 = 3 (violet), 2026-12 = 4 (cyan), 2027-01 = 5 (rose), etc.
  const totalMonths = y * 12 + (m - 1);
  const baseMonths = 2026 * 12 + 7; // Aug 2026
  const delta = totalMonths - baseMonths;
  return ((delta % PERIOD_PALETTE.length) + PERIOD_PALETTE.length) % PERIOD_PALETTE.length;
}

export function getPeriodStyle(rawDate, isLight = false) {
  const idx = getMonthPaletteIndex(rawDate);
  const entry = PERIOD_PALETTE[idx] || PERIOD_PALETTE[0];
  return isLight ? entry.light : entry.dark;
}

/**
 * Given a chronologically sorted list of rebalances, computes for each rebalance index
 * which tickers are newly opened in that period vs carried over from an earlier period
 * (along with the exact opening date for each ticker in that period).
 */
export function buildRebalanceTickerOrigins(rebalances = []) {
  const sorted = [...(rebalances || [])].sort((a, b) =>
    normalizePeriodDate(a.date || a.rebalance_date).localeCompare(
      normalizePeriodDate(b.date || b.rebalance_date)
    )
  );

  // Track active open date per ticker across consecutive active rebalances
  let prevActiveSet = new Set();
  const currentEntryDate = {};
  const perRebalance = {};

  sorted.forEach((reb) => {
    const rebDate = normalizePeriodDate(reb.date || reb.rebalance_date);
    if (!rebDate) return;
    const isAct = reb.isActive ?? reb.is_active ?? true;
    const tickers = Array.isArray(reb.tickers) ? reb.tickers : [];
    const tickerInfoMap = {};

    if (!isAct) {
      tickers.forEach((t) => {
        tickerInfoMap[t] = { isNew: false, entryDate: rebDate };
      });
      perRebalance[rebDate] = tickerInfoMap;
      return;
    }

    const nextActiveSet = new Set(tickers);

    // Closed tickers leave active map so if re-bought later they count as newly opened
    prevActiveSet.forEach((t) => {
      if (!nextActiveSet.has(t)) {
        delete currentEntryDate[t];
      }
    });

    tickers.forEach((t) => {
      if (!prevActiveSet.has(t) || !currentEntryDate[t]) {
        currentEntryDate[t] = rebDate;
        tickerInfoMap[t] = { isNew: true, entryDate: rebDate };
      } else {
        tickerInfoMap[t] = { isNew: false, entryDate: currentEntryDate[t] };
      }
    });

    prevActiveSet = nextActiveSet;
    perRebalance[rebDate] = tickerInfoMap;
  });

  return {
    perRebalance,
    latestEntryByTicker: { ...currentEntryDate },
  };
}
