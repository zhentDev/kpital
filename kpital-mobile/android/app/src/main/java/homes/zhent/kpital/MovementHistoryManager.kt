package homes.zhent.kpital

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Representa un movimiento bancario interceptado desde notificaciones push o SMS.
 */
data class CapturedMovement(
    val id: String = UUID.randomUUID().toString(),
    val bank: String,
    val amount: Double,
    val description: String,
    val txType: String = "debit", // "debit" o "credit"
    val rawText: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    var status: String = MovementHistoryManager.STATUS_PENDING,
    var pocketName: String? = null,
    var completedAt: Long? = null
) {
    fun toJson(): JSONObject {
        return JSONObject().apply {
            put("id", id)
            put("bank", bank)
            put("amount", amount)
            put("description", description)
            put("txType", txType)
            put("rawText", rawText)
            put("timestamp", timestamp)
            put("status", status)
            put("pocketName", pocketName ?: JSONObject.NULL)
            put("completedAt", completedAt ?: JSONObject.NULL)
        }
    }

    companion object {
        fun fromJson(json: JSONObject): CapturedMovement {
            val rawAmt = json.optDouble("amount", 0.0)
            return CapturedMovement(
                id = json.optString("id", UUID.randomUUID().toString()),
                bank = json.optString("bank", "Banco"),
                amount = MovementHistoryManager.sanitizeStoredAmount(rawAmt),
                description = json.optString("description", "Movimiento bancario"),
                txType = json.optString("txType", "debit"),
                rawText = json.optString("rawText", ""),
                timestamp = json.optLong("timestamp", System.currentTimeMillis()),
                status = json.optString("status", MovementHistoryManager.STATUS_PENDING),
                pocketName = if (json.isNull("pocketName")) null else json.optString("pocketName"),
                completedAt = if (json.isNull("completedAt")) null else json.optLong("completedAt")
            )
        }
    }
}

/**
 * MovementHistoryManager:
 * Gestor singleton y thread-safe para persistir el historial completo de movimientos
 * capturados por Kpital Mobile en SharedPreferences mediante JSON nativo.
 *
 * Permite que ninguna notificación o gasto se pierda si el usuario no pudo atender
 * el diálogo flotante de inmediato, permitiendo completarlo en cualquier momento
 * con un solo clic.
 */
object MovementHistoryManager {

    private const val TAG = "MovementHistory"
    private const val PREFS_NAME = "kpital_captured_movements_prefs"
    private const val KEY_MOVEMENTS = "captured_movements_json"
    private const val KEY_SEEN_NOTIF_KEYS = "seen_notification_fingerprints_json"
    private const val MAX_HISTORY_ITEMS = 150
    private const val MAX_SEEN_KEYS = 250

    const val STATUS_PENDING = "PENDING"
    const val STATUS_COMPLETED = "COMPLETED"
    const val STATUS_DISCARDED = "DISCARDED"

    private val lock = ReentrantLock()
    private val versionCounter = AtomicLong(0L)

    fun getHistoryVersion(): Long = versionCounter.get()

    // Listener opcional para notificar a la UI en tiempo real
    @Volatile
    private var historyChangeListener: (() -> Unit)? = null

    fun setOnHistoryChangeListener(listener: (() -> Unit)?) {
        historyChangeListener = listener
    }

    /**
     * Corrige y auto-sana montos en pesos colombianos (COP).
     * En Colombia no existen los centavos. Si un monto guardado está entre 0 y 1000
     * y tiene parte decimal no nula (ej. 24.845), fue debido a un parsing de separador
     * de miles '.' como punto decimal inglés. Se multiplica por 1000 y se redondea a 24845.
     */
    fun sanitizeStoredAmount(amount: Double): Double {
        return if (amount > 0.0 && amount < 1000.0 && (amount % 1.0 != 0.0)) {
            Math.round(amount * 1000.0).toDouble()
        } else {
            amount
        }
    }

    /**
     * Parsea montos en formato colombiano (ej. 24.845,00 o 24.845 o $ 24.845 o 7.200)
     * evitando que 24.845 sea interpretado como 24 punto 845 (que redondearía a 25 pesos).
     */
    fun parseAmount(raw: String?): Double {
        if (raw == null) return 0.0
        var s = raw.replace("$", "").replace("COP", "", ignoreCase = true).trim()
        if (s.isBlank()) return 0.0
        s = s.replace(Regex("[^0-9.,]"), "")
        val hasDot = s.contains(".")
        val hasComma = s.contains(",")
        val clean = when {
            hasDot && hasComma -> {
                val lastDot = s.lastIndexOf(".")
                val lastComma = s.lastIndexOf(",")
                if (lastComma > lastDot) {
                    s.replace(".", "").replace(",", ".")
                } else {
                    s.replace(",", "")
                }
            }
            hasDot && !hasComma -> {
                val parts = s.split(".")
                if (parts.size > 2 || (parts.size == 2 && parts[1].length == 3)) {
                    s.replace(".", "")
                } else {
                    s
                }
            }
            hasComma && !hasDot -> {
                val parts = s.split(",")
                if (parts.size == 2 && (parts[1].length == 1 || parts[1].length == 2)) {
                    "${parts[0]}.${parts[1]}"
                } else {
                    s.replace(",", "")
                }
            }
            else -> s
        }
        val parsed = clean.toDoubleOrNull() ?: 0.0
        return sanitizeStoredAmount(parsed)
    }

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    /**
     * Marca una huella de notificación de Android (sbn.key + postTime) como ya procesada de forma persistente.
     * Retorna true si es NUEVA (no vista antes) y false si ya fue procesada previamente
     * (incluso si el usuario eliminó o limpió el historial local).
     */
    fun markNotificationFingerprintSeen(context: Context, fingerprint: String): Boolean {
        if (fingerprint.isBlank()) return true
        return lock.withLock {
            val prefs = getPrefs(context)
            val raw = prefs.getString(KEY_SEEN_NOTIF_KEYS, "[]") ?: "[]"
            val seenList = mutableListOf<String>()
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val item = arr.optString(i, "")
                    if (item.isNotBlank()) seenList.add(item)
                }
            } catch (_: Exception) {
            }
            if (seenList.contains(fingerprint)) {
                return@withLock false
            }
            seenList.add(0, fingerprint)
            val trimmed = if (seenList.size > MAX_SEEN_KEYS) seenList.take(MAX_SEEN_KEYS) else seenList
            val outArr = JSONArray()
            trimmed.forEach { outArr.put(it) }
            prefs.edit().putString(KEY_SEEN_NOTIF_KEYS, outArr.toString()).apply()
            true
        }
    }

    /**
     * Crea una copia fresca en estado PENDING a partir de un movimiento existente del historial
     * (registrado o descartado) para volver a registrarlo en Kpital sin pasar por el filtro anti-duplicados.
     */
    fun duplicateForReregistration(context: Context, original: CapturedMovement): CapturedMovement {
        return lock.withLock {
            val list = loadMovementsInternal(context).toMutableList()
            val copy = CapturedMovement(
                id = UUID.randomUUID().toString(),
                bank = original.bank,
                amount = sanitizeStoredAmount(original.amount),
                description = original.description,
                txType = original.txType,
                rawText = original.rawText,
                timestamp = System.currentTimeMillis(),
                status = STATUS_PENDING,
                pocketName = null,
                completedAt = null
            )
            list.add(0, copy)
            val toSave = if (list.size > MAX_HISTORY_ITEMS) list.take(MAX_HISTORY_ITEMS) else list
            saveMovementsInternal(context, toSave)
            notifyChanged()
            copy
        }
    }

    /**
     * Guarda un movimiento en el historial (LIFO).
     * Si detecta que es duplicado (mismo texto en 24h o mismo banco y monto en 15m),
     * lo clasifica automáticamente como STATUS_DISCARDED para no interrumpir al usuario,
     * pero permitiendo que el usuario lo rectifique en cualquier momento.
     * Retorna el id del movimiento guardado.
     */
    fun addMovement(context: Context, movement: CapturedMovement): String {
        return lock.withLock {
            val list = loadMovementsInternal(context).toMutableList()

            // Filtro anti-duplicados inteligente
            val existingMatch = list.firstOrNull {
                (it.rawText.isNotBlank() && it.rawText.equals(movement.rawText, ignoreCase = true) &&
                        kotlin.math.abs(it.timestamp - movement.timestamp) < 86_400_000L) ||
                (it.bank.equals(movement.bank, ignoreCase = true) &&
                        kotlin.math.abs(it.amount - movement.amount) < 0.01 &&
                        it.amount > 0 &&
                        kotlin.math.abs(it.timestamp - movement.timestamp) < 900_000L)
            }

            if (existingMatch != null) {
                Log.d(TAG, "Notificación ya registrada previamente (${existingMatch.status}) para ${movement.bank} ($${movement.amount}). Evitando duplicado.")
                movement.status = STATUS_DISCARDED
                return@withLock existingMatch.id
            }

            list.add(0, movement)

            // Limitar tamaño máximo para proteger memoria y almacenamiento
            if (list.size > MAX_HISTORY_ITEMS) {
                val trimmed = list.take(MAX_HISTORY_ITEMS)
                saveMovementsInternal(context, trimmed)
            } else {
                saveMovementsInternal(context, list)
            }

            notifyChanged()
            movement.id
        }
    }

    /**
     * Retorna todos los movimientos registrados ordenados de más reciente a más antiguo.
     */
    fun getMovements(context: Context): List<CapturedMovement> {
        return lock.withLock {
            loadMovementsInternal(context)
        }
    }

    /**
     * Obtiene un movimiento específico por su identificador único.
     */
    fun getMovementById(context: Context, id: String): CapturedMovement? {
        return lock.withLock {
            loadMovementsInternal(context).firstOrNull { it.id == id }
        }
    }

    /**
     * Actualiza el estado de un movimiento (ej. a COMPLETED cuando se le asigna cajita).
     */
    fun updateMovementStatus(
        context: Context,
        id: String,
        newStatus: String,
        pocketName: String? = null,
        newAmount: Double? = null
    ) {
        lock.withLock {
            val list = loadMovementsInternal(context).toMutableList()
            val index = list.indexOfFirst { it.id == id }
            if (index != -1) {
                val current = list[index]
                val effectiveAmount = if (newAmount != null && newAmount > 0) {
                    sanitizeStoredAmount(newAmount)
                } else {
                    current.amount
                }
                val updated = current.copy(
                    status = newStatus,
                    pocketName = pocketName ?: current.pocketName,
                    amount = effectiveAmount,
                    completedAt = if (newStatus == STATUS_COMPLETED) System.currentTimeMillis() else current.completedAt
                )
                list[index] = updated
                saveMovementsInternal(context, list)
                Log.d(TAG, "Movimiento $id actualizado a $newStatus (Cajita: $pocketName, Monto: $effectiveAmount)")
                KpitalNotificationListener.cancelMovementNotification(context, id)
                notifyChanged()
            }
        }
    }

    /**
     * Elimina un movimiento individual del historial.
     */
    fun deleteMovement(context: Context, id: String) {
        lock.withLock {
            val list = loadMovementsInternal(context).toMutableList()
            val removed = list.removeAll { it.id == id }
            if (removed) {
                saveMovementsInternal(context, list)
                KpitalNotificationListener.cancelMovementNotification(context, id)
                notifyChanged()
            }
        }
    }

    /**
     * Marca un movimiento como descartado/rechazado.
     */
    fun discardMovement(context: Context, id: String) {
        updateMovementStatus(context, id, STATUS_DISCARDED)
    }

    /**
     * Rectifica un movimiento descartado o duplicado, devolviéndolo a estado PENDING.
     */
    fun restoreMovement(context: Context, id: String) {
        updateMovementStatus(context, id, STATUS_PENDING)
    }

    /**
     * Elimina permanentemente todos los movimientos que están en la pestaña Descartadas.
     */
    fun clearDiscardedMovements(context: Context): Int {
        return lock.withLock {
            val current = loadMovementsInternal(context)
            val toRemove = current.filter { it.status == STATUS_DISCARDED }
            toRemove.forEach { KpitalNotificationListener.cancelMovementNotification(context, it.id) }
            val remaining = current.filter { it.status != STATUS_DISCARDED }
            saveMovementsInternal(context, remaining)
            notifyChanged()
            toRemove.size
        }
    }

    /**
     * Elimina permanentemente todos los movimientos pendientes / aplazados.
     */
    fun clearPendingMovements(context: Context): Int {
        return lock.withLock {
            val current = loadMovementsInternal(context)
            val toRemove = current.filter { it.status == STATUS_PENDING }
            toRemove.forEach { KpitalNotificationListener.cancelMovementNotification(context, it.id) }
            val remaining = current.filter { it.status != STATUS_PENDING }
            saveMovementsInternal(context, remaining)
            notifyChanged()
            toRemove.size
        }
    }

    /**
     * Elimina de golpe todos los movimientos pendientes/aplazados y descartados,
     * conservando intactos los ya registrados.
     */
    fun clearPendingAndDiscarded(context: Context): Pair<Int, Int> {
        return lock.withLock {
            val current = loadMovementsInternal(context)
            val pendingToRemove = current.filter { it.status == STATUS_PENDING }
            val discardedToRemove = current.filter { it.status == STATUS_DISCARDED }
            pendingToRemove.forEach { KpitalNotificationListener.cancelMovementNotification(context, it.id) }
            discardedToRemove.forEach { KpitalNotificationListener.cancelMovementNotification(context, it.id) }
            val remaining = current.filter { it.status != STATUS_PENDING && it.status != STATUS_DISCARDED }
            saveMovementsInternal(context, remaining)
            notifyChanged()
            Pair(pendingToRemove.size, discardedToRemove.size)
        }
    }

    /**
     * Elimina únicamente los movimientos que ya fueron completados,
     * conservando los pendientes para que no se pierdan.
     */
    fun clearCompletedMovements(context: Context): Int {
        return lock.withLock {
            val current = loadMovementsInternal(context)
            val toRemove = current.filter { it.status == STATUS_COMPLETED }
            val remaining = current.filter { it.status != STATUS_COMPLETED }
            saveMovementsInternal(context, remaining)
            notifyChanged()
            toRemove.size
        }
    }

    /**
     * Limpia completamente el historial.
     */
    fun clearAll(context: Context) {
        lock.withLock {
            saveMovementsInternal(context, emptyList())
            notifyChanged()
        }
    }

    private fun loadMovementsInternal(context: Context): List<CapturedMovement> {
        val raw = getPrefs(context).getString(KEY_MOVEMENTS, "[]") ?: "[]"
        return try {
            val array = JSONArray(raw)
            val result = mutableListOf<CapturedMovement>()
            var hadRepairs = false
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val originalAmt = obj.optDouble("amount", 0.0)
                val movement = CapturedMovement.fromJson(obj)
                if (movement.amount != originalAmt) {
                    hadRepairs = true
                }
                result.add(movement)
            }
            if (hadRepairs) {
                saveMovementsInternal(context, result)
                Log.i(TAG, "Historial auto-sanado exitosamente: montos decimales COP corregidos a enteros.")
            }
            result
        } catch (e: Exception) {
            Log.e(TAG, "Error cargando historial de movimientos: ${e.message}", e)
            emptyList()
        }
    }

    private fun saveMovementsInternal(context: Context, list: List<CapturedMovement>) {
        try {
            val array = JSONArray()
            list.forEach { array.put(it.toJson()) }
            getPrefs(context).edit().putString(KEY_MOVEMENTS, array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Error guardando historial de movimientos: ${e.message}", e)
        }
    }

    private fun notifyChanged() {
        versionCounter.incrementAndGet()
        try {
            historyChangeListener?.invoke()
        } catch (e: Exception) {
            Log.w(TAG, "Error invocando historyChangeListener: ${e.message}")
        }
    }
}
