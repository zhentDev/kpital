package homes.zhent.kpital

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import core.Core
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.concurrent.thread

data class MobileDebtOption(
    val id: String,
    val debtId: String,
    val debtor: String,
    val label: String,
    val icon: String,
    val remainingAmount: Double
)

/**
 * PocketOverlayManager:
 * Administra el diálogo flotante directo usando el WindowManager de Android (TYPE_APPLICATION_OVERLAY).
 * Estructurado con cabecera fija, scroll único central sin anidaciones conflictivas y pie de botones fijo
 * para garantizar que todos los rubros, botones y acciones sean 100% visibles y accesibles en cualquier pantalla.
 */
object PocketOverlayManager {

    private const val TAG = "PocketOverlay"
    private var currentOverlayView: View? = null
    private var currentMovementId: String? = null
    private var windowManager: WindowManager? = null

    fun show(
        context: Context,
        bank: String,
        initialAmount: Double,
        desc: String,
        txType: String,
        rawText: String,
        movementId: String? = null,
        timestampMs: Long = 0L
    ) {
        val appContext = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())

        mainHandler.post {
            try {
                if (currentOverlayView != null && movementId != null && currentMovementId == movementId) {
                    Log.d(TAG, "Overlay ya visible para movementId=$movementId, omitiendo duplicado.")
                    return@post
                }
                dismiss() // Cerrar anterior si hubiera
                currentMovementId = movementId

                windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager

                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                            WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.CENTER
                }

                val screenHeight = appContext.resources.displayMetrics.heightPixels
                val screenWidth = appContext.resources.displayMetrics.widthPixels
                val sanitizedInitial = MovementHistoryManager.sanitizeStoredAmount(initialAmount)

                // Contenedor semitransparente que cubre el fondo (click afuera para cerrar)
                val backdrop = FrameLayout(appContext).apply {
                    setBackgroundColor(Color.parseColor("#B3000000"))
                }

                // Tarjeta central flotante con tamaño acotado
                val cardLayout = LinearLayout(appContext).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(40, 36, 40, 36)
                    background = GradientDrawable().apply {
                        cornerRadius = 32f
                        setColor(Color.parseColor("#0e1526"))
                        setStroke(2, Color.parseColor("#1e293b"))
                    }
                }

                val cardParams = FrameLayout.LayoutParams(
                    (screenWidth * 0.92).toInt(),
                    FrameLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    gravity = Gravity.CENTER
                }
                backdrop.addView(cardLayout, cardParams)

                // ─────────────────────────────────────────────────────────────
                // 1. CABECERA FIJA SUPERIOR
                // ─────────────────────────────────────────────────────────────
                val headerLayout = LinearLayout(appContext).apply {
                    orientation = LinearLayout.VERTICAL
                }
                cardLayout.addView(headerLayout)

                val titleView = TextView(appContext).apply {
                    text = "💳 $desc"
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    setTypeface(null, Typeface.BOLD)
                }
                headerLayout.addView(titleView)

                val amountPrompt = TextView(appContext).apply {
                    text = "Valor a registrar ($ COP) - Puedes editarlo:"
                    textSize = 12f
                    setTextColor(Color.parseColor("#00e5ff"))
                    setTypeface(null, Typeface.BOLD)
                    setPadding(0, 10, 0, 4)
                }
                headerLayout.addView(amountPrompt)

                val amountInput = EditText(appContext).apply {
                    if (sanitizedInitial > 0) {
                        setText(String.format(Locale.US, "%.0f", sanitizedInitial))
                    } else {
                        hint = "Ej: 10000"
                    }
                    setHintTextColor(Color.parseColor("#475569"))
                    setTextColor(Color.WHITE)
                    textSize = 20f
                    setTypeface(null, Typeface.BOLD)
                    inputType = InputType.TYPE_CLASS_NUMBER
                    background = GradientDrawable().apply {
                        cornerRadius = 14f
                        setColor(Color.parseColor("#090d16"))
                        setStroke(2, Color.parseColor("#00e5ff"))
                    }
                    setPadding(26, 16, 26, 16)
                }
                headerLayout.addView(amountInput)

                // Badge de resumen que se muestra en el Paso 2
                val summaryBadge = TextView(appContext).apply {
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#38bdf8"))
                    background = GradientDrawable().apply {
                        cornerRadius = 10f
                        setColor(Color.parseColor("#082f49"))
                        setStroke(1, Color.parseColor("#0284c7"))
                    }
                    setPadding(14, 6, 14, 6)
                    val p = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 8, 0, 6)
                    }
                    layoutParams = p
                    visibility = View.GONE
                }
                headerLayout.addView(summaryBadge)

                val subTitleView = TextView(appContext).apply {
                    text = if (txType == "credit") {
                        "¿A qué cajita o cuenta entra este dinero en $bank?"
                    } else {
                        "¿De qué cajita o cuenta sale este dinero en $bank?"
                    }
                    textSize = 12f
                    setTextColor(Color.parseColor("#cbd5e1"))
                    setPadding(0, 10, 0, 10)
                }
                headerLayout.addView(subTitleView)

                // ─────────────────────────────────────────────────────────────
                // 2. CUERPO CON SCROLLVIEW ÚNICO (Sin ScrollViews anidados)
                // ─────────────────────────────────────────────────────────────
                val scrollMaxHeight = (screenHeight * 0.44).toInt()
                val bodyScroll = ScrollView(appContext).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        scrollMaxHeight
                    )
                }
                val bodyContentLayout = LinearLayout(appContext).apply {
                    orientation = LinearLayout.VERTICAL
                }
                bodyScroll.addView(bodyContentLayout)
                cardLayout.addView(bodyScroll)

                // ─────────────────────────────────────────────────────────────
                // 3. PIE DE BOTONES FIJO INFERIOR (Nunca se oculta ni sale de pantalla)
                // ─────────────────────────────────────────────────────────────
                val footerLayout = LinearLayout(appContext).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    setPadding(0, 14, 0, 0)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }
                cardLayout.addView(footerLayout)

                val backBtn = Button(appContext).apply {
                    text = "↩️ Volver"
                    textSize = 12f
                    isAllCaps = false
                    setTextColor(Color.parseColor("#38bdf8"))
                    background = GradientDrawable().apply {
                        cornerRadius = 14f
                        setColor(Color.parseColor("#0c2340"))
                        setStroke(1, Color.parseColor("#0284c7"))
                    }
                    setPadding(18, 10, 18, 10)
                    val p = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 0, 10, 0)
                    }
                    layoutParams = p
                    visibility = View.GONE
                }
                footerLayout.addView(backBtn)

                val snoozeBtn = Button(appContext).apply {
                    text = "⏳ Aplazar"
                    textSize = 12f
                    isAllCaps = false
                    setTextColor(Color.parseColor("#fcd34d"))
                    background = GradientDrawable().apply {
                        cornerRadius = 14f
                        setColor(Color.parseColor("#271a05"))
                        setStroke(1, Color.parseColor("#f59e0b"))
                    }
                    setPadding(18, 10, 18, 10)
                    val p = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        setMargins(0, 0, 10, 0)
                    }
                    layoutParams = p
                    setOnClickListener {
                        val entered = amountInput.text.toString().trim()
                        val parsed = MovementHistoryManager.parseAmount(entered)
                        val finalAmount = if (parsed > 0) parsed else sanitizedInitial
                        if (movementId != null) {
                            MovementHistoryManager.updateMovementStatus(
                                context = appContext,
                                id = movementId,
                                newStatus = MovementHistoryManager.STATUS_PENDING,
                                newAmount = if (finalAmount > 0) finalAmount else null
                            )
                        }
                        Toast.makeText(
                            appContext,
                            "⏳ Movimiento aplazado en Pendientes (conserva su hora original)",
                            Toast.LENGTH_SHORT
                        ).show()
                        dismiss()
                    }
                }
                footerLayout.addView(snoozeBtn)

                val dismissBtn = Button(appContext).apply {
                    text = "✕ Descartar"
                    textSize = 12f
                    isAllCaps = false
                    setTextColor(Color.parseColor("#f87171"))
                    background = GradientDrawable().apply {
                        cornerRadius = 14f
                        setColor(Color.parseColor("#1e1b2e"))
                        setStroke(1, Color.parseColor("#ef4444"))
                    }
                    setPadding(20, 10, 20, 10)
                    setOnClickListener {
                        if (movementId != null) {
                            MovementHistoryManager.discardMovement(appContext, movementId)
                        }
                        dismiss()
                    }
                }
                footerLayout.addView(dismissBtn)

                // Cache de opciones para volver atrás
                var cachedDisplayOptions = listOf<String>()
                var cachedInternalNames = listOf<String>()

                // Función para mostrar el Paso 1 (Selección de Cuentas / Cajitas)
                fun showStep1() {
                    titleView.text = "💳 $desc"
                    amountPrompt.visibility = View.VISIBLE
                    amountInput.visibility = View.VISIBLE
                    summaryBadge.visibility = View.GONE
                    subTitleView.text = if (txType == "credit") {
                        "¿A qué cajita o cuenta entra este dinero en $bank?"
                    } else {
                        "¿De qué cajita o cuenta sale este dinero en $bank?"
                    }
                    backBtn.visibility = View.GONE

                    bodyContentLayout.removeAllViews()

                    if (cachedDisplayOptions.isEmpty()) {
                        val loadingView = TextView(appContext).apply {
                            text = "Cargando cajitas y cuentas..."
                            textSize = 13f
                            setTextColor(Color.parseColor("#94a3b8"))
                            setPadding(0, 20, 0, 20)
                        }
                        bodyContentLayout.addView(loadingView)

                        thread {
                            try {
                                val pocketsJsonStr = Core.fetchMobilePockets(bank, txType)
                                val obj = JSONObject(pocketsJsonStr)
                                val pocketsArray = obj.optJSONArray("pockets")
                                val namesArray = obj.optJSONArray("pocket_names")

                                val displayOpts = mutableListOf<String>()
                                val internalNms = mutableListOf<String>()

                                if (pocketsArray != null && namesArray != null && pocketsArray.length() > 0) {
                                    for (i in 0 until pocketsArray.length()) {
                                        displayOpts.add(pocketsArray.getString(i))
                                        internalNms.add(namesArray.getString(i))
                                    }
                                } else {
                                    displayOpts.add("⭐ Cuenta Principal")
                                    internalNms.add("Principal")
                                }

                                cachedDisplayOptions = displayOpts
                                cachedInternalNames = internalNms

                                mainHandler.post {
                                    showStep1()
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Error cargando cajitas: ${e.message}", e)
                                mainHandler.post {
                                    loadingView.text = "Error: ${e.message}"
                                }
                            }
                        }
                    } else {
                        for (i in cachedDisplayOptions.indices) {
                            val label = cachedDisplayOptions[i]
                            val internalName = cachedInternalNames.getOrNull(i) ?: label

                            val btn = Button(appContext).apply {
                                text = label
                                textSize = 13f
                                isAllCaps = false
                                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                                setPadding(30, 22, 30, 22)

                                background = GradientDrawable().apply {
                                    cornerRadius = 16f
                                    if (label.startsWith("⭐")) {
                                        setColor(Color.parseColor("#082f49"))
                                        setStroke(2, Color.parseColor("#00e5ff"))
                                    } else {
                                        setColor(Color.parseColor("#111827"))
                                        setStroke(1, Color.parseColor("#334155"))
                                    }
                                }
                                setTextColor(Color.WHITE)

                                val p = LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.MATCH_PARENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT
                                ).apply {
                                    setMargins(0, 6, 0, 6)
                                }
                                layoutParams = p

                                setOnClickListener {
                                    val entered = amountInput.text.toString().trim()
                                    val parsed = MovementHistoryManager.parseAmount(entered)
                                    val finalAmount = if (parsed > 0) parsed else sanitizedInitial

                                    if (finalAmount <= 0) {
                                        Toast.makeText(appContext, "Por favor ingresa un monto válido", Toast.LENGTH_SHORT).show()
                                        return@setOnClickListener
                                    }

                                    // Avanzar al Paso 2
                                    showOverlayRubroStep(
                                        appContext = appContext,
                                        titleView = titleView,
                                        amountPrompt = amountPrompt,
                                        amountInput = amountInput,
                                        summaryBadge = summaryBadge,
                                        subTitleView = subTitleView,
                                        bodyContentLayout = bodyContentLayout,
                                        backBtn = backBtn,
                                        bank = bank,
                                        selectedAccount = internalName,
                                        desc = desc,
                                        txType = txType,
                                        finalAmount = finalAmount,
                                        rawText = rawText,
                                        movementId = movementId,
                                        timestampMs = timestampMs,
                                        onBackRequested = { showStep1() }
                                    )
                                }
                            }
                            bodyContentLayout.addView(btn)
                        }
                    }
                }

                // Iniciar en el Paso 1
                showStep1()

                // Añadir a WindowManager
                windowManager?.addView(backdrop, params)
                currentOverlayView = backdrop

            } catch (e: Throwable) {
                Log.e(TAG, "Fallo al mostrar overlay flotante: ${e.message}", e)
            }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────────
    // PASO 2: ASIGNACIÓN DE RUBRO EN OVERLAY FLOTANTE (SIN SCROLLVIEWS ANIDADOS)
    // ─────────────────────────────────────────────────────────────────────────────

    fun isCreditCardAccount(account: String): Boolean {
        val lower = account.lowercase(Locale.ROOT)
        return lower.contains("tarjeta") ||
            lower.contains("card") ||
            lower.contains("visa") ||
            lower.contains("mastercard") ||
            lower.contains("rappicard")
    }

    private fun showOverlayRubroStep(
        appContext: Context,
        titleView: TextView,
        amountPrompt: TextView,
        amountInput: EditText,
        summaryBadge: TextView,
        subTitleView: TextView,
        bodyContentLayout: LinearLayout,
        backBtn: Button,
        bank: String,
        selectedAccount: String,
        desc: String,
        txType: String,
        finalAmount: Double,
        rawText: String,
        movementId: String?,
        timestampMs: Long,
        onBackRequested: () -> Unit
    ) {
        val mainHandler = Handler(Looper.getMainLooper())

        // Actualizar cabecera fija
        val isCreditIncoming = txType.equals("credit", ignoreCase = true)
        val isCreditCardPurchase = !isCreditIncoming && isCreditCardAccount(selectedAccount)
        var selectedInstallments = 1
        var selectedWithInterest = false
        val defaultCardRateEA = if (selectedAccount.contains("rappi", ignoreCase = true)) 24.0 else 24.5

        fun computeMonthlyInstallment(total: Double, n: Int, withInt: Boolean): Long {
            if (n <= 1 || total <= 0.0) return Math.round(total)
            if (!withInt) return Math.round(total / n)
            val mRate = Math.pow(1.0 + defaultCardRateEA / 100.0, 1.0 / 12.0) - 1.0
            if (mRate <= 0.0) return Math.round(total / n)
            return Math.round((total * mRate) / (1.0 - Math.pow(1.0 + mRate, -n.toDouble())))
        }

        fun refreshSummaryBadge() {
            val formatted = String.format(Locale.US, "%,.0f", finalAmount).replace(",", ".")
            summaryBadge.text = when {
                isCreditIncoming -> "📥 $selectedAccount • +$$formatted COP"
                isCreditCardPurchase && selectedInstallments > 1 -> {
                    val monthly = computeMonthlyInstallment(finalAmount, selectedInstallments, selectedWithInterest)
                    val monthlyFmt = String.format(Locale.US, "%,.0f", monthly.toDouble()).replace(",", ".")
                    val tag = if (selectedWithInterest) "${defaultCardRateEA}% E.A." else "0% MSI"
                    "💳 $selectedAccount • $$formatted (${selectedInstallments}x $$monthlyFmt/mes $tag)"
                }
                isCreditCardPurchase -> "💳 $selectedAccount • $$formatted COP (1 cuota 0%)"
                else -> "💳 $selectedAccount • $$formatted COP"
            }
        }

        titleView.text = if (isCreditIncoming) "📥 ¿De qué es este dinero recibido?" else "🎯 ¿A qué rubro pertenece?"
        amountPrompt.visibility = View.GONE
        amountInput.visibility = View.GONE
        refreshSummaryBadge()
        summaryBadge.visibility = View.VISIBLE
        subTitleView.text = if (isCreditIncoming) "Clasifica esta entrada de dinero (no se mezcla con gastos):" else "Selecciona el rubro presupuestario de Kpital:"

        // Activar botón volver en el pie fijo
        backBtn.visibility = View.VISIBLE
        backBtn.setOnClickListener {
            onBackRequested()
        }

        // Limpiar cuerpo y mostrar loader
        bodyContentLayout.removeAllViews()

        val loadingRubros = TextView(appContext).apply {
            text = "Cargando rubros presupuestarios..."
            textSize = 12f
            setTextColor(Color.parseColor("#94a3b8"))
            setPadding(0, 16, 0, 16)
        }
        bodyContentLayout.addView(loadingRubros)

        thread {
            var wealthList = mutableListOf<Triple<String, String, String>>()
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
                Log.w(TAG, "Error fetching rubros in overlay: ${e.message}")
            }

            if (cardsList.isEmpty()) {
                cardsList = mutableListOf(
                    Triple("card_pay:cc_rappi", "RappiCard Visa (MSI)", "🧡"),
                    Triple("card_pay:cc_nu", "Tarjeta Nu Mastercard", "💜")
                )
            }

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

            mainHandler.post {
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
                    submitFinalOverlayTransaction(
                        appContext = appContext,
                        bank = bank,
                        account = effectiveAccount,
                        desc = desc,
                        txType = txType,
                        finalAmount = finalAmount,
                        rawText = rawText,
                        budgetItemId = rId,
                        budgetItemName = rName,
                        budgetItemType = rPillar,
                        movementId = movementId,
                        timestampMs = timestampMs
                    )
                }

                fun addInstallmentsPicker(targetLayout: LinearLayout) {
                    if (!isCreditCardPurchase) return
                    addOverlayPillarTag(appContext, targetLayout, "⚡ ¿A cuántas cuotas (Meses)?", "#38bdf8", "#082f49")
                    val hScroll = HorizontalScrollView(appContext).apply {
                        isHorizontalScrollBarEnabled = false
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, 2, 0, 8) }
                    }
                    val row = LinearLayout(appContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                    }
                    val chipOptions = listOf(1, 2, 3, 4, 5, 6, 9, 12, 18, 24, 36)
                    val chipButtons = mutableListOf<Pair<Int, Button>>()

                    // Toggle 0% MSI vs Con Interés (visible cuando cuotas > 1)
                    val interestRow = LinearLayout(appContext).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT
                        ).apply { setMargins(0, 0, 0, 10) }
                        visibility = if (selectedInstallments > 1) View.VISIBLE else View.GONE
                    }
                    val btnZeroInt = Button(appContext).apply {
                        text = "⚡ 0% Sin Interés (MSI)"
                        textSize = 10.5f
                        isAllCaps = false
                        setTypeface(null, Typeface.BOLD)
                        setPadding(12, 8, 12, 8)
                        minimumHeight = 0
                        minHeight = 0
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            setMargins(0, 0, 6, 0)
                        }
                    }
                    val btnWithInt = Button(appContext).apply {
                        text = "📈 Con Interés (${defaultCardRateEA}% E.A.)"
                        textSize = 10.5f
                        isAllCaps = false
                        setTypeface(null, Typeface.BOLD)
                        setPadding(12, 8, 12, 8)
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
                        refreshSummaryBadge()
                    }
                    btnWithInt.setOnClickListener {
                        selectedWithInterest = true
                        styleInterestToggle()
                        refreshSummaryBadge()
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
                        val b = Button(appContext).apply {
                            text = if (count == 1) "1 cuota" else "$count m"
                            textSize = 11f
                            isAllCaps = false
                            setTypeface(null, Typeface.BOLD)
                            setPadding(16, 8, 16, 8)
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
                                refreshSummaryBadge()
                            }
                        }
                        chipButtons.add(Pair(count, b))
                        row.addView(b)
                    }
                    styleChips()
                    styleInterestToggle()
                    hScroll.addView(row)
                    targetLayout.addView(hScroll)
                    targetLayout.addView(interestRow)
                }

                fun renderMainRubros() {
                    subTitleView.text = if (isCreditIncoming) {
                        "Clasifica esta entrada de dinero (no se mezcla con gastos):"
                    } else {
                        "Selecciona el rubro presupuestario de Kpital:"
                    }
                    backBtn.setOnClickListener { onBackRequested() }
                    bodyContentLayout.removeAllViews()
                    addInstallmentsPicker(bodyContentLayout)
                    renderOverlayRubroButtons(
                        appContext = appContext,
                        layout = bodyContentLayout,
                        txType = txType,
                        finalAmount = finalAmount,
                        wealthList = wealthList,
                        needsList = needsList,
                        wantsList = wantsList,
                        debtsList = debtsList,
                        cardsList = cardsList,
                        onDebtOverpayment = { chosenDebt ->
                            showOverlayDebtOverpaymentStep(
                                appContext = appContext,
                                subTitleView = subTitleView,
                                bodyContentLayout = bodyContentLayout,
                                backBtn = backBtn,
                                chosenDebt = chosenDebt,
                                allDebts = debtsList,
                                finalAmount = finalAmount,
                                onBackToRubros = { renderMainRubros() },
                                onConfirmSubmit = submitHelper
                            )
                        },
                        onRubroSelected = submitHelper
                    )
                }

                renderMainRubros()
            }
        }
    }

    private fun showOverlayDebtOverpaymentStep(
        appContext: Context,
        subTitleView: TextView,
        bodyContentLayout: LinearLayout,
        backBtn: Button,
        chosenDebt: MobileDebtOption,
        allDebts: List<MobileDebtOption>,
        finalAmount: Double,
        onBackToRubros: () -> Unit,
        onConfirmSubmit: (String, String, String) -> Unit
    ) {
        val chosenAlloc = Math.min(finalAmount, chosenDebt.remainingAmount)
        val initialAllocations = mutableListOf(Pair(chosenDebt, chosenAlloc))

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

        fun renderStep(allocs: MutableList<Pair<MobileDebtOption, Double>>, pickingManual: Boolean) {
            bodyContentLayout.removeAllViews()
            val allocatedIds = allocs.map { it.first.debtId }.toSet()
            val totalAlloc = allocs.sumOf { it.second }
            val remainingExcess = Math.max(0.0, finalAmount - totalAlloc)
            val remainingDebts = allDebts.filter { it.debtId !in allocatedIds && it.remainingAmount > 0.0 }
            val sameDebtorOthers = remainingDebts.filter {
                it.debtor.equals(chosenDebt.debtor, ignoreCase = true) ||
                    it.debtor.contains(chosenDebt.debtor, ignoreCase = true) ||
                    chosenDebt.debtor.contains(it.debtor, ignoreCase = true)
            }

            subTitleView.text = if (pickingManual) {
                "Elige otra deuda para aplicar el sobrante (${fmt(remainingExcess)}):"
            } else {
                "⚠️ El pago supera el saldo de la deuda seleccionada:"
            }
            backBtn.setOnClickListener {
                if (pickingManual) {
                    renderStep(allocs, false)
                } else {
                    onBackToRubros()
                }
            }

            // Resumen de exceso
            val infoBox = TextView(appContext).apply {
                val summaryLines = allocs.joinToString("\n") { "• ${it.first.debtor}: ${fmt(it.second)} (de ${fmt(it.first.remainingAmount)})" }
                text = "💰 Recibido: ${fmt(finalAmount)}\n$summaryLines\n⚠️ Sobrante sin asignar: ${fmt(remainingExcess)}"
                textSize = 12f
                setTextColor(Color.parseColor("#fde68a"))
                background = GradientDrawable().apply {
                    cornerRadius = 14f
                    setColor(Color.parseColor("#2a1e04"))
                    setStroke(2, Color.parseColor("#f59e0b"))
                }
                setPadding(20, 14, 20, 14)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 4, 0, 12) }
            }
            bodyContentLayout.addView(infoBox)

            if (pickingManual) {
                for (other in remainingDebts) {
                    val willAlloc = Math.min(remainingExcess, other.remainingAmount)
                    addOverlayRubroButton(
                        appContext,
                        bodyContentLayout,
                        "${other.label} → Aplicar ${fmt(willAlloc)}",
                        other.icon,
                        "#38bdf8"
                    ) {
                        allocs.add(Pair(other, willAlloc))
                        val newExcess = finalAmount - allocs.sumOf { it.second }
                        val stillOthers = allDebts.any { d -> allocs.none { it.first.debtId == d.debtId } && d.remainingAmount > 0.0 }
                        if (newExcess < 1.0 || !stillOthers) {
                            submitMulti(allocs)
                        } else {
                            renderStep(allocs, false)
                        }
                    }
                }
                addOverlayRubroButton(
                    appContext,
                    bodyContentLayout,
                    "✅ Finalizar con las ${allocs.size} deuda(s) elegida(s) (sobran ${fmt(remainingExcess)})",
                    "✓",
                    "#10b981"
                ) {
                    submitMulti(allocs)
                }
                return
            }

            // Opción 1: Saldar todas las deudas de la misma persona automáticamente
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
                val cascadeTotal = cascade.sumOf { it.second }
                val cascadeExcess = Math.max(0.0, finalAmount - cascadeTotal)
                val extraTxt = if (cascadeExcess >= 1.0) " (+${fmt(cascadeExcess)} sobrante)" else " (100% saldado)"
                addOverlayRubroButton(
                    appContext,
                    bodyContentLayout,
                    "Saldar TODAS las deudas de ${chosenDebt.debtor} (${cascade.size} deudas • ${fmt(cascadeTotal)}$extraTxt)",
                    "⚡",
                    "#10b981"
                ) {
                    submitMulti(cascade)
                }
            }

            // Opción 2: Elegir otra deuda manualmente para el sobrante
            if (remainingDebts.isNotEmpty() && remainingExcess >= 1.0) {
                addOverlayRubroButton(
                    appContext,
                    bodyContentLayout,
                    "Asignar sobrante (${fmt(remainingExcess)}) a otra deuda",
                    "🎯",
                    "#38bdf8"
                ) {
                    renderStep(allocs, true)
                }
            }

            // Opción 3: Confirmar aplicar solo a la(s) deuda(s) seleccionada(s) sin tocar otras
            val singleLabel = if (allocs.size == 1) {
                "Solo aplicar a esta deuda de ${chosenDebt.debtor} (no tocar otras)"
            } else {
                "Confirmar solo estas ${allocs.size} deudas (dejar ${fmt(remainingExcess)} excedente)"
            }
            addOverlayRubroButton(
                appContext,
                bodyContentLayout,
                singleLabel,
                "✅",
                "#f59e0b"
            ) {
                if (allocs.size == 1) {
                    onConfirmSubmit(chosenDebt.id, "💸 Deudas Pagadas • ${chosenDebt.debtor}", "income")
                } else {
                    submitMulti(allocs)
                }
            }
        }

        renderStep(initialAllocations, false)
    }

    private fun renderOverlayRubroButtons(
        appContext: Context,
        layout: LinearLayout,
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
            // ── MODO ENTRADA DE DINERO: SELECCIÓN DIRECTA DE DEUDA / PRÉSTAMO ACTIVO ──
            if (debtsList.isNotEmpty()) {
                addOverlayPillarTag(appContext, layout, "🤝 ¿A cuál préstamo o deuda abona? (Descuenta saldo en 1 toque)", "#f59e0b", "#271a05")
                for (d in debtsList) {
                    addOverlayRubroButton(appContext, layout, d.label, d.icon, "#f59e0b") {
                        if (d.remainingAmount > 0.0 && finalAmount > d.remainingAmount + 0.5 && onDebtOverpayment != null) {
                            onDebtOverpayment(d)
                        } else {
                            onRubroSelected(d.id, "💸 Deudas Pagadas • ${d.debtor}", "income")
                        }
                    }
                }
            }

            if (cardsList.isNotEmpty()) {
                addOverlayPillarTag(appContext, layout, "💳 ¿Es un Pago / Abono a tu Tarjeta? (Libera cupo)", "#ec4899", "#3b0724")
                for (c in cardsList) {
                    val cardTitle = c.second.split("•").firstOrNull()?.trim() ?: c.second
                    addOverlayRubroButton(appContext, layout, "Pagar ${c.second}", c.third, "#ec4899") {
                        onRubroSelected(c.first, "💳 Pago $cardTitle", "card_payment")
                    }
                }
            }

            addOverlayPillarTag(appContext, layout, "💸 Cobro General (Sin deuda específica)", "#10b981", "#052e16")
            addOverlayRubroButton(appContext, layout, "Deudas Pagadas (Asignar deuda después en Web)", "💸", "#10b981") {
                onRubroSelected("debt_collection", "💸 Deudas Pagadas (Cobro de Préstamo)", "income")
            }

            addOverlayPillarTag(appContext, layout, "📥 Otros Ingresos o Transferencias", "#0ea5e9", "#082f49")
            addOverlayRubroButton(appContext, layout, "Salario / Nómina / Quincena", "💼", "#0ea5e9") {
                onRubroSelected("income_salary", "💼 Salario / Nómina", "income")
            }
            addOverlayRubroButton(appContext, layout, "Ingreso Extra / Venta / Rendimientos", "📈", "#38bdf8") {
                onRubroSelected("income_extra", "📈 Ingreso Extra / Venta", "income")
            }
            addOverlayRubroButton(appContext, layout, "Transferencia entre mis Cuentas", "🔄", "#c084fc") {
                onRubroSelected("internal_transfer", "🔄 Transferencia Propia", "transfer")
            }

            val skipIncomeBtn = Button(appContext).apply {
                text = "⚡ Registrar Rápido en Deudas Pagadas"
                textSize = 11f
                isAllCaps = false
                setTextColor(Color.parseColor("#6ee7b7"))
                background = GradientDrawable().apply {
                    cornerRadius = 12f
                    setColor(Color.parseColor("#052e16"))
                    setStroke(1, Color.parseColor("#10b981"))
                }
                setPadding(20, 14, 20, 14)
                val p = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(0, 10, 0, 8)
                }
                layoutParams = p
                setOnClickListener {
                    onRubroSelected("debt_collection", "💸 Deudas Pagadas (Cobro de Préstamo)", "income")
                }
            }
            layout.addView(skipIncomeBtn)
            return
        }

        // ── 0. ACCIONES RÁPIDAS (1 TOQUE: GASTOS HORMIGA & PRÉSTAMOS POR COBRAR) ──
        addOverlayPillarTag(appContext, layout, "⚡ Clasificación Rápida (1 Toque)", "#f59e0b", "#271a05")
        addOverlayRubroButton(appContext, layout, "Gastos Hormiga (Sin rubro fijo)", "🐜", "#f59e0b") {
            onRubroSelected("want_gastos_hormiga", "Gastos Hormiga", "wants")
        }
        addOverlayRubroButton(appContext, layout, "Préstamo (Por Cobrar / Retornable)", "🤝", "#f59e0b") {
            onRubroSelected("loan_receivable", "Préstamos (Por Cobrar)", "receivable")
        }

        // ── 0b. PAGO / ABONO A TARJETA DE CRÉDITO (LIBERA CUPO SIN DUPLICAR GASTO) ──
        if (cardsList.isNotEmpty()) {
            addOverlayPillarTag(appContext, layout, "💳 Pago / Abono a Tarjeta de Crédito (Libera cupo)", "#ec4899", "#3b0724")
            for (c in cardsList) {
                val cardTitle = c.second.split("•").firstOrNull()?.trim() ?: c.second
                addOverlayRubroButton(appContext, layout, "Pagar ${c.second}", c.third, "#ec4899") {
                    onRubroSelected(c.first, "💳 Pago $cardTitle", "card_payment")
                }
            }
        }

        // ── 1. PATRIMONIO (VERDES) ──
        if (wealthList.isNotEmpty()) {
            addOverlayPillarTag(appContext, layout, "🟢 Patrimonio & Ahorro", "#10b981", "#052e16")
            for (w in wealthList) {
                addOverlayRubroButton(appContext, layout, w.second, w.third, "#10b981") {
                    onRubroSelected(w.first, w.second, "wealth")
                }
            }
        }

        // ── 2. NECESIDADES (AZULES) ──
        if (needsList.isNotEmpty()) {
            addOverlayPillarTag(appContext, layout, "🔵 Necesidades Básicas (Needs)", "#0ea5e9", "#082f49")
            for (n in needsList) {
                addOverlayRubroButton(appContext, layout, n.second, n.third, "#0ea5e9") {
                    onRubroSelected(n.first, n.second, "needs")
                }
            }
        }

        // ── 3. DESEOS (PÚRPURAS) ──
        if (wantsList.isNotEmpty()) {
            addOverlayPillarTag(appContext, layout, "🟣 Estilo de Vida (Wants)", "#c084fc", "#2e1065")
            for (wa in wantsList) {
                addOverlayRubroButton(appContext, layout, wa.second, wa.third, "#c084fc") {
                    onRubroSelected(wa.first, wa.second, "wants")
                }
            }
        }

        // Separador
        val sep = View(appContext).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                setMargins(0, 16, 0, 12)
            }
            setBackgroundColor(Color.parseColor("#1e293b"))
        }
        layout.addView(sep)

        // Contenedor de Formulario Inline para Crear Nuevo Rubro
        val inlineForm = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(16, 12, 16, 12)
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#0e1526"))
                setStroke(1, Color.parseColor("#38bdf8"))
            }
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 10)
            }
            layoutParams = p
        }

        val inputCustom = EditText(appContext).apply {
            hint = "Nombre del nuevo rubro..."
            setHintTextColor(Color.parseColor("#64748b"))
            setTextColor(Color.WHITE)
            textSize = 13f
            setBackgroundColor(Color.parseColor("#111827"))
            setPadding(20, 14, 20, 14)
        }
        inlineForm.addView(inputCustom)

        // Selector de tipo de pilar inline
        val pillarSelectorLayout = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 10)
        }
        var selectedPillar = "needs"

        val btnPillarNeeds = Button(appContext).apply {
            text = "🔵 Necesidad"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 10f
                setColor(Color.parseColor("#0284c7"))
            }
            val p = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(2, 0, 2, 0)
            }
            layoutParams = p
        }

        val btnPillarWants = Button(appContext).apply {
            text = "🟣 Deseo"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.parseColor("#94a3b8"))
            background = GradientDrawable().apply {
                cornerRadius = 10f
                setColor(Color.parseColor("#1e293b"))
            }
            val p = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(2, 0, 2, 0)
            }
            layoutParams = p
        }

        val btnPillarWealth = Button(appContext).apply {
            text = "🟢 Ahorro"
            textSize = 10f
            isAllCaps = false
            setTextColor(Color.parseColor("#94a3b8"))
            background = GradientDrawable().apply {
                cornerRadius = 10f
                setColor(Color.parseColor("#1e293b"))
            }
            val p = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                setMargins(2, 0, 2, 0)
            }
            layoutParams = p
        }

        fun updatePillarSelection(active: String) {
            selectedPillar = active
            btnPillarNeeds.apply {
                setTextColor(if (active == "needs") Color.WHITE else Color.parseColor("#94a3b8"))
                (background as? GradientDrawable)?.setColor(if (active == "needs") Color.parseColor("#0284c7") else Color.parseColor("#1e293b"))
            }
            btnPillarWants.apply {
                setTextColor(if (active == "wants") Color.WHITE else Color.parseColor("#94a3b8"))
                (background as? GradientDrawable)?.setColor(if (active == "wants") Color.parseColor("#9333ea") else Color.parseColor("#1e293b"))
            }
            btnPillarWealth.apply {
                setTextColor(if (active == "wealth") Color.WHITE else Color.parseColor("#94a3b8"))
                (background as? GradientDrawable)?.setColor(if (active == "wealth") Color.parseColor("#10b981") else Color.parseColor("#1e293b"))
            }
        }

        btnPillarNeeds.setOnClickListener { updatePillarSelection("needs") }
        btnPillarWants.setOnClickListener { updatePillarSelection("wants") }
        btnPillarWealth.setOnClickListener { updatePillarSelection("wealth") }

        pillarSelectorLayout.addView(btnPillarNeeds)
        pillarSelectorLayout.addView(btnPillarWants)
        pillarSelectorLayout.addView(btnPillarWealth)
        inlineForm.addView(pillarSelectorLayout)

        val btnConfirmCustom = Button(appContext).apply {
            text = "Guardar y Asignar Rubro"
            textSize = 12f
            isAllCaps = false
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.BLACK)
            background = GradientDrawable().apply {
                cornerRadius = 10f
                setColor(Color.parseColor("#00e5ff"))
            }
            setPadding(16, 12, 16, 12)
            setOnClickListener {
                val txt = inputCustom.text.toString().trim()
                if (txt.isNotBlank()) {
                    onRubroSelected("custom_${System.currentTimeMillis()}", txt, selectedPillar)
                } else {
                    Toast.makeText(appContext, "Escribe un nombre", Toast.LENGTH_SHORT).show()
                }
            }
        }
        inlineForm.addView(btnConfirmCustom)
        layout.addView(inlineForm)

        // Botón Toggle para mostrar formulario inline
        val addCustomBtn = Button(appContext).apply {
            text = "➕ Crear Nuevo Rubro..."
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#1e293b"))
                setStroke(1, Color.parseColor("#00e5ff"))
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
                inlineForm.visibility = if (inlineForm.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
        }
        layout.addView(addCustomBtn)

        // Botón Omitir Rubro
        val skipBtn = Button(appContext).apply {
            text = "⚡ Omitir Rubro (Asignar más tarde)"
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.parseColor("#94a3b8"))
            background = GradientDrawable().apply {
                cornerRadius = 12f
                setColor(Color.parseColor("#090d16"))
                setStroke(1, Color.parseColor("#1e293b"))
            }
            setPadding(20, 14, 20, 14)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 2, 0, 8)
            }
            layoutParams = p
            setOnClickListener {
                onRubroSelected("", "", "")
            }
        }
        layout.addView(skipBtn)
    }

    private fun addOverlayPillarTag(context: Context, layout: LinearLayout, title: String, textColor: String, bgColor: String) {
        val h = TextView(context).apply {
            text = title
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor(textColor))
            background = GradientDrawable().apply {
                cornerRadius = 8f
                setColor(Color.parseColor(bgColor))
                setStroke(1, Color.parseColor(textColor))
            }
            setPadding(14, 4, 14, 4)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 12, 0, 6)
            }
            layoutParams = p
        }
        layout.addView(h)
    }

    private fun addOverlayRubroButton(
        context: Context,
        layout: LinearLayout,
        name: String,
        icon: String,
        accentColor: String,
        onClick: () -> Unit
    ) {
        val btn = Button(context).apply {
            text = "$icon $name"
            textSize = 12f
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 14f
                setColor(Color.parseColor("#0c111e"))
                setStroke(1, Color.parseColor(accentColor))
            }
            setPadding(24, 18, 24, 18)
            val p = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 4, 0, 4)
            }
            layoutParams = p
            setOnClickListener {
                isEnabled = false
                onClick()
            }
        }
        layout.addView(btn)
    }

    private fun submitFinalOverlayTransaction(
        appContext: Context,
        bank: String,
        account: String,
        desc: String,
        txType: String,
        finalAmount: Double,
        rawText: String,
        budgetItemId: String,
        budgetItemName: String,
        budgetItemType: String,
        movementId: String?,
        timestampMs: Long = 0L
    ) {
        val mainHandler = Handler(Looper.getMainLooper())
        Toast.makeText(appContext, "Registrando...", Toast.LENGTH_SHORT).show()

        thread {
            try {
                val effectiveTimestamp = when {
                    timestampMs > 0L -> timestampMs
                    movementId != null -> MovementHistoryManager.getMovementById(appContext, movementId)?.timestamp ?: System.currentTimeMillis()
                    else -> System.currentTimeMillis()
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
                    effectiveTimestamp
                )
                val result = JSONObject(respStr)
                val success = result.optBoolean("success", false)
                val msg = result.optString("message", "Movimiento registrado con éxito")

                mainHandler.post {
                    if (success) {
                        if (movementId != null) {
                            val pocketDisplay = if (budgetItemName.isNotBlank()) "$account ➔ $budgetItemName" else account
                            MovementHistoryManager.updateMovementStatus(
                                context = appContext,
                                id = movementId,
                                newStatus = MovementHistoryManager.STATUS_COMPLETED,
                                pocketName = pocketDisplay,
                                newAmount = finalAmount
                            )
                        }
                        val finalMsg = if (budgetItemName.isNotBlank()) "✅ Asignado a $budgetItemName ($account)" else "✅ $msg"
                        Toast.makeText(appContext, finalMsg, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(appContext, "⚠️ $msg", Toast.LENGTH_LONG).show()
                    }
                    dismiss()
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error enviando tx rubro: ${e.message}", e)
                mainHandler.post {
                    Toast.makeText(appContext, "Error al sincronizar: ${e.message}", Toast.LENGTH_SHORT).show()
                    dismiss()
                }
            }
        }
    }

    fun dismiss() {
        try {
            if (currentOverlayView != null && windowManager != null) {
                windowManager?.removeView(currentOverlayView)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Error removiendo overlay: ${e.message}")
        } finally {
            currentOverlayView = null
            currentMovementId = null
        }
    }
}
