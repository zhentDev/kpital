package homes.zhent.kpital

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.*
import core.Core
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.concurrent.thread

/**
 * PocketSelectorActivity:
 * Interfaz interactiva nativa para seleccionar la cajita o cuenta bancaria.
 * Si el monto no vino en la notificación push (ej. Nequi), muestra un campo editable
 * para que el usuario escriba o ajuste el valor en 1 segundo antes de elegir la cajita.
 */
class PocketSelectorActivity : Activity() {

    companion object {
        const val EXTRA_BANK = "extra_bank"
        const val EXTRA_AMOUNT = "extra_amount"
        const val EXTRA_DESC = "extra_desc"
        const val EXTRA_TX_TYPE = "extra_tx_type"
        const val EXTRA_RAW_TEXT = "extra_raw_text"
        const val EXTRA_MOVEMENT_ID = "extra_movement_id"
        const val EXTRA_TIMESTAMP = "extra_timestamp"
    }

    private var currentAmount: Double = 0.0
    private var movementId: String? = null
    private var captureTimestamp: Long = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Asegurar que la pantalla se encienda y se muestre incluso sobre el bloqueo
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                android.view.WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val bank = intent.getStringExtra(EXTRA_BANK) ?: "Banco"
        val rawAmount = intent.getDoubleExtra(EXTRA_AMOUNT, 0.0)
        currentAmount = MovementHistoryManager.sanitizeStoredAmount(rawAmount)
        val desc = intent.getStringExtra(EXTRA_DESC) ?: "Movimiento"
        val txType = intent.getStringExtra(EXTRA_TX_TYPE) ?: "debit"
        val rawText = intent.getStringExtra(EXTRA_RAW_TEXT) ?: ""
        movementId = intent.getStringExtra(EXTRA_MOVEMENT_ID)
        val rawTs = intent.getLongExtra(EXTRA_TIMESTAMP, 0L)
        captureTimestamp = when {
            rawTs > 0L -> rawTs
            movementId != null -> MovementHistoryManager.getMovementById(this, movementId!!)?.timestamp ?: System.currentTimeMillis()
            else -> System.currentTimeMillis()
        }

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#090d16"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 50, 40, 50)
        }
        scroll.addView(container)

        // Encabezado
        val titleView = TextView(this).apply {
            text = "💳 $desc"
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(titleView)

        // Campo de monto editable siempre disponible para que el usuario pueda rectificar o verificar el valor
        val amountPrompt = TextView(this).apply {
            text = "Valor a registrar ($ COP) - Puedes editarlo si lo deseas:"
            textSize = 13f
            setTextColor(Color.parseColor("#00e5ff"))
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 16, 0, 6)
        }
        container.addView(amountPrompt)

        val amountInput = EditText(this).apply {
            if (currentAmount > 0) {
                setText(String.format(Locale.US, "%.0f", currentAmount))
            } else {
                hint = "Ej: 10000"
            }
            setHintTextColor(Color.parseColor("#64748b"))
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            inputType = InputType.TYPE_CLASS_NUMBER
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#0f172a"))
                setStroke(2, Color.parseColor("#00e5ff"))
            }
            setPadding(30, 20, 30, 20)
        }
        container.addView(amountInput)

        val promptView = TextView(this).apply {
            text = "¿De qué cajita o cuenta sale este dinero en $bank?"
            textSize = 14f
            setTextColor(Color.parseColor("#94a3b8"))
            setPadding(0, 15, 0, 25)
        }
        container.addView(promptView)

        val loadingView = TextView(this).apply {
            text = "Cargando tus cajitas y cuentas..."
            textSize = 14f
            setTextColor(Color.parseColor("#64748b"))
        }
        container.addView(loadingView)

        val optionsLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(optionsLayout)

        setContentView(scroll)

        // Cargar cajitas vía Go Core en hilo secundario
        thread {
            try {
                val pocketsJsonStr = Core.fetchMobilePockets(bank, txType)
                Log.d("PocketSelector", "Respuesta Go Core: $pocketsJsonStr")
                val json = JSONObject(pocketsJsonStr)
                val pocketsArray = json.optJSONArray("pockets")
                val namesArray = json.optJSONArray("pocket_names")

                val displayOptions = mutableListOf<String>()
                val internalNames = mutableListOf<String>()

                if (pocketsArray != null && namesArray != null && pocketsArray.length() > 0) {
                    for (i in 0 until pocketsArray.length()) {
                        displayOptions.add(pocketsArray.getString(i))
                        internalNames.add(namesArray.getString(i))
                    }
                } else {
                    displayOptions.add("⭐ Cuenta Principal")
                    internalNames.add("Principal")
                }

                runOnUiThread {
                    loadingView.visibility = View.GONE
                    populateOptionButtons(
                        container = optionsLayout,
                        bank = bank,
                        desc = desc,
                        txType = txType,
                        rawText = rawText,
                        displayOptions = displayOptions,
                        internalNames = internalNames,
                        getFinalAmount = {
                            val entered = amountInput.text.toString().trim()
                            val parsed = MovementHistoryManager.parseAmount(entered)
                            if (parsed > 0) parsed else currentAmount
                        }
                    )
                }
            } catch (e: Exception) {
                Log.e("PocketSelector", "Error: ${e.message}", e)
                runOnUiThread {
                    loadingView.text = "Error obteniendo cajitas: ${e.message}"
                }
            }
        }
    }

    private fun populateOptionButtons(
        container: LinearLayout,
        bank: String,
        desc: String,
        txType: String,
        rawText: String,
        displayOptions: List<String>,
        internalNames: List<String>,
        getFinalAmount: () -> Double
    ) {
        for (i in displayOptions.indices) {
            val label = displayOptions[i]
            val internalName = internalNames.getOrNull(i) ?: label
            val isCancel = internalName.contains("Cancelar", ignoreCase = true) || internalName.contains("Ignorar", ignoreCase = true)

            val btn = Button(this).apply {
                text = label
                textSize = 14f
                isAllCaps = false
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                setPadding(35, 30, 35, 30)

                val bg = GradientDrawable().apply {
                    cornerRadius = 20f
                    if (isCancel) {
                        setColor(Color.parseColor("#1e1b2e"))
                        setStroke(2, Color.parseColor("#ef4444"))
                    } else if (label.startsWith("⭐")) {
                        setColor(Color.parseColor("#082f49"))
                        setStroke(2, Color.parseColor("#00e5ff"))
                    } else {
                        setColor(Color.parseColor("#0f172a"))
                        setStroke(2, Color.parseColor("#334155"))
                    }
                }
                background = bg

                setTextColor(if (isCancel) Color.parseColor("#f87171") else Color.WHITE)

                val params = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 10, 0, 15)
                }
                layoutParams = params

                setOnClickListener {
                    if (isCancel) {
                        movementId?.let { id ->
                            MovementHistoryManager.discardMovement(this@PocketSelectorActivity, id)
                        }
                        Toast.makeText(this@PocketSelectorActivity, "Gasto descartado", Toast.LENGTH_SHORT).show()
                        finish()
                        return@setOnClickListener
                    }

                    val finalAmount = getFinalAmount()
                    if (finalAmount <= 0) {
                        Toast.makeText(this@PocketSelectorActivity, "Por favor ingresa un monto válido", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }

                    // Paso 2: Transición inmediata a Selección de Rubro Presupuestario
                    showRubroSelectionStep(
                        container = container,
                        bank = bank,
                        selectedAccount = internalName,
                        desc = desc,
                        txType = txType,
                        finalAmount = finalAmount,
                        rawText = rawText
                    )
                }
            }
            container.addView(btn)
        }

        // Botón rápido para Aplazar (Guardar en Pendientes cuando llevas afán)
        val snoozeBtn = Button(this).apply {
            text = "⏳ Aplazar para después (Guardar en Pendientes)"
            textSize = 13f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#fcd34d"))
            background = GradientDrawable().apply {
                cornerRadius = 18f
                setColor(Color.parseColor("#271a05"))
                setStroke(2, Color.parseColor("#f59e0b"))
            }
            setPadding(30, 24, 30, 24)
            setOnClickListener {
                val finalAmount = getFinalAmount()
                movementId?.let { id ->
                    MovementHistoryManager.updateMovementStatus(
                        context = this@PocketSelectorActivity,
                        id = id,
                        newStatus = MovementHistoryManager.STATUS_PENDING,
                        newAmount = if (finalAmount > 0) finalAmount else null
                    )
                }
                Toast.makeText(
                    this@PocketSelectorActivity,
                    "⏳ Movimiento aplazado en Pendientes (conserva su hora original)",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 14, 0, 8)
            }
            layoutParams = params
        }
        container.addView(snoozeBtn)

        // Botón fijo inferior de cerrar
        val closeBtn = Button(this).apply {
            text = "✕ Cerrar sin registrar"
            textSize = 12f
            setTextColor(Color.parseColor("#64748b"))
            setBackgroundColor(Color.TRANSPARENT)
            setOnClickListener { finish() }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 20, 0, 10)
            }
            layoutParams = params
        }
        container.addView(closeBtn)
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // PASO 2: ASIGNACIÓN DE RUBRO PRESUPUESTARIO CON HERENCIA DE LOS 3 PILARES
    // ─────────────────────────────────────────────────────────────────────────────

    private fun showRubroSelectionStep(
        container: LinearLayout,
        bank: String,
        selectedAccount: String,
        desc: String,
        txType: String,
        finalAmount: Double,
        rawText: String
    ) {
        container.removeAllViews()

        // 1. Cabecera Paso 2
        val isCreditIncoming = txType.equals("credit", ignoreCase = true)
        val isCreditCardPurchase = !isCreditIncoming && PocketOverlayManager.isCreditCardAccount(selectedAccount)
        var selectedInstallments = 1
        var selectedWithInterest = false
        val defaultCardRateEA = if (selectedAccount.contains("rappi", ignoreCase = true)) 24.0 else 24.5

        fun computeMonthlyInst(total: Double, n: Int, withInt: Boolean): Long {
            if (n <= 1 || total <= 0.0) return Math.round(total)
            if (!withInt) return Math.round(total / n)
            val mRate = Math.pow(1.0 + defaultCardRateEA / 100.0, 1.0 / 12.0) - 1.0
            if (mRate <= 0.0) return Math.round(total / n)
            return Math.round((total * mRate) / (1.0 - Math.pow(1.0 + mRate, -n.toDouble())))
        }

        val titleView = TextView(this).apply {
            text = if (isCreditIncoming) "📥 ¿De qué es este dinero recibido?" else "🎯 ¿A qué rubro pertenece?"
            textSize = 20f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
        }
        container.addView(titleView)

        // Badge de resumen de cuenta y monto
        val summaryBadge = TextView(this).apply {
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38bdf8"))
            background = GradientDrawable().apply {
                cornerRadius = 12f
                setColor(Color.parseColor("#082f49"))
                setStroke(1, Color.parseColor("#0284c7"))
            }
            setPadding(18, 8, 18, 8)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 10, 0, 8)
            }
            layoutParams = p
        }
        fun refreshActivitySummaryBadge() {
            val formatted = String.format(Locale.US, "%,.0f", finalAmount).replace(",", ".")
            summaryBadge.text = when {
                isCreditIncoming -> "📥 $selectedAccount • +$$formatted COP"
                isCreditCardPurchase && selectedInstallments > 1 -> {
                    val monthly = computeMonthlyInst(finalAmount, selectedInstallments, selectedWithInterest)
                    val monthlyFmt = String.format(Locale.US, "%,.0f", monthly.toDouble()).replace(",", ".")
                    val tag = if (selectedWithInterest) "${defaultCardRateEA}% E.A." else "0% MSI"
                    "💳 $selectedAccount • $$formatted (${selectedInstallments}x $$monthlyFmt/mes $tag)"
                }
                isCreditCardPurchase -> "💳 $selectedAccount • $$formatted COP (1 cuota 0%)"
                else -> "💳 $selectedAccount • $$formatted COP"
            }
        }
        refreshActivitySummaryBadge()
        container.addView(summaryBadge)

        // Selector rápido de cuotas (0% MSI o con interés) para compras con tarjeta de crédito
        if (isCreditCardPurchase) {
            val instHeader = TextView(this).apply {
                text = "⚡ ¿A cuántas cuotas (Meses)?"
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#38bdf8"))
                setPadding(0, 8, 0, 6)
            }
            container.addView(instHeader)

            val hScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 8) }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val chipOptions = listOf(1, 2, 3, 4, 5, 6, 9, 12, 18, 24, 36)
            val chipButtons = mutableListOf<Pair<Int, Button>>()

            val interestRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 12) }
                visibility = View.GONE
            }
            val btnZeroInt = Button(this).apply {
                text = "⚡ 0% Sin Interés (MSI)"
                textSize = 11f
                isAllCaps = false
                setTypeface(null, Typeface.BOLD)
                setPadding(14, 10, 14, 10)
                minimumHeight = 0
                minHeight = 0
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    setMargins(0, 0, 6, 0)
                }
            }
            val btnWithInt = Button(this).apply {
                text = "📈 Con Interés (${defaultCardRateEA}% E.A.)"
                textSize = 11f
                isAllCaps = false
                setTypeface(null, Typeface.BOLD)
                setPadding(14, 10, 14, 10)
                minimumHeight = 0
                minHeight = 0
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            fun styleInterestToggle() {
                interestRow.visibility = if (selectedInstallments > 1) View.VISIBLE else View.GONE
                btnZeroInt.setTextColor(if (!selectedWithInterest) Color.parseColor("#082f49") else Color.parseColor("#94a3b8"))
                btnZeroInt.background = GradientDrawable().apply {
                    cornerRadius = 10f
                    if (!selectedWithInterest) {
                        setColor(Color.parseColor("#38bdf8"))
                        setStroke(1, Color.parseColor("#7dd3fc"))
                    } else {
                        setColor(Color.parseColor("#0f172a"))
                        setStroke(1, Color.parseColor("#334155"))
                    }
                }
                btnWithInt.setTextColor(if (selectedWithInterest) Color.WHITE else Color.parseColor("#94a3b8"))
                btnWithInt.background = GradientDrawable().apply {
                    cornerRadius = 10f
                    if (selectedWithInterest) {
                        setColor(Color.parseColor("#be123c"))
                        setStroke(1, Color.parseColor("#fb7185"))
                    } else {
                        setColor(Color.parseColor("#0f172a"))
                        setStroke(1, Color.parseColor("#334155"))
                    }
                }
            }

            btnZeroInt.setOnClickListener {
                selectedWithInterest = false
                styleInterestToggle()
                refreshActivitySummaryBadge()
            }
            btnWithInt.setOnClickListener {
                selectedWithInterest = true
                styleInterestToggle()
                refreshActivitySummaryBadge()
            }
            interestRow.addView(btnZeroInt)
            interestRow.addView(btnWithInt)

            fun styleChips() {
                for ((count, b) in chipButtons) {
                    val active = (count == selectedInstallments)
                    b.setTextColor(if (active) Color.parseColor("#082f49") else Color.parseColor("#cbd5e1"))
                    b.background = GradientDrawable().apply {
                        cornerRadius = 12f
                        if (active) {
                            setColor(Color.parseColor("#38bdf8"))
                            setStroke(2, Color.parseColor("#7dd3fc"))
                        } else {
                            setColor(Color.parseColor("#0f172a"))
                            setStroke(1, Color.parseColor("#334155"))
                        }
                    }
                }
            }

            for (count in chipOptions) {
                val b = Button(this).apply {
                    text = if (count == 1) "1 cuota" else "$count m"
                    textSize = 12f
                    isAllCaps = false
                    setTypeface(null, Typeface.BOLD)
                    setPadding(18, 10, 18, 10)
                    minimumWidth = 0
                    minWidth = 0
                    minimumHeight = 0
                    minHeight = 0
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 0, 8, 0) }
                    setOnClickListener {
                        selectedInstallments = count
                        if (count == 1) selectedWithInterest = false
                        styleChips()
                        styleInterestToggle()
                        refreshActivitySummaryBadge()
                    }
                }
                chipButtons.add(Pair(count, b))
                row.addView(b)
            }
            styleChips()
            styleInterestToggle()
            hScroll.addView(row)
            container.addView(hScroll)
            container.addView(interestRow)
        }

        // Botón Volver a Selección de Cuentas
        val backBtn = Button(this).apply {
            text = "↩️ Volver a Elegir Cuenta"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#38bdf8"))
            background = GradientDrawable().apply {
                cornerRadius = 12f
                setColor(Color.parseColor("#0c2340"))
                setStroke(1, Color.parseColor("#0284c7"))
            }
            setPadding(20, 10, 20, 10)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, 14)
            }
            layoutParams = p
            setOnClickListener {
                recreate()
            }
        }
        container.addView(backBtn)

        val promptView = TextView(this).apply {
            text = "Selecciona el rubro presupuestario de Kpital:"
            textSize = 13f
            setTextColor(Color.parseColor("#94a3b8"))
            setPadding(0, 0, 0, 15)
        }
        container.addView(promptView)

        val loadingRubros = TextView(this).apply {
            text = "Cargando tus rubros en vivo..."
            textSize = 12f
            setTextColor(Color.parseColor("#64748b"))
            setPadding(0, 10, 0, 15)
        }
        container.addView(loadingRubros)

        val rubrosLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        container.addView(rubrosLayout)

        // Cargar rubros dinámicamente desde el backend o fallback inteligente
        thread {
            var wealthList = mutableListOf<Triple<String, String, String>>() // id, name, icon
            var needsList = mutableListOf<Triple<String, String, String>>()
            var wantsList = mutableListOf<Triple<String, String, String>>()
            var debtsList = mutableListOf<MobileDebtOption>()
            var cardsList = mutableListOf<Triple<String, String, String>>()

            try {
                val respStr = Core.fetchMobileBudgetItems()
                val json = JSONObject(respStr)
                if (json.optBoolean("success", false)) {
                    val wArr = json.optJSONArray("wealth") ?: JSONArray()
                    for (i in 0 until wArr.length()) {
                        val o = wArr.getJSONObject(i)
                        wealthList.add(Triple(o.optString("id"), o.optString("name"), o.optString("icon", "🛡️")))
                    }
                    val nArr = json.optJSONArray("needs") ?: JSONArray()
                    for (i in 0 until nArr.length()) {
                        val o = nArr.getJSONObject(i)
                        needsList.add(Triple(o.optString("id"), o.optString("name"), o.optString("icon", "💡")))
                    }
                    val waArr = json.optJSONArray("wants") ?: JSONArray()
                    for (i in 0 until waArr.length()) {
                        val o = waArr.getJSONObject(i)
                        wantsList.add(Triple(o.optString("id"), o.optString("name"), o.optString("icon", "🍷")))
                    }
                    val dArr = json.optJSONArray("debts") ?: JSONArray()
                    for (i in 0 until dArr.length()) {
                        val o = dArr.getJSONObject(i)
                        val rawId = o.optString("id")
                        val dId = o.optString("debtId", rawId.removePrefix("debt_pay:"))
                        val label = o.optString("name")
                        val debtor = o.optString("debtor", label.split("•").firstOrNull()?.trim() ?: "Deudor")
                        debtsList.add(
                            MobileDebtOption(
                                id = rawId,
                                debtId = dId,
                                debtor = debtor,
                                label = label,
                                icon = o.optString("icon", "🤝"),
                                remainingAmount = o.optDouble("remainingAmount", 0.0)
                            )
                        )
                    }
                    val cArr = json.optJSONArray("cards") ?: JSONArray()
                    for (i in 0 until cArr.length()) {
                        val o = cArr.getJSONObject(i)
                        cardsList.add(Triple(o.optString("id"), o.optString("name"), o.optString("icon", "💳")))
                    }
                }
            } catch (e: Exception) {
                Log.w("PocketSelector", "Error fetch budget items: ${e.message}")
            }

            if (cardsList.isEmpty()) {
                cardsList = mutableListOf(
                    Triple("card_pay:cc_rappi", "RappiCard Visa (MSI)", "🧡"),
                    Triple("card_pay:cc_nu", "Tarjeta Nu Mastercard", "💜")
                )
            }

            // Fallback canónico sincronizado con los IDs reales de cf_budget_envelopes en Supabase
            if (wealthList.isEmpty() && needsList.isEmpty() && wantsList.isEmpty()) {
                wealthList = mutableListOf(
                    Triple("wealth_emergency", "Fondo de Emergencia (6 Meses)", "🛡️"),
                    Triple("wealth_high_yield", "Ahorro Alto Rendimiento (Nu / Plenti / CDTs)", "🏛️"),
                    Triple("wealth_impresora", "Meta Impresora 3D", "🖨️"),
                    Triple("wealth_tech_etf", "Portafolio Renta Variable", "🚀"),
                    Triple("wealth_travel_goal", "Meta Viaje / Estudio", "✈️")
                )
                needsList = mutableListOf(
                    Triple("need_groceries", "Alimentación & Supermercado", "🛒"),
                    Triple("need_utilities", "Servicios Públicos, Luz & Fibra Óptica", "💡"),
                    Triple("need_health_transport", "Salud, EPS & Transporte", "🎯"),
                    Triple("need_housing", "Arriendo / Vivienda & Admin", "🏠")
                )
                wantsList = mutableListOf(
                    Triple("want_gastos_hormiga", "Gastos Hormiga", "🐜"),
                    Triple("want_dining", "Restaurantes, Cafés & Salidas", "🍷"),
                    Triple("want_leisure", "Ocio, Hobbies & Compras", "🎮"),
                    Triple("want_subs", "Suscripciones (Netflix, Spotify, Gym)", "📺")
                )
            } else if (wantsList.none { it.first == "want_gastos_hormiga" || it.second.contains("Hormiga", ignoreCase = true) }) {
                wantsList.add(0, Triple("want_gastos_hormiga", "Gastos Hormiga", "🐜"))
            }

            runOnUiThread {
                loadingRubros.visibility = View.GONE
                val submitHelper: (String, String, String) -> Unit = { rId, rName, rPillar ->
                    val effectiveAccount = if (isCreditCardPurchase && selectedInstallments > 1) {
                        if (selectedWithInterest) {
                            "$selectedAccount ($selectedInstallments cuotas con interés ${defaultCardRateEA}% E.A.)"
                        } else {
                            "$selectedAccount ($selectedInstallments cuotas 0% MSI)"
                        }
                    } else {
                        selectedAccount
                    }
                    submitFinalTransaction(
                        bank = bank,
                        account = effectiveAccount,
                        desc = desc,
                        txType = txType,
                        finalAmount = finalAmount,
                        rawText = rawText,
                        budgetItemId = rId,
                        budgetItemName = rName,
                        budgetItemType = rPillar
                    )
                }
                renderRubroSections(
                    rubrosLayout = rubrosLayout,
                    txType = txType,
                    finalAmount = finalAmount,
                    wealthList = wealthList,
                    needsList = needsList,
                    wantsList = wantsList,
                    debtsList = debtsList,
                    cardsList = cardsList,
                    onDebtOverpayment = { chosenDebt ->
                        showDebtOverpaymentDialog(
                            chosenDebt = chosenDebt,
                            allDebts = debtsList,
                            finalAmount = finalAmount,
                            onConfirmSubmit = submitHelper
                        )
                    },
                    onRubroSelected = submitHelper
                )
            }
        }
    }

    private fun showDebtOverpaymentDialog(
        chosenDebt: MobileDebtOption,
        allDebts: List<MobileDebtOption>,
        finalAmount: Double,
        onConfirmSubmit: (String, String, String) -> Unit
    ) {
        fun fmt(v: Double): String = "$" + String.format(Locale.US, "%,.0f", v).replace(",", ".")

        fun submitMulti(allocs: List<Pair<MobileDebtOption, Double>>) {
            val spec = allocs.joinToString(",") { "${it.first.debtId}=${Math.round(it.second)}" }
            val totalAlloc = allocs.sumOf { it.second }
            val excess = Math.max(0.0, finalAmount - totalAlloc)
            val distinctDebtors = allocs.map { it.first.debtor }.distinct().joinToString(", ")
            val excessTag = if (excess >= 1.0) " + ${fmt(excess)} excedente" else ""
            val label = "💸 Deudas Pagadas • $distinctDebtors (${allocs.size} saldadas$excessTag)"
            onConfirmSubmit("debt_pay_multi:$spec", label, "income")
        }

        val allocs = mutableListOf(Pair(chosenDebt, Math.min(finalAmount, chosenDebt.remainingAmount)))

        fun promptNext() {
            val allocatedIds = allocs.map { it.first.debtId }.toSet()
            val totalAlloc = allocs.sumOf { it.second }
            val remainingExcess = Math.max(0.0, finalAmount - totalAlloc)
            val remainingDebts = allDebts.filter { it.debtId !in allocatedIds && it.remainingAmount > 0.0 }
            val sameDebtorOthers = remainingDebts.filter {
                it.debtor.equals(chosenDebt.debtor, ignoreCase = true) ||
                    it.debtor.contains(chosenDebt.debtor, ignoreCase = true) ||
                    chosenDebt.debtor.contains(it.debtor, ignoreCase = true)
            }

            val options = mutableListOf<String>()
            val actions = mutableListOf<() -> Unit>()

            if (sameDebtorOthers.isNotEmpty() && remainingExcess >= 1.0) {
                val cascade = allocs.toMutableList()
                var rem = remainingExcess
                for (d in sameDebtorOthers) {
                    if (rem <= 0.0) break
                    val take = Math.min(rem, d.remainingAmount)
                    if (take > 0.0) {
                        cascade.add(Pair(d, take))
                        rem -= take
                    }
                }
                val cTotal = cascade.sumOf { it.second }
                val cExcess = Math.max(0.0, finalAmount - cTotal)
                val extraTag = if (cExcess >= 1.0) " (+${fmt(cExcess)} sobrante)" else ""
                options.add("⚡ Saldar TODAS las deudas de ${chosenDebt.debtor} (${cascade.size} • ${fmt(cTotal)}$extraTag)")
                actions.add { submitMulti(cascade) }
            }

            if (remainingDebts.isNotEmpty() && remainingExcess >= 1.0) {
                options.add("🎯 Elegir otra deuda para el sobrante (${fmt(remainingExcess)})")
                actions.add {
                    val labels = remainingDebts.map { d ->
                        val alloc = Math.min(remainingExcess, d.remainingAmount)
                        "${d.icon} ${d.label} (aplicar ${fmt(alloc)})"
                    }.toTypedArray()
                    AlertDialog.Builder(this)
                        .setTitle("Sobrante: ${fmt(remainingExcess)}")
                        .setItems(labels) { _, idx ->
                            val picked = remainingDebts[idx]
                            val take = Math.min(remainingExcess, picked.remainingAmount)
                            allocs.add(Pair(picked, take))
                            val newExcess = finalAmount - allocs.sumOf { it.second }
                            val moreExist = allDebts.any { d -> allocs.none { it.first.debtId == d.debtId } && d.remainingAmount > 0.0 }
                            if (newExcess < 1.0 || !moreExist) {
                                submitMulti(allocs)
                            } else {
                                promptNext()
                            }
                        }
                        .setNegativeButton("Volver") { _, _ -> promptNext() }
                        .show()
                }
            }

            val optOnlyLabel = if (allocs.size == 1) {
                "✅ Solo aplicar a esta deuda de ${chosenDebt.debtor} (no tocar otras)"
            } else {
                "✅ Confirmar solo estas ${allocs.size} deudas (sobran ${fmt(remainingExcess)})"
            }
            options.add(optOnlyLabel)
            actions.add {
                if (allocs.size == 1) {
                    onConfirmSubmit(chosenDebt.id, "💸 Deudas Pagadas • ${chosenDebt.debtor}", "income")
                } else {
                    submitMulti(allocs)
                }
            }

            AlertDialog.Builder(this)
                .setTitle("⚠️ El pago (${fmt(finalAmount)}) supera la deuda")
                .setItems(options.toTypedArray()) { _, idx -> actions[idx]() }
                .setNegativeButton("Cancelar", null)
                .show()
        }

        promptNext()
    }

    private fun renderRubroSections(
        rubrosLayout: LinearLayout,
        txType: String,
        finalAmount: Double,
        wealthList: List<Triple<String, String, String>>,
        needsList: List<Triple<String, String, String>>,
        wantsList: List<Triple<String, String, String>>,
        debtsList: List<MobileDebtOption> = emptyList(),
        cardsList: List<Triple<String, String, String>> = emptyList(),
        onDebtOverpayment: ((MobileDebtOption) -> Unit)? = null,
        onRubroSelected: (String, String, String) -> Unit
    ) {
        val isCreditIncoming = txType.equals("credit", ignoreCase = true)
        if (isCreditIncoming) {
            if (debtsList.isNotEmpty()) {
                addPillarHeader(rubrosLayout, "🤝 ¿A cuál préstamo o deuda abona? (Descuenta saldo en 1 toque)", "#f59e0b", "#271a05")
                for (d in debtsList) {
                    addRubroButton(rubrosLayout, d.label, d.icon, "#f59e0b", "#271a05") {
                        if (d.remainingAmount > 0.0 && finalAmount > d.remainingAmount + 0.5 && onDebtOverpayment != null) {
                            onDebtOverpayment(d)
                        } else {
                            onRubroSelected(d.id, "💸 Deudas Pagadas • ${d.debtor}", "income")
                        }
                    }
                }
            }

            if (cardsList.isNotEmpty()) {
                addPillarHeader(rubrosLayout, "💳 ¿Es un Pago / Abono a tu Tarjeta? (Libera cupo)", "#ec4899", "#3b0724")
                for (c in cardsList) {
                    val cardTitle = c.second.split("•").firstOrNull()?.trim() ?: c.second
                    addRubroButton(rubrosLayout, "Pagar ${c.second}", c.third, "#ec4899", "#3b0724") {
                        onRubroSelected(c.first, "💳 Pago $cardTitle", "card_payment")
                    }
                }
            }

            addPillarHeader(rubrosLayout, "💸 Cobro General (Sin deuda específica)", "#10b981", "#052e16")
            addRubroButton(rubrosLayout, "Deudas Pagadas (Asignar deuda después en Web)", "💸", "#10b981", "#052e16") {
                onRubroSelected("debt_collection", "💸 Deudas Pagadas (Cobro de Préstamo)", "income")
            }

            addPillarHeader(rubrosLayout, "📥 Otros Ingresos o Transferencias", "#0ea5e9", "#082f49")
            addRubroButton(rubrosLayout, "Salario / Nómina / Quincena", "💼", "#0ea5e9", "#082f49") {
                onRubroSelected("income_salary", "💼 Salario / Nómina", "income")
            }
            addRubroButton(rubrosLayout, "Ingreso Extra / Venta / Rendimientos", "📈", "#38bdf8", "#082f49") {
                onRubroSelected("income_extra", "📈 Ingreso Extra / Venta", "income")
            }
            addRubroButton(rubrosLayout, "Transferencia entre mis Cuentas", "🔄", "#c084fc", "#2e1065") {
                onRubroSelected("internal_transfer", "🔄 Transferencia Propia", "transfer")
            }

            val skipIncomeBtn = Button(this).apply {
                text = "⚡ Registrar Rápido en Deudas Pagadas"
                textSize = 12f
                isAllCaps = false
                setTextColor(Color.parseColor("#6ee7b7"))
                background = GradientDrawable().apply {
                    cornerRadius = 14f
                    setColor(Color.parseColor("#052e16"))
                    setStroke(1, Color.parseColor("#10b981"))
                }
                setPadding(24, 18, 24, 18)
                val p = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 12, 0, 10)
                }
                layoutParams = p
                setOnClickListener {
                    onRubroSelected("debt_collection", "💸 Deudas Pagadas (Cobro de Préstamo)", "income")
                }
            }
            rubrosLayout.addView(skipIncomeBtn)
            return
        }

        // ── 0. CLASIFICACIÓN RÁPIDA (1 TOQUE: GASTOS HORMIGA & PRÉSTAMOS) ──
        addPillarHeader(rubrosLayout, "⚡ Clasificación Rápida (1 Toque)", "#f59e0b", "#271a05")
        addRubroButton(rubrosLayout, "Gastos Hormiga (Sin rubro fijo)", "🐜", "#f59e0b", "#271a05") {
            onRubroSelected("want_gastos_hormiga", "Gastos Hormiga", "wants")
        }
        addRubroButton(rubrosLayout, "Préstamo (Por Cobrar / Retornable)", "🤝", "#f59e0b", "#271a05") {
            onRubroSelected("loan_receivable", "Préstamos (Por Cobrar)", "receivable")
        }

        // ── 0b. PAGO / ABONO A TARJETA DE CRÉDITO (LIBERA CUPO SIN DUPLICAR GASTO) ──
        if (cardsList.isNotEmpty()) {
            addPillarHeader(rubrosLayout, "💳 Pago / Abono a Tarjeta de Crédito (Libera cupo)", "#ec4899", "#3b0724")
            for (c in cardsList) {
                val cardTitle = c.second.split("•").firstOrNull()?.trim() ?: c.second
                addRubroButton(rubrosLayout, "Pagar ${c.second}", c.third, "#ec4899", "#3b0724") {
                    onRubroSelected(c.first, "💳 Pago $cardTitle", "card_payment")
                }
            }
        }

        // ── 1. RAMA PATRIMONIO & AHORRO (VERDES / ESMERALDA) ──
        if (wealthList.isNotEmpty()) {
            addPillarHeader(rubrosLayout, "🟢 Patrimonio & Ahorro", "#10b981", "#052e16")
            for (w in wealthList) {
                addRubroButton(rubrosLayout, w.second, w.third, "#10b981", "#052e16") {
                    onRubroSelected(w.first, w.second, "wealth")
                }
            }
        }

        // ── 2. RAMA GASTOS FIJOS & NECESIDADES (AZULES / CELESTE) ──
        if (needsList.isNotEmpty()) {
            addPillarHeader(rubrosLayout, "🔵 Necesidades Básicas (Needs)", "#0ea5e9", "#082f49")
            for (n in needsList) {
                addRubroButton(rubrosLayout, n.second, n.third, "#0ea5e9", "#082f49") {
                    onRubroSelected(n.first, n.second, "needs")
                }
            }
        }

        // ── 3. RAMA ESTILO DE VIDA & DESEOS (PÚRPURAS / FUCSIA) ──
        if (wantsList.isNotEmpty()) {
            addPillarHeader(rubrosLayout, "🟣 Estilo de Vida (Wants)", "#c084fc", "#2e1065")
            for (wa in wantsList) {
                addRubroButton(rubrosLayout, wa.second, wa.third, "#c084fc", "#2e1065") {
                    onRubroSelected(wa.first, wa.second, "wants")
                }
            }
        }

        // Separador
        val sep = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                setMargins(0, 20, 0, 15)
            }
            setBackgroundColor(Color.parseColor("#1e293b"))
        }
        rubrosLayout.addView(sep)

        // Botón ➕ Crear Nuevo Rubro...
        val addCustomBtn = Button(this).apply {
            text = "➕ Crear Nuevo Rubro..."
            textSize = 13f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 16f
                setColor(Color.parseColor("#1e293b"))
                setStroke(1, Color.parseColor("#00e5ff"))
            }
            setPadding(30, 24, 30, 24)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 8, 0, 12)
            }
            layoutParams = p
            setOnClickListener {
                showCreateRubroDialog(onRubroSelected)
            }
        }
        rubrosLayout.addView(addCustomBtn)

        // Botón ⚡ Omitir Rubro (Asignar luego)
        val skipBtn = Button(this).apply {
            text = "⚡ Omitir Rubro (Asignar más tarde)"
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.parseColor("#94a3b8"))
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#0e1526"))
                setStroke(1, Color.parseColor("#1e293b"))
            }
            setPadding(24, 18, 24, 18)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 10)
            }
            layoutParams = p
            setOnClickListener {
                onRubroSelected("", "", "")
            }
        }
        rubrosLayout.addView(skipBtn)

        // Botón ⏳ Aplazar Movimiento (Queda en Pendientes sin enviar todavía)
        val snoozeStep2Btn = Button(this).apply {
            text = "⏳ Aplazar para después (Guardar en Pendientes)"
            textSize = 12f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#fcd34d"))
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#271a05"))
                setStroke(1, Color.parseColor("#f59e0b"))
            }
            setPadding(24, 18, 24, 18)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 12)
            }
            layoutParams = p
            setOnClickListener {
                Toast.makeText(
                    this@PocketSelectorActivity,
                    "⏳ Movimiento aplazado en Pendientes (conserva su hora original)",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
            }
        }
        rubrosLayout.addView(snoozeStep2Btn)
    }

    private fun addPillarHeader(layout: LinearLayout, title: String, textColor: String, bgColor: String) {
        val h = TextView(this).apply {
            text = title
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textColor))
            background = GradientDrawable().apply {
                cornerRadius = 10f
                setColor(Color.parseColor(bgColor))
                setStroke(1, Color.parseColor(textColor))
            }
            setPadding(18, 6, 18, 6)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 16, 0, 10)
            }
            layoutParams = p
        }
        layout.addView(h)
    }

    private fun addRubroButton(
        layout: LinearLayout,
        name: String,
        icon: String,
        accentColor: String,
        bgColor: String,
        onClick: () -> Unit
    ) {
        val btn = Button(this).apply {
            text = "$icon $name"
            textSize = 13f
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 16f
                setColor(Color.parseColor("#0c111e"))
                setStroke(1, Color.parseColor(accentColor))
            }
            setPadding(30, 22, 30, 22)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 6, 0, 6)
            }
            layoutParams = p
            setOnClickListener {
                isEnabled = false
                onClick()
            }
        }
        layout.addView(btn)
    }

    private fun showCreateRubroDialog(onRubroSelected: (String, String, String) -> Unit) {
        val dialogView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 30, 40, 20)
        }

        val namePrompt = TextView(this).apply {
            text = "Nombre del nuevo rubro:"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 0, 0, 8)
        }
        dialogView.addView(namePrompt)

        val inputName = EditText(this).apply {
            hint = "Ej: Gimnasio, Veterinaria, Curso..."
            setHintTextColor(Color.parseColor("#64748b"))
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#0f172a"))
            setPadding(20, 16, 20, 16)
        }
        dialogView.addView(inputName)

        val pillarPrompt = TextView(this).apply {
            text = "Selecciona el pilar principal:"
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            setPadding(0, 16, 0, 8)
        }
        dialogView.addView(pillarPrompt)

        val spinnerPillar = Spinner(this)
        val pillars = arrayOf(
            "🔵 Necesidades Básicas (Needs)",
            "🟣 Estilo de Vida (Wants)",
            "🟢 Patrimonio & Ahorro (Wealth)"
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, pillars)
        spinnerPillar.adapter = adapter
        dialogView.addView(spinnerPillar)

        AlertDialog.Builder(this)
            .setTitle("Crear Nuevo Rubro")
            .setView(dialogView)
            .setPositiveButton("Guardar y Asignar") { _, _ ->
                val enteredName = inputName.text.toString().trim()
                if (enteredName.isNotBlank()) {
                    val selIdx = spinnerPillar.selectedItemPosition
                    val pillarType = when (selIdx) {
                        0 -> "needs"
                        1 -> "wants"
                        else -> "wealth"
                    }
                    val customId = "custom_${System.currentTimeMillis()}"
                    onRubroSelected(customId, enteredName, pillarType)
                } else {
                    Toast.makeText(this, "Ingresa un nombre válido", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun submitFinalTransaction(
        bank: String,
        account: String,
        desc: String,
        txType: String,
        finalAmount: Double,
        rawText: String,
        budgetItemId: String,
        budgetItemName: String,
        budgetItemType: String
    ) {
        Toast.makeText(this, "Registrando en Kpital...", Toast.LENGTH_SHORT).show()

        thread {
            try {
                val effectiveTs = if (captureTimestamp > 0L) {
                    captureTimestamp
                } else {
                    movementId?.let { MovementHistoryManager.getMovementById(this@PocketSelectorActivity, it)?.timestamp } ?: System.currentTimeMillis()
                }
                val respStr = Core.sendTransactionWithTimestampToBackend(
                    bank,
                    account,
                    desc,
                    txType,
                    finalAmount,
                    rawText,
                    budgetItemId,
                    budgetItemName,
                    budgetItemType,
                    effectiveTs
                )
                val result = JSONObject(respStr)
                val success = result.optBoolean("success", false)
                val msg = result.optString("message", "Movimiento registrado con éxito")

                runOnUiThread {
                    if (success) {
                        val mId = movementId
                        if (mId != null) {
                            val pocketDisplay = if (budgetItemName.isNotBlank()) "$account ➔ $budgetItemName" else account
                            MovementHistoryManager.updateMovementStatus(
                                context = this@PocketSelectorActivity,
                                id = mId,
                                newStatus = MovementHistoryManager.STATUS_COMPLETED,
                                pocketName = pocketDisplay,
                                newAmount = finalAmount
                            )
                        }
                        val finalMsg = if (budgetItemName.isNotBlank()) "✅ Asignado a $budgetItemName ($account)" else "✅ $msg"
                        Toast.makeText(this@PocketSelectorActivity, finalMsg, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(this@PocketSelectorActivity, "⚠️ $msg", Toast.LENGTH_LONG).show()
                    }
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this@PocketSelectorActivity, "Error: ${e.message}", Toast.LENGTH_SHORT).show()
                    finish()
                }
            }
        }
    }
}
