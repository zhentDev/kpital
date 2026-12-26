package homes.zhent.kpital

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import core.Core
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * KpitalNotificationListener:
 * Servicio nativo ultra-ligero que intercepta notificaciones de bancos colombianos
 * tanto desde sus aplicaciones móviles oficiales como desde mensajes de texto (SMS).
 * Si la app tiene permiso de sobreponerse en pantalla (SYSTEM_ALERT_WINDOW),
 * despliega de inmediato el cuadro flotante táctil (PocketOverlayManager) para clasificar el gasto.
 */
class KpitalNotificationListener : NotificationListenerService() {

    companion object {
        private const val TAG = "KpitalMobile"
        private const val CHANNEL_ID = "kpital_urgent_alerts"

        // Estado de conexión del Binder con el sistema Android OS
        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        private var activeInstance: KpitalNotificationListener? = null

        @Volatile
        private var lastRebindRequestMs: Long = 0L

        @Volatile
        private var connectionChangeListener: ((Boolean) -> Unit)? = null

        private val mainHandler = Handler(Looper.getMainLooper())

        // Contadores de diagnóstico en vivo para detectar fallos de enlace o filtrado en Android
        private val onCreateCount = AtomicInteger(0)
        private val onBindCount = AtomicInteger(0)
        private val onConnectedCount = AtomicInteger(0)
        private val totalPostedSeen = AtomicInteger(0)
        private val totalRemovedSeen = AtomicInteger(0)
        private val recentDiagLogs = CopyOnWriteArrayList<String>()
        private val diagTimeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

        private fun recordDiag(message: String) {
            try {
                val entry = "${diagTimeFormat.format(Date())} $message"
                recentDiagLogs.add(0, entry)
                while (recentDiagLogs.size > 6) {
                    recentDiagLogs.removeAt(recentDiagLogs.size - 1)
                }
            } catch (_: Exception) {
            }
        }

        fun isIgnoringBatteryOptimizations(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    pm?.isIgnoringBatteryOptimizations(context.applicationContext.packageName) == true
                } catch (_: Exception) {
                    false
                }
            } else true
        }

        fun getDiagnosticsText(context: Context): String {
            val appCtx = context.applicationContext
            val component = ComponentName(appCtx, KpitalNotificationListener::class.java)
            val compState = try {
                when (appCtx.packageManager.getComponentEnabledSetting(component)) {
                    PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> "DEFAULT"
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> "ENABLED"
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> "DISABLED"
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> "DISABLED_USER"
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> "DISABLED_UNTIL_USED"
                    else -> "UNKNOWN"
                }
            } catch (e: Exception) {
                "ERR(${e.message})"
            }
            val notifGranted = isNotificationAccessGranted(appCtx)
            val overlayGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(appCtx)
            } else true
            val postNotifGranted = if (Build.VERSION.SDK_INT >= 33) {
                appCtx.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED
            } else true
            val batteryUnrestricted = isIgnoringBatteryOptimizations(appCtx)
            val keepAliveActive = KpitalKeepAliveService.isRunning
            val appVer = try {
                appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: "?"
            } catch (_: Exception) { "?" }

            val sb = StringBuilder()
            sb.append("App: v$appVer | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL}\n")
            sb.append("Acceso Notif: ${if (notifGranted) "SÍ" else "NO"} | Overlay: ${if (overlayGranted) "SÍ" else "NO"} | PostNotif: ${if (postNotifGranted) "SÍ" else "NO"}\n")
            sb.append("Batería: ${if (batteryUnrestricted) "SIN RESTRICCIONES" else "⚠️ OPTIMIZADA"} | KeepAlive: ${if (keepAliveActive) "ACTIVO" else "INACTIVO"}\n")
            sb.append("Enlace OS: ${if (isConnected) "CONECTADO" else "DESCONECTADO"} | Comp: $compState\n")
            sb.append("Ciclo: create=${onCreateCount.get()} bind=${onBindCount.get()} conn=${onConnectedCount.get()} | Vistas: post=${totalPostedSeen.get()} del=${totalRemovedSeen.get()}")
            if (recentDiagLogs.isNotEmpty()) {
                sb.append("\nÚltimos eventos:\n")
                sb.append(recentDiagLogs.joinToString("\n"))
            }
            return sb.toString()
        }

        fun cancelMovementNotification(context: Context, movementId: String?) {
            if (movementId.isNullOrBlank()) return
            try {
                val nm = context.applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(movementId.hashCode())
            } catch (_: Exception) {
            }
        }

        fun setOnConnectionChangeListener(listener: ((Boolean) -> Unit)?) {
            connectionChangeListener = listener
        }

        private fun notifyConnectionChanged(connected: Boolean) {
            try {
                connectionChangeListener?.invoke(connected)
            } catch (e: Exception) {
                Log.w(TAG, "Error notificando cambio de estado de conexión: ${e.message}")
            }
        }

        /**
         * Verifica de forma confiable si el usuario otorgó el permiso de Acceso a Notificaciones.
         * Prioriza la API oficial NotificationManager.isNotificationListenerAccessGranted (API 27+/Android 15).
         */
        fun isNotificationAccessGranted(context: Context): Boolean {
            val appCtx = context.applicationContext
            val component = ComponentName(appCtx, KpitalNotificationListener::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                try {
                    val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    if (nm != null && nm.isNotificationListenerAccessGranted(component)) {
                        return true
                    }
                } catch (_: Exception) {
                }
            }
            try {
                if (NotificationManagerCompat.getEnabledListenerPackages(appCtx).contains(appCtx.packageName)) {
                    return true
                }
            } catch (_: Exception) {
                // Fallback a Settings.Secure
            }
            return try {
                val flat = Settings.Secure.getString(appCtx.contentResolver, "enabled_notification_listeners")
                if (!TextUtils.isEmpty(flat)) {
                    flat.split(":").any { entry ->
                        val cn = ComponentName.unflattenFromString(entry)
                        cn != null && TextUtils.equals(appCtx.packageName, cn.packageName)
                    }
                } else {
                    false
                }
            } catch (_: Exception) {
                false
            }
        }

        /**
         * Avisa proactivamente al usuario con una notificación local si Android revocó
         * o desconectó el servicio de lectura de notificaciones (ej. tras actualizar APK en Android 15).
         */
        fun alertIfListenerUnavailable(context: Context, reason: String = "check", bypassThrottle: Boolean = false) {
            val appCtx = context.applicationContext
            try {
                val notifGranted = isNotificationAccessGranted(appCtx)
                if (notifGranted && isConnected) return

                val prefs = appCtx.getSharedPreferences("kpital_mobile_prefs", Context.MODE_PRIVATE)
                val now = System.currentTimeMillis()
                val lastAlert = prefs.getLong("last_listener_warning_ms", 0L)
                if (!bypassThrottle && (now - lastAlert) < 4 * 60 * 60 * 1000L) {
                    return
                }
                prefs.edit().putLong("last_listener_warning_ms", now).apply()

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                        val channel = NotificationChannel(
                            CHANNEL_ID,
                            "Alertas de Movimientos Bancarios",
                            NotificationManager.IMPORTANCE_HIGH
                        )
                        nm.createNotificationChannel(channel)
                    }
                }

                val openIntent = Intent(appCtx, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("OPEN_SETTINGS", true)
                }
                val pi = PendingIntent.getActivity(
                    appCtx,
                    9091,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val title = "⚠️ Kpital dejó de leer notificaciones"
                val body = if (!notifGranted) {
                    "Android desactivó 'Acceso a notificaciones' tras actualizar ($reason). Toca aquí para reactivarlo."
                } else {
                    "El motor bancario se desconectó en segundo plano ($reason). Toca aquí para reconectar."
                }

                val notif = NotificationCompat.Builder(appCtx, CHANNEL_ID)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .build()

                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                nm.notify(9091, notif)
                recordDiag("⚠️ Aviso enviado al usuario ($reason)")
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo emitir alerta de desconexión: ${e.message}")
            }
        }

        /**
         * Reconecta de forma segura el NotificationListenerService usando únicamente la API oficial
         * NotificationListenerService.requestRebind().
         *
         * IMPORTANTE: NUNCA se debe llamar setComponentEnabledSetting(COMPONENT_ENABLED_STATE_DISABLED)
         * sobre un NotificationListenerService en Android 11-15 (targetSdk 34), porque ManagedServices
         * desvincula el servicio de forma asíncrona y bloquea/cancela el bind incluso tras reactivar
         * el permiso manualmente en Ajustes. Solo se re-habilita si por alguna razón quedó DISABLED.
         */
        fun requestRebindIfDisconnected(context: Context, forceRebind: Boolean = false) {
            val appCtx = context.applicationContext
            try {
                val component = ComponentName(appCtx, KpitalNotificationListener::class.java)

                // Auto-sanación unidireccional: solo reactivar si quedó marcado como DISABLED en una versión anterior
                try {
                    val pm = appCtx.packageManager
                    val state = pm.getComponentEnabledSetting(component)
                    if (state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED ||
                        state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER ||
                        state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
                    ) {
                        pm.setComponentEnabledSetting(
                            component,
                            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                            PackageManager.DONT_KILL_APP
                        )
                        recordDiag("Comp restaurado a DEFAULT")
                        Log.i(TAG, "Componente KpitalNotificationListener restaurado de DISABLED a DEFAULT")
                    }
                } catch (pmErr: Exception) {
                    Log.w(TAG, "No se pudo verificar estado del componente: ${pmErr.message}")
                }

                if (!isNotificationAccessGranted(appCtx)) {
                    Log.d(TAG, "Permiso de acceso a notificaciones aún no otorgado; omitiendo requestRebind.")
                    return
                }

                if (isConnected && !forceRebind) {
                    activeInstance?.scanActiveNotifications()
                    return
                }

                val now = System.currentTimeMillis()
                if (!forceRebind && (now - lastRebindRequestMs) < 15_000L) {
                    return
                }
                lastRebindRequestMs = now

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    Log.i(TAG, "Solicitando requestRebind oficial para KpitalNotificationListener...")
                    requestRebind(component)
                }

                // Reintento suave único a los 2s si Android aún no completó el enlace tras actualizar el APK
                mainHandler.postDelayed({
                    try {
                        if (!isConnected && isNotificationAccessGranted(appCtx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            Log.i(TAG, "Reintento diferido de requestRebind para KpitalNotificationListener...")
                            requestRebind(component)
                        }
                    } catch (retryErr: Exception) {
                        Log.w(TAG, "Error en reintento diferido de requestRebind: ${retryErr.message}")
                    }
                }, 2000L)
            } catch (e: Exception) {
                Log.w(TAG, "requestRebind no pudo ejecutarse: ${e.message}")
            }
        }

        /**
         * Escanea manualmente las notificaciones activas actuales si el servicio está enlazado.
         * Retorna el número de notificaciones en la barra de estado, o -1 si no está conectado.
         */
        fun scanActiveNow(): Int {
            val instance = activeInstance
            return if (isConnected && instance != null) {
                instance.scanActiveNotifications()
            } else {
                -1
            }
        }

        // Paquetes de apps bancarias oficiales
        private val BANK_PACKAGES = setOf(
            "com.grability.rappi",
            "com.rappipay.app",
            "com.rappi.pay",
            "com.rpay.rappi",
            "co.com.bancolombia",
            "com.bancolombia.personas",
            "co.com.bancolombia.app",
            "co.com.davivienda",
            "co.com.davivienda.daviplata",
            "com.davivienda.personas",
            "br.com.nubank",
            "com.nu.colombia",
            "co.nu.colombia",
            "com.nu.production",
            "co.nu.production",
            "com.nu.app",
            "com.nequi.MobileApp",
            "com.nequi.nequi",
            "co.nequi",
            "co.com.nequi",
            "com.bancofalabella.bancofalabella",
            "cl.falabella.banco",
            "com.lulobank",
            "com.cajasocial",
            "co.com.bancocajasocial",
            "com.mercadopago.wallet",
            "co.com.bancodebogota.bancamovil",
            "com.bbva.bbvacolombia",
            "co.com.colpatria.bancamovil",
            "com.google.android.apps.walletnfcrel"
        )

        // Paquetes estándar de aplicaciones de mensajería SMS en Android
        private val SMS_PACKAGES = setOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.android.mms.service",
            "com.miui.sms",
            "com.motorola.messaging",
            "com.huawei.message",
            "com.coloros.mms",
            "com.oplus.mms",
            "com.heytap.mms",
            "com.transsion.message"
        )

        // Entidades financieras reconocidas en SMS bancarios
        private val KNOWN_BANK_NAMES = listOf(
            "caja social", "bcs", "87227", "85954", "890809", "bancolombia", "davivienda", "daviplata",
            "banco de bogota", "banco de bogotá", "banco de occidente",
            "falabella", "scotiabank", "colpatria", "bbva", "nequi", "nu colombia", "nubank",
            "rappi", "rappipay", "rappicuenta", "rappicard", "lulo", "lulobank", "mercado pago", "finandina"
        )

        /**
         * Identifica si una notificación es puramente informativa de saldo diario (ej. Banco Caja Social),
         * oferta comercial de préstamos/tarjetas, o código de seguridad, para no crear movimientos falsos.
         */
        fun isInformationalOrIgnored(lower: String): Boolean {
            // A. Marketing, ofertas, promociones de delivery o cupones comerciales (Rappi, etc.)
            val isMarketing = listOf(
                "preaprobado", "cupo preaprobado", "crédito preaprobado", "credito preaprobado",
                "pide tu préstamo", "pide tu prestamo", "solicita tu crédito", "solicita tu tarjeta",
                "avance disponible", "te prestamos", "abre tu cdt", "salvavidas", "propulsor",
                "cupo disponible de",
                // Promociones comerciales de delivery, cupones y descuentos (Rappi, etc.)
                " off", "% off", "$ off", "off!", "off.", "descuento", "descuentos",
                "cupón", "cupon", "cupones", "código promo", "codigo promo", "promo", "promos",
                "promoción", "promocion", "aplica t&c", "aplican t&c", "t&c",
                "términos y condiciones", "terminos y condiciones",
                "pide en rappi", "pide ya", "te llega de una", "envío gratis", "envio gratis",
                "2x1", "3x2", "consiente al", "consiente a", "válido también en", "valido tambien en",
                "solo por hoy", "imperdible", "no te pierdas", "aprovecha", "te regalamos",
                "hasta 40%", "hasta 50%", "hasta 30%", "hasta 20%", "hasta 70%",
                // Entretenimiento, boletería, conciertos y preventas comerciales
                "preventa", "preventa exclusiva", "boleta", "boletas", "bolestas", "boletería", "boleteria",
                "concierto", "compra tus boletas", "compra tus bolestas", "compra tus entradas"
            ).any { lower.contains(it) }
            if (isMarketing) return true

            // B. Seguridad, claves dinámicas, tokens
            val isSecurity = listOf(
                "clave dinamica", "clave dinámica", "código de seguridad", "codigo de seguridad",
                "token", "código de verificación", "codigo de verificacion", "inicio de sesion",
                "inicio de sesión", "acceso exitoso", "no compartas tu clave", "se ha generado tu código"
            ).any { lower.contains(it) }
            if (isSecurity) return true

            // C. Transacciones fallidas o declinadas
            val isDeclined = listOf(
                "rechazad", "declinad", "fallid", "no exitos", "fondos insuficientes", "saldo insuficiente"
            ).any { lower.contains(it) }
            if (isDeclined) return true

            // D. Saldo diario puramente informativo (Caja Social, Bancolombia, Davivienda, etc.)
            val hasTxVerb = listOf(
                "compra", "compraste", "pagaste", "pago de", "pago por", "pago para", "pago exitoso", "debito por",
                "débito por", "transferiste", "enviaste", "envío", "envio", "te envió", "te envio", "retiro", "retiraste",
                "sacaste", "recargaste", "recarga", "recibiste", "te transfirieron", "te transfirió", "te transfirio",
                "te pasaron", "te pasó", "te paso", "te enviaron", "te llego plata", "te llegó plata",
                "tu plata llegó", "tu plata llego", "consignacion", "consignación", "nomina", "nómina", "devolucion",
                "devolución", "pago recibido", "cashback", "reembolso", "rendimiento", "rendimientos"
            ).any { lower.contains(it) }

            if (!hasTxVerb) {
                val hasBalanceIndicator = listOf(
                    "tu saldo", "saldo disponible", "saldo en cuenta", "su saldo", "saldo actual",
                    "saldo nuevo", "nuevo saldo", "saldo al", "consulta de saldo", "tienes un saldo",
                    "saldo total", "tu dinero creció",
                    // Saldo diario informativo Caja Social y bancos colombianos
                    "al final del", "al final de ", "el saldo de su cuenta", "el saldo de tu cuenta", "el saldo de la cuenta",
                    "saldo de su cuenta", "saldo de tu cuenta", "saldo de la cuenta", "saldo de su",
                    "saldo de tu", "saldo al corte", "saldo al cierre", "saldo al final", "fue de %", "fue de $"
                ).any { lower.contains(it) }
                if (hasBalanceIndicator) return true
            }

            return false
        }
    }

    override fun onCreate() {
        super.onCreate()
        onCreateCount.incrementAndGet()
        recordDiag("onCreate()")
        createNotificationChannel()
        try {
            val prefs = getSharedPreferences("kpital_mobile_prefs", Context.MODE_PRIVATE)
            val savedToken = prefs.getString("auth_token", "") ?: ""
            Core.initConfig(
                "https://titanes-portfolio-backend.onrender.com",
                "titanes_sec_e8b919f4088a53e6b4d32091c6e1a4e2",
                savedToken,
                true
            )
        } catch (t: Throwable) {
            recordDiag("Core.initConfig err: ${t.message}")
            Log.w(TAG, "No se pudo inicializar Go Core en onCreate del listener: ${t.message}")
        }
        try {
            DebtAlertManager.scheduleDaily8PmAlarm(this)
        } catch (e: Exception) {
            Log.e(TAG, "Error programando alarma 8PM en listener onCreate: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? {
        onBindCount.incrementAndGet()
        recordDiag("onBind()")
        return super.onBind(intent)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        isConnected = true
        activeInstance = this
        onConnectedCount.incrementAndGet()
        recordDiag("🟢 onListenerConnected()")
        Log.i(TAG, "🟢 KpitalNotificationListener conectado exitosamente a Android OS")
        notifyConnectionChanged(true)
        KpitalKeepAliveService.startIfPermitted(applicationContext)
        KpitalKeepAliveService.refreshStatusNotification(applicationContext)
        try {
            DebtAlertManager.scheduleDaily8PmAlarm(this)
        } catch (e: Exception) {
            Log.e(TAG, "Error programando alarma 8PM en onListenerConnected: ${e.message}")
        }
        scanActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        isConnected = false
        if (activeInstance === this) {
            activeInstance = null
        }
        recordDiag("🔴 onListenerDisconnected()")
        Log.w(TAG, "🔴 KpitalNotificationListener desconectado por Android OS")
        notifyConnectionChanged(false)
        KpitalKeepAliveService.refreshStatusNotification(applicationContext)

        val appCtx = applicationContext
        mainHandler.postDelayed({
            if (!isConnected) {
                requestRebindIfDisconnected(appCtx, forceRebind = true)
                mainHandler.postDelayed({
                    if (!isConnected) {
                        alertIfListenerUnavailable(appCtx, reason = "desconexión OS")
                    }
                }, 5000L)
            }
        }, 12000L)
    }

    /**
     * Escanea todas las notificaciones activas actualmente presentes en la barra de estado
     * para recuperar movimientos que hayan llegado mientras el servicio se reconectaba.
     */
    fun scanActiveNotifications(): Int {
        if (!isConnected) return -1
        return try {
            val currentList = activeNotifications ?: return 0
            Log.d(TAG, "Escaneando ${currentList.size} notificaciones activas en la barra de estado...")
            for (sbn in currentList) {
                handleNotificationEvent(sbn, "ACTIVE_SCAN")
            }
            currentList.size
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudieron escanear notificaciones activas: ${t.message}")
            -1
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val name = "Alertas de Movimientos Bancarios"
            val descriptionText = "Muestra de inmediato el selector de cajitas al recibir compras o transferencias"
            val importance = NotificationManager.IMPORTANCE_HIGH
            val channel = NotificationChannel(CHANNEL_ID, name, importance).apply {
                description = descriptionText
                enableVibration(true)
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        totalPostedSeen.incrementAndGet()
        handleNotificationEvent(sbn, "POSTED")
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        totalRemovedSeen.incrementAndGet()
        // Procesar notificación cuando el usuario la desliza/borra de la barra de estado
        // Permite capturar transacciones bancarias durante pruebas o si llegaron antes de reconectar.
        // MovementHistoryManager evitará duplicados automáticamente si ya fue registrada o procesada.
        handleNotificationEvent(sbn, "REMOVED")
    }

    private fun handleNotificationEvent(sbn: StatusBarNotification?, eventType: String) {
        if (sbn == null) return

        val packageName = sbn.packageName ?: ""
        // Ignorar nuestras propias notificaciones para evitar bucles
        if (packageName == applicationContext.packageName) return

        // Ignorar notificaciones resumen de grupo de Android (evita disparar 2 veces por la misma notificación agrupada)
        val notifFlags = sbn.notification?.flags ?: 0
        if ((notifFlags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        // 1. FILTRADO ESTRICTO DE ORIGEN:
        val isFromBankApp = BANK_PACKAGES.any { packageName.contains(it, ignoreCase = true) } ||
                packageName.contains("rappi", ignoreCase = true) ||
                packageName.contains("nubank", ignoreCase = true) ||
                packageName.contains("nu.colombia", ignoreCase = true) ||
                packageName.contains("nu.production", ignoreCase = true) ||
                packageName.contains("bancolombia", ignoreCase = true) ||
                packageName.contains("nequi", ignoreCase = true) ||
                packageName.contains("davivienda", ignoreCase = true) ||
                packageName.contains("daviplata", ignoreCase = true) ||
                packageName.contains("lulobank", ignoreCase = true) ||
                packageName.contains("cajasocial", ignoreCase = true) ||
                packageName.contains("falabella", ignoreCase = true) ||
                packageName.contains("bcs", ignoreCase = true) ||
                packageName.contains("mercadopago", ignoreCase = true) ||
                packageName.contains("bbva", ignoreCase = true) ||
                packageName.contains("colpatria", ignoreCase = true) ||
                packageName.contains("bancodebogota", ignoreCase = true)

        val isFromSmsApp = SMS_PACKAGES.any { packageName.contains(it, ignoreCase = true) } ||
                packageName.contains("sms", ignoreCase = true) ||
                packageName.contains("mms", ignoreCase = true) ||
                packageName.contains("messaging", ignoreCase = true)

        if (!isFromBankApp && !isFromSmsApp) return

        val extras = sbn.notification?.extras ?: return
        val title = (extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()
            ?: extras.getString(Notification.EXTRA_TITLE)
            ?: extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()
            ?: "").trim()

        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString() ?: ""
        val infoText = extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString() ?: ""
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""

        val allBodyParts = mutableListOf<String>()
        if (bigText.isNotBlank()) allBodyParts.add(bigText)
        if (normalText.isNotBlank() && !allBodyParts.contains(normalText)) allBodyParts.add(normalText)
        if (summaryText.isNotBlank() && !allBodyParts.contains(summaryText)) allBodyParts.add(summaryText)
        if (infoText.isNotBlank() && !allBodyParts.contains(infoText)) allBodyParts.add(infoText)
        if (subText.isNotBlank() && !allBodyParts.contains(subText) && subText != title) allBodyParts.add(subText)
        if (textLines != null) {
            for (line in textLines) {
                val str = line?.toString()?.trim() ?: ""
                if (str.isNotBlank() && !allBodyParts.contains(str)) {
                    allBodyParts.add(str)
                }
            }
        }

        val postTime = sbn.postTime
        if (title.isBlank() && allBodyParts.isEmpty()) return

        val textToProcess = if (isFromBankApp) {
            allBodyParts.joinToString(" ").replace("\n", " ").trim()
        } else {
            if (textLines != null && textLines.isNotEmpty()) {
                textLines.last().toString().trim()
            } else {
                normalText.split("\n").filter { it.isNotBlank() }.lastOrNull()?.trim() ?: normalText.trim()
            }
        }

        // 2. FILTRADO DE CONTENIDO FINANCIERO Y SEGURIDAD:
        val lower = (title + " " + textToProcess).lowercase()

        // 2.0 Descarte preventivo de saldos informativos diarios (Caja Social, Bancolombia, etc.) y promociones
        if (isInformationalOrIgnored(lower)) {
            recordDiag("[$eventType] $packageName -> ign:info/promo")
            Log.i(TAG, "[$eventType] Notificación descartada por ser informativa de saldo, oferta o seguridad: '$title - $textToProcess'")
            return
        }
        if (isFromSmsApp) {
            // A. Debe mencionar explícitamente a un banco o billetera colombiana
            val mentionsBank = KNOWN_BANK_NAMES.any { lower.contains(it) }
            if (!mentionsBank) return

            // B. Descartar códigos OTP o claves dinámicas de seguridad
            val isOtp = lower.contains("codigo de seguridad") || lower.contains("código de seguridad") ||
                    lower.contains("clave dinamica") || lower.contains("clave dinámica") ||
                    lower.contains("tu codigo") || lower.contains("tu código") ||
                    lower.contains("no compartas") || lower.contains("verificacion") || lower.contains("verificación")
            if (isOtp) return

            // C. Descartar transacciones rechazadas o fallidas
            val isRejected = lower.contains("rechazado") || lower.contains("rechazada") ||
                    lower.contains("declinada") || lower.contains("declinado") ||
                    lower.contains("fallido") || lower.contains("fallida")
            if (isRejected) return

            // D. Debe tener palabras clave financieras
            val hasFinancialKeywords = lower.contains("$") || lower.contains("pago") ||
                    lower.contains("compra") || lower.contains("transfer") || lower.contains("aprobado") ||
                    lower.contains("debito") || lower.contains("credito") || lower.contains("abono") ||
                    lower.contains("envió") || lower.contains("envio") || lower.contains("envío") ||
                    lower.contains("recibiste") || lower.contains("sacaste") || lower.contains("retiro")
            if (!hasFinancialKeywords) return
        } else {
            // Para apps bancarias oficiales:
            val hasFinancialKeywords = lower.contains("$") || lower.contains("cop") ||
                    lower.contains("compra") || lower.contains("compraste") ||
                    lower.contains("envia") || lower.contains("envío") || lower.contains("envio") ||
                    lower.contains("envió") || lower.contains("transfer") ||
                    lower.contains("pagaste") || lower.contains("pago") || lower.contains("recibiste") ||
                    lower.contains("te transfirieron") || lower.contains("te pasaron") || lower.contains("pasó") ||
                    lower.contains("plata") || lower.contains("sacaste") || lower.contains("retiraste") ||
                    lower.contains("recarg") || lower.contains("bre-b") ||
                    lower.contains("aprob") || lower.contains("abono") || lower.contains("retiro") ||
                    lower.contains("transacc") || lower.contains("exitos") || lower.contains("gasto")
            if (!hasFinancialKeywords) return
        }
        Log.d(TAG, "[$eventType] Movimiento detectado ($packageName): $title -> $textToProcess")

        // 3. Procesar y extraer entidad, monto y concepto con el motor Go
        var bank = "Banco"
        var amount = 0.0
        var description = if (title.isNotBlank() && !title.all { it.isDigit() }) title else "Movimiento bancario"
        var txType = "debit"

        try {
            val parsedJson = Core.parseNotificationJSON(packageName, title, textToProcess, postTime)
            Log.d(TAG, "Parseo Go Core: $parsedJson")
            val obj = JSONObject(parsedJson)

            if (obj.optBoolean("isBalance", false) || obj.optBoolean("isIgnored", false) || obj.optString("txType") == "balance_digest" || obj.optBoolean("isInformational", false)) {
                Log.i(TAG, "Notificación informativa/descartada ($packageName): ${obj.optString("ignoreReason", "informativa")}. Ignorando.")
                return
            }

            bank = obj.optString("bank", "Banco")
            amount = obj.optDouble("amount", 0.0)
            val isNequiZeroAmtTx = bank.contains("Nequi", ignoreCase = true) && obj.optBoolean("parsed", false)

            // Una notificación se considera transacción si Go Core la parseó exitosamente con monto > 0
            // (o si es un envío confirmado de Nequi donde el push no incluye el monto numérico para que el usuario lo digite)
            if (!obj.optBoolean("parsed", false) || (amount <= 0.0 && !isNequiZeroAmtTx)) {
                recordDiag("[$eventType] $packageName -> no_parse(amt=$amount)")
                Log.i(TAG, "Notificación descartada: No contiene una transacción financiera válida (parsed=${obj.optBoolean("parsed", false)}, amount=$amount) en '$title - $textToProcess'.")
                return
            }

            description = obj.optString("description", description)
            txType = obj.optString("txType", "debit")
            recordDiag("[$eventType] $bank OK (${amount.toLong()} COP)")
        } catch (e: Throwable) {
            recordDiag("[$eventType] GoErr: ${e.message}")
            Log.e(TAG, "Error procesando con Go Core: ${e.message}", e)
            return
        }

        // 3.4. Validar monto para evitar falsos positivos de números de fecha o teléfono
        val fullCombinedText = "$title - $textToProcess"
        val hasExplicitCurrency = fullCombinedText.contains("$") || fullCombinedText.contains("COP", ignoreCase = true)
        if (amount > 50_000_000 || (amount > 10_000_000 && !hasExplicitCurrency)) {
            Log.w(TAG, "Monto sospechoso o fuera de rango ($amount COP) en '$fullCombinedText'. Ignorando para proteger integridad.")
            return
        }

        // 3.4.5. Deduplicación estricta por huella persistente de notificación Android (sbn.key + postTime + texto)
        // Evita que ACTIVE_SCAN al entrar a la app, onNotificationRemoved al deslizar, o actualizaciones del OS
        // vuelvan a disparar una notificación ya capturada (incluso si el usuario limpió el historial local).
        val notifFingerprint = "${sbn.key}|${postTime}|${fullCombinedText.lowercase().hashCode()}"
        val isBrandNewNotif = MovementHistoryManager.markNotificationFingerprintSeen(applicationContext, notifFingerprint)
        if (!isBrandNewNotif) {
            Log.d(TAG, "[$eventType] Notificación ya procesada anteriormente ($notifFingerprint). Omitiendo para evitar duplicado.")
            return
        }

        // 3.5. Registrar y persistir de inmediato en el historial de la app Kpital con su hora exacta de llegada
        val captureTimeMs = if (postTime > 0) postTime else System.currentTimeMillis()
        val movement = CapturedMovement(
            bank = bank,
            amount = amount,
            description = description,
            txType = txType,
            rawText = fullCombinedText,
            timestamp = captureTimeMs,
            status = MovementHistoryManager.STATUS_PENDING
        )
        val movementId = MovementHistoryManager.addMovement(applicationContext, movement)
        Log.d(TAG, "Movimiento guardado en historial local: id=$movementId, $bank, $amount COP, timestamp=$captureTimeMs, status=${movement.status}")

        // Si fue clasificado automáticamente como duplicado/descartado, no interrumpir con overlay ni notificación
        if (movement.status == MovementHistoryManager.STATUS_DISCARDED) {
            Log.d(TAG, "Notificación clasificada como duplicada/descartada. No se muestra overlay.")
            return
        }

        // Si provino de escaneo pasivo al abrir la app (ACTIVE_SCAN) o al deslizar la notificación (REMOVED),
        // se guarda silenciosamente en Pendientes sin volver a interrumpir con popups ni notificaciones repetidas.
        if (eventType != "POSTED") {
            Log.d(TAG, "[$eventType] Movimiento guardado silenciosamente en Pendientes sin popup intrusivo.")
            return
        }

        // 4. Determinar si el teléfono está bloqueado o con pantalla apagada para evitar doble disparo
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isScreenLockedOrOff = (km?.isKeyguardLocked == true) || (pm?.isInteractive == false)

        val canOverlay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }

        // Intent único y determinista por movementId para la notificación en la barra
        val targetIntent = Intent(this, PocketSelectorActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(PocketSelectorActivity.EXTRA_BANK, bank)
            putExtra(PocketSelectorActivity.EXTRA_AMOUNT, amount)
            putExtra(PocketSelectorActivity.EXTRA_DESC, description)
            putExtra(PocketSelectorActivity.EXTRA_TX_TYPE, txType)
            putExtra(PocketSelectorActivity.EXTRA_RAW_TEXT, fullCombinedText)
            putExtra(PocketSelectorActivity.EXTRA_MOVEMENT_ID, movementId)
            putExtra(PocketSelectorActivity.EXTRA_TIMESTAMP, captureTimeMs)
        }

        val notifId = movementId.hashCode()
        val pendingIntent = PendingIntent.getActivity(
            this,
            notifId,
            targetIntent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )

        val amountStr = if (amount > 0) String.format("$%,.0f COP", amount) else "Monto por definir"
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        if (!isScreenLockedOrOff && canOverlay) {
            // Pantalla desbloqueada: mostrar ÚNICAMENTE el overlay flotante inmediato + acceso silencioso de respaldo en barra
            Log.d(TAG, "Pantalla desbloqueada: mostrando PocketOverlayManager para $bank ($amount COP)...")
            PocketOverlayManager.show(
                context = this,
                bank = bank,
                initialAmount = amount,
                desc = description,
                txType = txType,
                rawText = fullCombinedText,
                movementId = movementId,
                timestampMs = captureTimeMs
            )

            val quietNotif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("⚡ Registrar en Kpital: $bank")
                .setContentText("$amountStr - $description")
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            notificationManager.notify(notifId, quietNotif)
        } else {
            // Pantalla bloqueada o sin permiso overlay: mostrar UNA SOLA notificación limpia (sin doble overlay/FullScreenIntent)
            Log.d(TAG, "Pantalla bloqueada o sin overlay: emitiendo notificación única ($notifId) para $bank ($amount COP)")
            val lockNotif = NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("⚡ Registrar en Kpital: $bank")
                .setContentText("$amountStr - $description")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .build()
            notificationManager.notify(notifId, lockNotif)
        }
    }
}
