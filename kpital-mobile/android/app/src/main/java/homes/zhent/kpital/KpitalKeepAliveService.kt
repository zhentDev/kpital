package homes.zhent.kpital

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat

/**
 * KpitalKeepAliveService:
 * Servicio silencioso en primer plano (specialUse) diseñado específicamente para impedir que
 * capas OEM agresivas (como TECNO HiOS Phone Master / Power Marathon / Xiaomi MIUI)
 * congelen o cierren Kpital Mobile en segundo plano y rompan KpitalNotificationListener.
 *
 * - Notificación de importancia mínima (sin sonido, sin vibración, sin popup intrusivo).
 * - Watchdog ligero cada 3 minutos y al encender pantalla para vigilar el enlace OS.
 * - Auto-resucitación segura si el usuario cierra la app desde Recientes (onTaskRemoved).
 */
class KpitalKeepAliveService : Service() {

    companion object {
        private const val TAG = "KpitalKeepAlive"
        private const val CHANNEL_ID = "kpital_keepalive_silent"
        private const val NOTIFICATION_ID = 9001
        private const val WATCHDOG_INTERVAL_MS = 180_000L // 3 minutos

        @Volatile
        var isRunning: Boolean = false
            private set

        fun startIfPermitted(context: Context) {
            val appCtx = context.applicationContext
            try {
                val intent = Intent(appCtx, KpitalKeepAliveService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(intent)
                } else {
                    appCtx.startService(intent)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "No se pudo iniciar KpitalKeepAliveService (posible restricción background Android 15): ${t.message}")
            }
        }

        fun refreshStatusNotification(context: Context) {
            if (!isRunning) return
            try {
                val appCtx = context.applicationContext
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
                nm.notify(NOTIFICATION_ID, buildStatusNotification(appCtx))
            } catch (_: Throwable) {
            }
        }

        private fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                    val channel = NotificationChannel(
                        CHANNEL_ID,
                        "Motor Bancario Activo (Silencioso)",
                        NotificationManager.IMPORTANCE_MIN
                    ).apply {
                        description = "Mantiene activo el motor de lectura bancaria para evitar cierres en TECNO / Android 15."
                        setShowBadge(false)
                        enableLights(false)
                        enableVibration(false)
                        setSound(null, null)
                        lockscreenVisibility = Notification.VISIBILITY_SECRET
                    }
                    nm.createNotificationChannel(channel)
                }
            }
        }

        private fun buildStatusNotification(context: Context): Notification {
            ensureChannel(context)
            val isConnected = KpitalNotificationListener.isConnected
            val hasPerm = KpitalNotificationListener.isNotificationAccessGranted(context)

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (!isConnected || !hasPerm) {
                    putExtra("OPEN_SETTINGS", true)
                }
            }
            val pi = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val (title, text) = when {
                isConnected -> "🟢 Kpital activo · Escuchando bancos" to "Protección anti-cierre activa en segundo plano"
                hasPerm -> "🟡 Kpital reconectando motor bancario" to "Toca aquí para verificar el enlace de notificaciones"
                else -> "⚠️ Falta permiso de notificaciones" to "Toca para activar Acceso a Notificaciones"
            }

            return NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text)
                .setPriority(NotificationCompat.PRIORITY_MIN)
                .setSilent(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
                .setContentIntent(pi)
                .build()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var screenReceiver: BroadcastReceiver? = null

    private val watchdogRunnable = object : Runnable {
        override fun run() {
            try {
                checkAndHealListener("watchdog")
            } catch (_: Throwable) {
            }
            handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        promoteToForeground()
        registerScreenOnReceiver()
        handler.removeCallbacks(watchdogRunnable)
        handler.postDelayed(watchdogRunnable, 15_000L)
        Log.i(TAG, "🟢 KpitalKeepAliveService iniciado en primer plano (specialUse)")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning = true
        promoteToForeground()
        checkAndHealListener("start")
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        Log.i(TAG, "App deslizada de Recientes: programando reactivación silenciosa...")
        try {
            val restartIntent = Intent(applicationContext, KpitalKeepAliveService::class.java)
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    applicationContext,
                    9002,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    applicationContext,
                    9002,
                    restartIntent,
                    PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            am?.set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 2000L, pi)
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudo programar auto-reinicio tras onTaskRemoved: ${t.message}")
        }
    }

    override fun onDestroy() {
        isRunning = false
        handler.removeCallbacks(watchdogRunnable)
        try {
            screenReceiver?.let { unregisterReceiver(it) }
        } catch (_: Throwable) {
        }
        screenReceiver = null
        Log.w(TAG, "KpitalKeepAliveService detenido")
        super.onDestroy()
    }

    private fun promoteToForeground() {
        try {
            val notif = buildStatusNotification(applicationContext)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notif)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error promoviendo KpitalKeepAliveService a foreground: ${t.message}")
        }
    }

    private fun registerScreenOnReceiver() {
        try {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == Intent.ACTION_SCREEN_ON || intent?.action == Intent.ACTION_USER_PRESENT) {
                        checkAndHealListener("screen_on")
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(receiver, filter)
            }
            screenReceiver = receiver
        } catch (t: Throwable) {
            Log.w(TAG, "No se pudo registrar screenReceiver: ${t.message}")
        }
    }

    private fun checkAndHealListener(trigger: String) {
        val appCtx = applicationContext
        val hasPerm = KpitalNotificationListener.isNotificationAccessGranted(appCtx)
        if (hasPerm && !KpitalNotificationListener.isConnected) {
            Log.d(TAG, "[$trigger] Listener desconectado con permiso activo; solicitando requestRebind...")
            KpitalNotificationListener.requestRebindIfDisconnected(appCtx, forceRebind = false)
        }
        refreshStatusNotification(appCtx)
    }
}
