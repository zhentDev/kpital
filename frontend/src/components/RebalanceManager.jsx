import { useEffect, useMemo, useRef, useState } from "react";
import toast from "react-hot-toast";
import { createRebalance, deleteRebalance, fetchRebalances, searchTicker, toggleRebalanceActiveApi } from "../api/client";
import { usePortfolioStore } from "../store/portfolioStore";
import { toastConfirm } from "../utils/toastAlerts";
import { DynamicDatePicker } from "./Common";
import { useTheme } from "../context/ThemeContext";
import {
  buildRebalanceTickerOrigins,
  formatPeriodShortLabel,
  getPeriodStyle,
  normalizePeriodDate,
} from "../utils/rebalancePeriodColors";

export default function RebalanceManager({ onRefresh }) {
  const { theme } = useTheme();
  const isLight = theme === "light";
  const { settingsByMode, mode, setInvestment } = usePortfolioStore();
  const currentSettings = settingsByMode?.[mode] || settingsByMode?.historical || {
    tickers: [],
    investment: 2000,
    period: "1Y",
    numSlots: 15,
  };
  const { numSlots = 15, investment = 2000 } = currentSettings;
  const [rebalances, setRebalances] = useState([]);
  const [loading, setLoading] = useState(true);
  const [isSaving, setIsSaving] = useState(false);
  const [busyActionLabel, setBusyActionLabel] = useState("");
  const [error, setError] = useState(null);

  // Form State
  const [activeTab, setActiveTab] = useState("history"); // 'history' | 'create'
  const [localInvestment, setLocalInvestment] = useState(investment);
  const [date, setDate] = useState(() => new Date().toISOString().split("T")[0]);
  const [formTickers, setFormTickers] = useState([]);
  const [selectedForDeletion, setSelectedForDeletion] = useState([]);
  const [batchInput, setBatchInput] = useState("");

  // Search State
  const [query, setQuery] = useState("");
  const [searching, setSearching] = useState(false);
  const [searchResult, setSearchResult] = useState(null);
  const [searchError, setSearchError] = useState("");
  const inputRef = useRef(null);

  const loadRebalances = async () => {
    setLoading(true);
    try {
      const data = await fetchRebalances("historical", { bypassCache: true });
      setRebalances(data);
      if (data.length > 0) {
        // Pre-fill form with the last rebalance tickers
        setFormTickers([...data[data.length - 1].tickers]);
      }
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    loadRebalances();
  }, []);

  useEffect(() => {
    setLocalInvestment(investment);
  }, [investment]);

  const handleSearch = async () => {
    if (!query.trim()) return;
    setSearching(true);
    setSearchResult(null);
    setSearchError("");
    try {
      const result = await searchTicker(query.trim());
      if (result.valid) {
        setSearchResult(result);
      } else {
        setSearchError(`"${query.toUpperCase()}" no encontrado en Yahoo Finance`);
      }
    } catch {
      setSearchError("Error de conexión");
    } finally {
      setSearching(false);
    }
  };

  const handleAddTicker = () => {
    if (!searchResult) return;
    if (formTickers.length >= numSlots) {
      setSearchError(`Máximo ${numSlots} empresas permitidas`);
      return;
    }
    if (!formTickers.includes(searchResult.ticker)) {
      setFormTickers([...formTickers, searchResult.ticker]);
    }
    setQuery("");
    setSearchResult(null);
  };

  // Batch paste group of tickers
  const handleBatchAdd = () => {
    if (!batchInput.trim()) return;
    const extracted = batchInput
      .split(/[\s,;]+/)
      .map((t) => t.trim().toUpperCase())
      .filter((t) => t.length > 0 && /^[A-Z0-9.-]+$/.test(t));

    const uniqueNew = extracted.filter((t) => !formTickers.includes(t));
    const combined = [...formTickers, ...uniqueNew].slice(0, numSlots);
    setFormTickers(combined);
    setBatchInput("");
  };

  const handleRemoveTicker = (ticker) => {
    setFormTickers((prev) => prev.filter((t) => t !== ticker));
    setSelectedForDeletion((prev) => prev.filter((t) => t !== ticker));
  };

  const toggleForDeletion = (ticker) => {
    setSelectedForDeletion((prev) =>
      prev.includes(ticker) ? prev.filter((t) => t !== ticker) : [...prev, ticker],
    );
  };

  const handleDeleteSelected = () => {
    setFormTickers((prev) => prev.filter((t) => !selectedForDeletion.includes(t)));
    setSelectedForDeletion([]);
  };

  const handleClearAll = async () => {
    if (formTickers.length === 0) return;
    const isConfirmed = await toastConfirm(
      "¿Vaciar todas las posiciones seleccionadas de este borrador?",
    );
    if (isConfirmed) {
      setFormTickers([]);
      setSelectedForDeletion([]);
    }
  };

  const handleSubmit = async () => {
    if (isSaving) return;
    if (formTickers.length === 0) {
      toast.error("Debes agregar al menos 1 posición al rebalanceo");
      return;
    }
    setIsSaving(true);
    setBusyActionLabel(`Guardando rebalanceo del ${date} y sincronizando historial...`);
    try {
      await createRebalance({
        rebalance_date: date,
        cash_added: 0,
        tickers: formTickers,
      });
      await loadRebalances();
      setActiveTab("history");
      onRefresh?.();
      toast.success(
        `Rebalanceo de Kpital guardado con éxito para el ${date} (${formTickers.length} posiciones)`,
      );
    } catch (e) {
      toast.error("Error guardando el rebalanceo: " + e.message);
    } finally {
      setIsSaving(false);
      setBusyActionLabel("");
    }
  };

  const handleDelete = async (delDate) => {
    if (isSaving) return;
    const isConfirmed = await toastConfirm(
      `¿Estás seguro de eliminar por completo el grupo de rebalanceo del ${delDate}?`,
    );
    if (!isConfirmed) return;
    setIsSaving(true);
    setBusyActionLabel(`Eliminando rebalanceo del ${delDate}...`);
    try {
      await deleteRebalance(delDate);
      await loadRebalances();
      onRefresh?.();
      toast.success(`Rebalanceo del ${delDate} eliminado`);
    } catch (e) {
      toast.error("Error eliminando: " + e.message);
    } finally {
      setIsSaving(false);
      setBusyActionLabel("");
    }
  };

  // Toggle Activo / Inactivo en RebalanceManager
  const handleToggleActive = async (targetDate, currentActive) => {
    if (isSaving) return;
    const newStatus = !currentActive;
    setIsSaving(true);
    setBusyActionLabel(newStatus ? `Activando rebalanceo ${targetDate}...` : `Desactivando rebalanceo ${targetDate}...`);
    try {
      await toggleRebalanceActiveApi({
        rebalance_date: targetDate,
        is_active: newStatus,
        strategy_id: "historical",
      });
      await loadRebalances();
      onRefresh?.();
      toast.success(
        newStatus
          ? `Rebalanceo ${targetDate} activado`
          : `Rebalanceo ${targetDate} desactivado`
      );
    } catch (e) {
      toast.error("Error al cambiar estado: " + e.message);
    } finally {
      setIsSaving(false);
      setBusyActionLabel("");
    }
  };

  // Modal de edición rápida para RebalanceManager
  const [editingReb, setEditingReb] = useState(null);
  const [editList, setEditList] = useState([]);
  const [editSubs, setEditSubs] = useState({});
  const [editNewTicker, setEditNewTicker] = useState("");
  const [editNewSub, setEditNewSub] = useState("");
  const [savingEdit, setSavingEdit] = useState(false);

  const { perRebalance: tickerOriginsByDate } = useMemo(
    () => buildRebalanceTickerOrigins(rebalances),
    [rebalances]
  );

  const handleOpenEdit = (r) => {
    setEditingReb(r);
    setEditList([...(r.tickers || [])]);
    setEditSubs({ ...(r.substitutes || {}) });
    setEditNewTicker("");
    setEditNewSub("");
  };

  const handleSaveEdit = async () => {
    if (!editingReb) return;
    setSavingEdit(true);
    const targetDate = editingReb.date;
    const isAct = editingReb.isActive ?? editingReb.is_active ?? true;
    try {
      await createRebalance({
        rebalance_date: targetDate,
        cash_added: editingReb.cash_added || 0,
        tickers: editList,
        strategy_id: "historical",
        is_active: isAct,
        substitutes: editSubs,
      });
      await loadRebalances();
      onRefresh?.();
      toast.success(`Rebalanceo del ${targetDate} modificado con éxito`);
      setEditingReb(null);
    } catch (e) {
      toast.error(e.message || "Error al actualizar rebalanceo");
    } finally {
      setSavingEdit(false);
    }
  };

  return (
    <div style={{ display: "flex", flexDirection: "column", gap: "18px", height: "100%" }}>
      {/* GLOBAL SETTINGS */}
      <div>
        <h3 style={{ margin: "0 0 8px 0", fontSize: "1rem", fontWeight: 700 }}>
          Capital Invertido Real (Kpital)
        </h3>
        <div style={{ display: "flex", alignItems: "center", gap: "10px", flexWrap: "wrap" }}>
          <span style={{ color: "var(--text-secondary)", fontSize: "1rem" }}>$</span>
          <input
            type="number"
            value={localInvestment}
            min={1}
            step="any"
            onChange={(e) => setLocalInvestment(e.target.value)}
            onKeyDown={(e) => {
              if (e.key === "Enter") {
                setInvestment(localInvestment);
                onRefresh?.();
              }
            }}
            style={{ maxWidth: "140px", textAlign: "right", fontWeight: 700 }}
          />
          <button
            className="btn btn-primary"
            style={{ padding: "4px 10px", fontSize: "0.75rem" }}
            onClick={() => {
              setInvestment(localInvestment);
              onRefresh?.();
            }}
            disabled={Number(localInvestment) === Number(investment)}
          >
            Aplicar
          </button>
          <span style={{ fontSize: "0.75rem", color: "var(--text-muted)" }}>
            = ${(investment / numSlots).toFixed(2)} / slot ({numSlots} slots)
          </span>
        </div>
      </div>

      <hr style={{ border: "none", borderTop: "1px solid var(--border)", margin: 0 }} />

      {/* TABS NAVIGATION */}
      <div
        style={{
          display: "flex",
          gap: 6,
          background: "rgba(255, 255, 255, 0.03)",
          padding: 4,
          borderRadius: "var(--radius-sm)",
          border: "1px solid var(--border)",
        }}
      >
        <button
          type="button"
          onClick={() => setActiveTab("history")}
          style={{
            flex: 1,
            padding: "8px 10px",
            fontSize: "0.78rem",
            fontWeight: 700,
            borderRadius: 4,
            border: "none",
            background: activeTab === "history" ? "var(--accent-primary)" : "transparent",
            color: activeTab === "history" ? "#000" : "var(--text-secondary)",
            cursor: "pointer",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            gap: 6,
            transition: "all 0.15s ease",
            whiteSpace: "nowrap",
          }}
        >
          <span>📜 Historial</span>
          <span
            style={{
              fontSize: "0.7rem",
              padding: "1px 6px",
              borderRadius: 10,
              background: activeTab === "history" ? "rgba(0,0,0,0.25)" : "rgba(255,255,255,0.08)",
              color: activeTab === "history" ? "#000" : "var(--text-muted)",
            }}
          >
            {rebalances.length}
          </span>
        </button>

        <button
          type="button"
          onClick={() => setActiveTab("create")}
          style={{
            flex: 1,
            padding: "8px 10px",
            fontSize: "0.78rem",
            fontWeight: 700,
            borderRadius: 4,
            border: "none",
            background: activeTab === "create" ? "var(--accent-primary)" : "transparent",
            color: activeTab === "create" ? "#000" : "var(--text-secondary)",
            cursor: "pointer",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            gap: 6,
            transition: "all 0.15s ease",
            whiteSpace: "nowrap",
          }}
        >
          <span>⚡ + Rebalancear</span>
        </button>
      </div>

      {/* INDICADOR DE CARGA / SINCRONIZACIÓN ACTIVA */}
      {(isSaving || loading) && (
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 10,
            padding: "10px 14px",
            borderRadius: "var(--radius-sm)",
            background: isLight ? "rgba(2, 132, 199, 0.08)" : "rgba(0, 229, 255, 0.08)",
            border: isLight ? "1px solid rgba(2, 132, 199, 0.3)" : "1px solid rgba(0, 229, 255, 0.3)",
            color: isLight ? "#0369a1" : "#38bdf8",
            fontSize: "0.78rem",
            fontWeight: 600,
          }}
        >
          <span
            className="spinner"
            style={{ width: 15, height: 15, borderWidth: 2, margin: 0, flexShrink: 0 }}
          />
          <span>{busyActionLabel || "Cargando historial de rebalanceos..."}</span>
        </div>
      )}

      {/* TAB CONTENT: HISTORY */}
      {activeTab === "history" && (
        <div className="fade-up" style={{ display: "flex", flexDirection: "column", flex: 1, minHeight: 0 }}>
          <div
            style={{
              display: "flex",
              justifyContent: "space-between",
              alignItems: "center",
              marginBottom: "12px",
            }}
          >
            <h3 style={{ margin: 0, fontSize: "0.95rem", fontWeight: 700 }}>
              📜 Historial de Rebalanceos Kpital ({rebalances.length})
            </h3>
            <button
              type="button"
              className="btn btn-sm btn-ghost"
              onClick={() => setActiveTab("create")}
              style={{ fontSize: "0.72rem", padding: "3px 8px" }}
            >
              + Nuevo
            </button>
          </div>

          {loading ? (
            <div className="spinner" />
          ) : error ? (
            <div style={{ color: "var(--loss)", fontSize: "0.8rem" }}>{error}</div>
          ) : rebalances.length === 0 ? (
            <div
              style={{
                color: "var(--text-muted)",
                fontSize: "0.78rem",
                textAlign: "center",
                padding: "24px 0",
              }}
            >
              <p style={{ margin: "0 0 10px 0" }}>No hay rebalanceos registrados.</p>
              <button
                className="btn btn-sm btn-primary"
                onClick={() => setActiveTab("create")}
                style={{ fontSize: "0.75rem" }}
              >
                + Registrar Primer Rebalanceo
              </button>
            </div>
          ) : (
            <div
              style={{
                display: "flex",
                flexDirection: "column",
                gap: "10px",
                flex: 1,
                minHeight: 280,
                maxHeight: 420,
                overflowY: "auto",
              }}
            >
              {[...rebalances]
                .sort((a, b) =>
                  normalizePeriodDate(b.date || b.rebalance_date).localeCompare(
                    normalizePeriodDate(a.date || a.rebalance_date)
                  )
                )
                .map((r, idx, arr) => {
                const isLatest = idx === 0;
                const isInitial = idx === arr.length - 1;
                const isAct = r.isActive ?? r.is_active ?? true;
                const subs = r.substitutes || {};
                const rebKey = normalizePeriodDate(r.date || r.rebalance_date);
                const pStyle = getPeriodStyle(rebKey, isLight);
                const originsMap = tickerOriginsByDate[rebKey] || {};
                const newCount = (r.tickers || []).filter((t) => originsMap[t]?.isNew).length;
                return (
                  <div
                    key={r.date}
                    style={{
                      background: isLatest ? pStyle.bg : isLight ? "#ffffff" : "var(--bg-surface)",
                      padding: "12px 14px",
                      borderRadius: "var(--radius-sm)",
                      border: `1px solid ${isLatest ? pStyle.border : "var(--border)"}`,
                      borderLeft: `4px solid ${pStyle.accent}`,
                      display: "flex",
                      justifyContent: "space-between",
                      alignItems: "center",
                      gap: 10,
                      opacity: isAct ? 1 : 0.65,
                      transition: "all 0.2s ease",
                    }}
                  >
                    <div>
                      <div style={{ display: "flex", alignItems: "center", gap: 6, flexWrap: "wrap" }}>
                        <span
                          style={{
                            width: 8,
                            height: 8,
                            borderRadius: "50%",
                            background: pStyle.accent,
                            display: "inline-block",
                            flexShrink: 0,
                          }}
                        />
                        <strong
                          className="mono"
                          style={{
                            color: pStyle.text,
                            fontSize: "0.85rem",
                          }}
                        >
                          {r.date}
                        </strong>
                        <span
                          style={{
                            fontSize: "0.64rem",
                            padding: "1px 6px",
                            borderRadius: 4,
                            background: pStyle.bg,
                            border: `1px solid ${pStyle.border}`,
                            color: pStyle.text,
                            fontWeight: 700,
                          }}
                        >
                          {formatPeriodShortLabel(rebKey)}
                          {!isInitial && newCount > 0 ? ` · +${newCount} nuevas` : isInitial ? " · Inicial" : ""}
                        </span>
                        {isLatest && (
                          <span
                            style={{
                              fontSize: "0.65rem",
                              padding: "1px 5px",
                              borderRadius: 4,
                              background: "rgba(0,229,255,0.15)",
                              color: "var(--accent-primary)",
                              fontWeight: 700,
                            }}
                          >
                            VIGENTE
                          </span>
                        )}
                        {/* Toggle Activo / Inactivo */}
                        <button
                          type="button"
                          onClick={() => handleToggleActive(r.date, isAct)}
                          style={{
                            fontSize: "0.65rem",
                            padding: "2px 6px",
                            borderRadius: 4,
                            border: isAct
                              ? "1px solid rgba(16, 185, 129, 0.4)"
                              : isLight ? "1px solid rgba(0,0,0,0.15)" : "1px solid rgba(255, 255, 255, 0.15)",
                            background: isAct
                              ? "rgba(16, 185, 129, 0.15)"
                              : isLight ? "rgba(0, 0, 0, 0.04)" : "rgba(255, 255, 255, 0.05)",
                            color: isAct ? "#10b981" : "var(--text-muted)",
                            fontWeight: 700,
                            cursor: "pointer",
                            display: "inline-flex",
                            alignItems: "center",
                            gap: 4,
                          }}
                          title={isAct ? "Desactivar de simulación" : "Activar en simulación"}
                        >
                          <span>{isAct ? "●" : "○"}</span>
                          {isAct ? "ACTIVO" : "INACTIVO"}
                        </button>
                      </div>

                      <div
                        style={{
                          marginTop: "6px",
                          fontSize: "0.75rem",
                          color: "var(--text-secondary)",
                          display: "flex",
                          gap: 6,
                          flexWrap: "wrap",
                          alignItems: "center",
                        }}
                      >
                        {r.tickers.map((t) => {
                          const sub = subs[t];
                          const origin = originsMap[t];
                          const isNewHere = Boolean(origin?.isNew);
                          const originDate = origin?.entryDate || rebKey;
                          const originStyle = getPeriodStyle(originDate, isLight);
                          const pillBg = sub
                            ? isLight ? "rgba(245, 158, 11, 0.12)" : "rgba(245, 158, 11, 0.18)"
                            : isNewHere
                            ? pStyle.bg
                            : isLight ? "rgba(0,0,0,0.04)" : "rgba(255,255,255,0.05)";
                          const pillBorder = sub
                            ? "1px solid rgba(245, 158, 11, 0.4)"
                            : isNewHere
                            ? `1px solid ${pStyle.border}`
                            : `1px solid ${isLight ? "rgba(0,0,0,0.08)" : "rgba(255,255,255,0.08)"}`;
                          const pillColor = sub
                            ? (isLight ? "#b45309" : "#fbbf24")
                            : isNewHere
                            ? pStyle.text
                            : "var(--text-primary)";
                          return (
                            <span
                              key={t}
                              className="mono"
                              style={{
                                background: pillBg,
                                border: pillBorder,
                                color: pillColor,
                                padding: "2px 6px",
                                borderRadius: 4,
                                fontSize: "0.7rem",
                                display: "inline-flex",
                                alignItems: "center",
                                gap: 4,
                              }}
                              title={
                                sub
                                  ? `Acción sustituta de ${sub} · Abierta en ${originDate}`
                                  : isNewHere
                                  ? `Nueva en este período (${rebKey})`
                                  : `Abierta desde ${originDate} (${formatPeriodShortLabel(originDate)})`
                              }
                            >
                              <span
                                style={{
                                  width: 6,
                                  height: 6,
                                  borderRadius: "50%",
                                  background: originStyle.accent,
                                  display: "inline-block",
                                  flexShrink: 0,
                                }}
                              />
                              <strong>{t}</strong>
                              {isNewHere && !isInitial && !sub && (
                                <span style={{ fontSize: "0.58rem", fontWeight: 800, opacity: 0.9 }}>
                                  NEW
                                </span>
                              )}
                              {sub && (
                                <span style={{ fontSize: "0.62rem", color: isLight ? "#92400e" : "#fef08a", fontWeight: 700 }}>
                                  🔄 {sub}
                                </span>
                              )}
                            </span>
                          );
                        })}
                      </div>
                    </div>

                    <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                      <button
                        className="btn btn-sm btn-secondary"
                        onClick={() => handleOpenEdit(r)}
                        style={{ fontSize: "0.72rem", padding: "4px 8px", whiteSpace: "nowrap" }}
                        title="Editar tickers y acciones sustitutas"
                      >
                        ⚙️ Editar
                      </button>
                      <button
                        className="btn btn-sm btn-danger"
                        onClick={() => handleDelete(r.date)}
                        style={{ fontSize: "0.72rem", padding: "4px 8px", whiteSpace: "nowrap" }}
                        title="Eliminar este grupo de rebalanceo completo"
                      >
                        🗑️ Eliminar
                      </button>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </div>
      )}

      {/* TAB CONTENT: NEW REBALANCE FORM */}
      {activeTab === "create" && (
        <div className="fade-up">
          <div
            style={{
              display: "flex",
              justifyContent: "space-between",
              alignItems: "center",
              marginBottom: "12px",
            }}
          >
            <h3 style={{ margin: 0, fontSize: "0.95rem", fontWeight: 700 }}>
              ⚡ Nuevo Rebalanceo Mensual (Kpital Tech)
            </h3>
            <button
              type="button"
              className="btn btn-sm btn-ghost"
              onClick={() => setActiveTab("history")}
              style={{ fontSize: "0.72rem", padding: "3px 8px" }}
            >
              ← Ver Historial
            </button>
          </div>

        <div style={{ marginBottom: "14px" }}>
          <label
            style={{
              display: "block",
              fontSize: "0.75rem",
              color: "var(--text-muted)",
              marginBottom: 4,
            }}
          >
            Fecha del Rebalanceo:
          </label>
          <DynamicDatePicker
            value={date}
            onChange={(val) => setDate(val)}
          />
        </div>

        {/* BATCH GROUP ADDER (Carga de Tickers en Bloque) */}
        <div
          style={{
            marginBottom: "14px",
            background: "rgba(255,255,255,0.02)",
            padding: "12px",
            borderRadius: "var(--radius-sm)",
            border: "1px solid var(--border)",
          }}
        >
          <label
            style={{
              display: "block",
              fontSize: "0.75rem",
              fontWeight: 700,
              color: "var(--accent-primary)",
              marginBottom: 6,
            }}
          >
            🚀 Cargar Grupo de Tickers en Bloque:
          </label>
          <div style={{ display: "flex", gap: "8px" }}>
            <input
              type="text"
              placeholder="ORCL HPQ ON NTAP AMAT..."
              value={batchInput}
              onChange={(e) => setBatchInput(e.target.value)}
              onKeyDown={(e) => e.key === "Enter" && handleBatchAdd()}
              style={{
                flex: 1,
                padding: "7px 10px",
                borderRadius: "4px",
                border: "1px solid var(--border)",
                background: "var(--bg-surface)",
                color: "var(--text-primary)",
                fontSize: "0.78rem",
                fontFamily: "'JetBrains Mono', monospace",
              }}
            />
            <button
              type="button"
              className="btn btn-ghost"
              onClick={handleBatchAdd}
              style={{ fontSize: "0.75rem", padding: "6px 12px", whiteSpace: "nowrap" }}
            >
              Cargar Grupo
            </button>
          </div>
          <span
            style={{
              fontSize: "0.68rem",
              color: "var(--text-muted)",
              marginTop: 4,
              display: "block",
            }}
          >
            Pega múltiples acciones separadas por espacio para agregarlas al instante.
          </span>
        </div>

        {/* Individual Ticker Search */}
        <div style={{ marginBottom: "14px" }}>
          <label
            style={{
              display: "block",
              fontSize: "0.75rem",
              color: "var(--text-muted)",
              marginBottom: 4,
            }}
          >
            O buscar y agregar ticker individual:
          </label>
          <div style={{ display: "flex", gap: "8px" }}>
            <input
              ref={inputRef}
              type="text"
              placeholder="Ticker (ej: MSFT)"
              value={query}
              onChange={(e) => {
                setQuery(e.target.value.toUpperCase());
                setSearchResult(null);
                setSearchError("");
              }}
              onKeyDown={(e) => e.key === "Enter" && handleSearch()}
              style={{ flex: 1, maxWidth: "160px", textTransform: "uppercase", fontSize: "0.8rem" }}
            />
            <button
              className="btn btn-ghost"
              onClick={handleSearch}
              disabled={searching || !query}
              style={{ fontSize: "0.75rem" }}
            >
              {searching ? (
                <span className="spinner" style={{ width: 14, height: 14, borderWidth: 1.5 }} />
              ) : (
                "🔍 Buscar"
              )}
            </button>
          </div>
          {searchError && (
            <div style={{ marginTop: 6, fontSize: "0.72rem", color: "var(--loss)" }}>
              {searchError}
            </div>
          )}

          {searchResult && (
            <div
              style={{
                marginTop: 10,
                padding: "10px 14px",
                background: "rgba(0, 229, 255, 0.04)",
                borderRadius: "var(--radius-sm)",
                border: "1px solid rgba(0, 229, 255, 0.25)",
                display: "flex",
                alignItems: "center",
                justifyContent: "space-between",
                gap: 12,
              }}
            >
              <div>
                <div style={{ display: "flex", alignItems: "center", gap: 6 }}>
                  <strong style={{ color: "var(--accent-primary)", fontSize: "0.9rem" }}>
                    {searchResult.ticker}
                  </strong>
                  <span
                    style={{
                      fontSize: "0.65rem",
                      padding: "1px 5px",
                      borderRadius: 4,
                      background: "rgba(255,255,255,0.08)",
                      color: "#94a3b8",
                    }}
                  >
                    {searchResult.exchange}
                  </span>
                </div>
                <div style={{ fontSize: "0.75rem", marginTop: 2, color: "var(--text-primary)" }}>
                  {searchResult.name} ·{" "}
                  <strong style={{ color: "#fff" }}>${searchResult.price}</strong>
                </div>
              </div>
              <button
                className="btn btn-primary"
                style={{ padding: "6px 12px", fontSize: "0.75rem" }}
                onClick={handleAddTicker}
              >
                + Agregar
              </button>
            </div>
          )}
        </div>

        {/* Selected Tickers List */}
        <div>
          <div
            style={{
              display: "flex",
              justifyContent: "space-between",
              alignItems: "center",
              marginBottom: 8,
            }}
          >
            <span style={{ fontSize: "0.75rem", color: "var(--text-muted)" }}>
              Empresas en este rebalanceo:{" "}
              <strong>
                {formTickers.length}/{numSlots} slots
              </strong>
            </span>
            {formTickers.length > 0 && (
              <div style={{ display: "flex", gap: 12, alignItems: "center" }}>
                <button
                  type="button"
                  onClick={handleDeleteSelected}
                  style={{
                    background: "#ef444422",
                    border: "1px solid #ef444455",
                    color: "#ef4444",
                    fontSize: "0.7rem",
                    cursor: "pointer",
                    padding: "2px 8px",
                    borderRadius: 4,
                    fontWeight: 700,
                    opacity: selectedForDeletion.length > 0 ? 1 : 0,
                    pointerEvents: selectedForDeletion.length > 0 ? "auto" : "none",
                    transition: "opacity 0.2s ease",
                  }}
                >
                  Borrar seleccionados ({Math.max(selectedForDeletion.length, 1)})
                </button>
                <button
                  type="button"
                  onClick={handleClearAll}
                  style={{
                    background: "none",
                    border: "none",
                    color: "#ef4444",
                    fontSize: "0.72rem",
                    cursor: "pointer",
                    fontWeight: 600,
                    textDecoration: "underline",
                  }}
                >
                  Limpiar todo
                </button>
              </div>
            )}
          </div>

          <div
            style={{
              display: "flex",
              flexWrap: "wrap",
              gap: "6px",
              minHeight: 40,
              padding: 8,
              background: "rgba(0,0,0,0.2)",
              borderRadius: "var(--radius-sm)",
              border: "1px solid var(--border)",
            }}
          >
            {formTickers.length === 0 ? (
              <span style={{ fontSize: "0.72rem", color: "var(--text-muted)" }}>
                No hay posiciones agregadas. Pega un grupo o busca un ticker.
              </span>
            ) : (
              formTickers.map((ticker) => (
                <div
                  key={ticker}
                  onClick={() => toggleForDeletion(ticker)}
                  style={{
                    background: selectedForDeletion.includes(ticker)
                      ? "#ef444426"
                      : "var(--bg-surface)",
                    border: `1px solid ${selectedForDeletion.includes(ticker) ? "#ef444459" : "var(--border)"}`,
                    padding: "4px 8px",
                    borderRadius: "4px",
                    fontSize: "0.75rem",
                    display: "flex",
                    gap: "6px",
                    alignItems: "center",
                    cursor: "pointer",
                    transition: "all 0.15s ease",
                  }}
                  title="Clic para seleccionar/deseleccionar para borrar"
                >
                  <span
                    style={{
                      color: selectedForDeletion.includes(ticker)
                        ? "#ef4444"
                        : "var(--accent-primary)",
                      fontWeight: "bold",
                    }}
                  >
                    {ticker}
                  </span>
                  <button
                    style={{
                      background: "none",
                      border: "none",
                      color: selectedForDeletion.includes(ticker) ? "#ef4444" : "var(--loss)",
                      cursor: "pointer",
                      fontSize: "0.8rem",
                      padding: 0,
                      opacity: 0.7,
                    }}
                    onClick={(e) => {
                      e.stopPropagation();
                      handleRemoveTicker(ticker);
                    }}
                  >
                    ✕
                  </button>
                </div>
              ))
            )}
          </div>
        </div>

        <button
          className="btn btn-primary"
          disabled={isSaving}
          style={{
            marginTop: "18px",
            width: "100%",
            padding: "12px",
            fontSize: "0.85rem",
            fontWeight: 700,
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            gap: 8,
            cursor: isSaving ? "not-allowed" : "pointer",
            opacity: isSaving ? 0.78 : 1,
          }}
          onClick={handleSubmit}
        >
          {isSaving ? (
            <>
              <span
                className="spinner"
                style={{
                  width: 15,
                  height: 15,
                  borderWidth: 2,
                  margin: 0,
                  borderTopColor: isLight ? "#ffffff" : "#000000",
                }}
              />
              <span>Guardando rebalanceo ({date})…</span>
            </>
          ) : (
            `Guardar Rebalanceo (${date})`
          )}
        </button>
        </div>
      )}

      {/* MODAL DE EDICIÓN EN REBALANCE MANAGER */}
      {editingReb && (
        <div
          style={{
            position: "fixed",
            inset: 0,
            background: "rgba(0, 0, 0, 0.75)",
            backdropFilter: "blur(6px)",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            zIndex: 9999,
            padding: 16,
          }}
          onClick={(e) => {
            if (e.target === e.currentTarget) setEditingReb(null);
          }}
        >
          <div
            style={{
              background: isLight ? "#ffffff" : "var(--bg-surface)",
              border: isLight ? "1px solid rgba(0,0,0,0.15)" : "1px solid var(--border)",
              borderRadius: 12,
              width: "100%",
              maxWidth: 580,
              maxHeight: "90vh",
              overflowY: "auto",
              padding: 24,
              boxShadow: "0 20px 40px rgba(0,0,0,0.5)",
            }}
          >
            <div style={{ display: "flex", justifyContent: "space-between", alignItems: "center", marginBottom: 16 }}>
              <div>
                <h3 style={{ margin: 0, fontSize: "1.1rem", color: "var(--text-primary)" }}>
                  ⚙️ Editar Rebalanceo ({editingReb.date})
                </h3>
                <span style={{ fontSize: "0.75rem", color: "var(--text-muted)" }}>
                  Modifica las posiciones y especifica si alguna es sustituta
                </span>
              </div>
              <button
                type="button"
                onClick={() => setEditingReb(null)}
                style={{
                  background: "none",
                  border: "none",
                  color: "var(--text-muted)",
                  fontSize: "1.2rem",
                  cursor: "pointer",
                }}
              >
                ✕
              </button>
            </div>

            {/* Formulario rápido para agregar */}
            <div
              style={{
                background: isLight ? "rgba(0,0,0,0.03)" : "rgba(255,255,255,0.03)",
                border: isLight ? "1px solid rgba(0,0,0,0.08)" : "1px solid rgba(255,255,255,0.08)",
                borderRadius: 8,
                padding: 12,
                marginBottom: 16,
              }}
            >
              <div style={{ fontSize: "0.8rem", fontWeight: 700, color: "var(--text-primary)", marginBottom: 8 }}>
                ➕ Agregar Posición
              </div>
              <div style={{ display: "flex", gap: 8, flexWrap: "wrap", alignItems: "center" }}>
                <input
                  type="text"
                  placeholder="Ticker real (ej: ENB)"
                  value={editNewTicker}
                  onChange={(e) => setEditNewTicker(e.target.value.toUpperCase().trim())}
                  style={{
                    flex: 1,
                    minWidth: 120,
                    background: isLight ? "#ffffff" : "var(--bg-card)",
                    border: isLight ? "1px solid rgba(0,0,0,0.15)" : "1px solid var(--border)",
                    color: "var(--text-primary)",
                    borderRadius: 6,
                    padding: "6px 10px",
                    fontSize: "0.82rem",
                  }}
                />
                <input
                  type="text"
                  placeholder="Sustituye a (ej: ET - opcional)"
                  value={editNewSub}
                  onChange={(e) => setEditNewSub(e.target.value.toUpperCase().trim())}
                  style={{
                    flex: 1,
                    minWidth: 140,
                    background: isLight ? "#ffffff" : "var(--bg-card)",
                    border: isLight ? "1px solid rgba(0,0,0,0.15)" : "1px solid var(--border)",
                    color: "var(--text-primary)",
                    borderRadius: 6,
                    padding: "6px 10px",
                    fontSize: "0.82rem",
                  }}
                />
                <button
                  type="button"
                  onClick={() => {
                    if (!editNewTicker) return;
                    if (!editList.includes(editNewTicker)) {
                      setEditList([...editList, editNewTicker]);
                    }
                    if (editNewSub) {
                      setEditSubs({ ...editSubs, [editNewTicker]: editNewSub });
                    }
                    setEditNewTicker("");
                    setEditNewSub("");
                  }}
                  style={{
                    background: "var(--accent-primary)",
                    border: "none",
                    color: "#000",
                    fontWeight: 700,
                    fontSize: "0.78rem",
                    borderRadius: 6,
                    padding: "7px 14px",
                    cursor: "pointer",
                  }}
                >
                  Agregar
                </button>
              </div>
            </div>

            {/* Lista actual */}
            <div style={{ marginBottom: 20 }}>
              <div style={{ display: "flex", justifyContent: "space-between", marginBottom: 8 }}>
                <span style={{ fontSize: "0.82rem", fontWeight: 700, color: "var(--text-primary)" }}>
                  Posiciones asignadas ({editList.length})
                </span>
                <span style={{ fontSize: "0.72rem", color: "var(--text-muted)" }}>
                  Máximo: {numSlots}
                </span>
              </div>

              {editList.length === 0 ? (
                <div style={{ padding: 16, textAlign: "center", color: "var(--text-muted)", fontSize: "0.8rem" }}>
                  No hay tickers en este rebalanceo.
                </div>
              ) : (
                <div style={{ display: "flex", flexDirection: "column", gap: 8 }}>
                  {editList.map((t) => {
                    const currentSub = editSubs[t] || "";
                    return (
                      <div
                        key={t}
                        style={{
                          display: "flex",
                          alignItems: "center",
                          justifyContent: "space-between",
                          padding: "8px 12px",
                          borderRadius: 6,
                          background: isLight ? "rgba(0,0,0,0.02)" : "rgba(255,255,255,0.02)",
                          border: currentSub
                            ? "1px solid rgba(245, 158, 11, 0.4)"
                            : isLight ? "1px solid rgba(0,0,0,0.08)" : "1px solid rgba(255,255,255,0.06)",
                        }}
                      >
                        <div style={{ display: "flex", alignItems: "center", gap: 10 }}>
                          <span className="mono" style={{ fontWeight: 800, fontSize: "0.9rem", color: "var(--text-primary)" }}>
                            {t}
                          </span>
                          <div style={{ display: "flex", alignItems: "center", gap: 4 }}>
                            <span style={{ fontSize: "0.72rem", color: "var(--text-muted)" }}>Sustituye a:</span>
                            <input
                              type="text"
                              placeholder="Original"
                              value={currentSub}
                              onChange={(e) => {
                                const val = e.target.value.toUpperCase().trim();
                                const copy = { ...editSubs };
                                if (val) copy[t] = val;
                                else delete copy[t];
                                setEditSubs(copy);
                              }}
                              style={{
                                width: 90,
                                background: isLight ? "#ffffff" : "var(--bg-card)",
                                border: isLight ? "1px solid rgba(0,0,0,0.15)" : "1px solid var(--border)",
                                color: currentSub ? (isLight ? "#b45309" : "#fbbf24") : "var(--text-primary)",
                                borderRadius: 4,
                                padding: "2px 6px",
                                fontSize: "0.75rem",
                                fontWeight: currentSub ? 700 : 400,
                              }}
                            />
                            {currentSub && (
                              <button
                                type="button"
                                onClick={() => {
                                  const copy = { ...editSubs };
                                  delete copy[t];
                                  setEditSubs(copy);
                                }}
                                style={{
                                  background: "none",
                                  border: "none",
                                  color: "var(--text-muted)",
                                  cursor: "pointer",
                                  fontSize: "0.7rem",
                                  padding: "0 2px",
                                }}
                                title="Quitar sustituto"
                              >
                                ✕
                              </button>
                            )}
                          </div>
                        </div>

                        <button
                          type="button"
                          onClick={() => {
                            setEditList(editList.filter((x) => x !== t));
                            const copy = { ...editSubs };
                            delete copy[t];
                            setEditSubs(copy);
                          }}
                          style={{
                            background: "none",
                            border: "none",
                            color: "#ef4444",
                            cursor: "pointer",
                            fontSize: "0.75rem",
                          }}
                          title="Quitar acción"
                        >
                          🗑️ Quitar
                        </button>
                      </div>
                    );
                  })}
                </div>
              )}
            </div>

            {/* Botones de acción */}
            <div style={{ display: "flex", justifyContent: "flex-end", gap: 10, borderTop: isLight ? "1px solid rgba(0,0,0,0.08)" : "1px solid var(--border)", paddingTop: 16 }}>
              <button
                type="button"
                onClick={() => setEditingReb(null)}
                style={{
                  background: isLight ? "rgba(0,0,0,0.05)" : "rgba(255,255,255,0.05)",
                  border: isLight ? "1px solid rgba(0,0,0,0.1)" : "1px solid var(--border)",
                  color: "var(--text-muted)",
                  padding: "8px 16px",
                  borderRadius: 6,
                  cursor: "pointer",
                  fontSize: "0.82rem",
                }}
              >
                Cancelar
              </button>
              <button
                type="button"
                disabled={savingEdit}
                onClick={handleSaveEdit}
                style={{
                  background: "var(--accent-primary)",
                  border: "none",
                  color: "#000",
                  fontWeight: 700,
                  padding: "8px 20px",
                  borderRadius: 6,
                  cursor: savingEdit ? "not-allowed" : "pointer",
                  fontSize: "0.82rem",
                  opacity: savingEdit ? 0.7 : 1,
                }}
              >
                {savingEdit ? "Guardando..." : "Guardar Cambios"}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
