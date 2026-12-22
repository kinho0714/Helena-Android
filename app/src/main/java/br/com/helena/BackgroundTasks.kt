package br.com.helena

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

internal enum class WorkKind { TRANSFER, COMPUTE }
internal enum class WorkStatus(val label: String) {
    RUNNING("Em execução"), PAUSED("Pausada"), DONE("Concluída"), CANCELLED("Cancelada"),
    FAILED("Falhou"), MANUAL("Aguardando intervenção")
}

internal data class WorkRecord(
    val id: String, val title: String, val kind: WorkKind, val status: WorkStatus,
    val detail: String, val done: Long = 0, val total: Long = 0,
    val updated: Long = System.currentTimeMillis()
) {
    fun encode() = JSONObject().put("id", id).put("title", title).put("kind", kind.name)
        .put("status", status.name).put("detail", detail).put("done", done).put("total", total).put("updated", updated)

    companion object {
        fun decode(value: JSONObject): WorkRecord {
            val status = WorkStatus.valueOf(value.getString("status"))
            return WorkRecord(value.getString("id"), value.getString("title"), WorkKind.valueOf(value.getString("kind")),
                if (status == WorkStatus.RUNNING) WorkStatus.PAUSED else status,
                if (status == WorkStatus.RUNNING) "Execução interrompida. Confira a retomada." else value.getString("detail"),
                value.optLong("done"), value.optLong("total"), value.getLong("updated"))
        }
    }
}

internal data class WorkOutcome(val status: WorkStatus = WorkStatus.DONE, val detail: String = "Concluída")

internal class BackgroundTasks private constructor(private val app: Context) {
    private val prefs = app.getSharedPreferences("background-jobs-v1", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val state = mutableStateMapOf<String, WorkRecord>()
    private val active = mutableMapOf<String, Job>()
    private val services = mutableMapOf<WorkKind, CompletableDeferred<Unit>>()
    private val requestedStops = mutableMapOf<String, WorkStatus>()
    private val notificationTimes = mutableMapOf<WorkKind, Long>()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val records get() = state.values.sortedByDescending(WorkRecord::updated)
    fun record(id: String) = state[id]
    // Só conta como em execução quando há um job ativo; registros órfãos não bloqueiam novas tarefas.
    fun running(kind: WorkKind) = records.filter { it.kind == kind && it.status == WorkStatus.RUNNING && it.id in active }
    fun isRunning(id: String) = state[id]?.status == WorkStatus.RUNNING && id in active

    /** Converte em pausa qualquer registro "em execução" sem job ativo (processo reaproveitado ou falha interna). */
    fun reconcile() {
        val orphans = orphanedRecords(state.values.toList(), active.keys)
        if (orphans.isEmpty()) return
        orphans.forEach { state[it.id] = it.copy(status = WorkStatus.PAUSED, detail = OrphanDetail, updated = System.currentTimeMillis()) }
        save()
    }

    init {
        runCatching {
            val values = JSONArray(prefs.getString("items", "[]"))
            repeat(values.length()) {
                val row = WorkRecord.decode(values.getJSONObject(it))
                state[row.id] = row
            }
        }
    }

    private fun save() {
        records.filter { workHistoryRemovable(it.status) }.drop(60).forEach { state.remove(it.id) }
        prefs.edit().putString("items", JSONArray(records.map(WorkRecord::encode)).toString()).apply()
    }

    fun start(id: String, title: String, kind: WorkKind, block: suspend (WorkProgress) -> WorkOutcome): Job? {
        reconcile()
        if (id in active || (kind == WorkKind.COMPUTE && running(kind).isNotEmpty())) return null
        val serviceClass = if (kind == WorkKind.TRANSFER) TransferWorkService::class.java else ComputeWorkService::class.java
        val old = state[id]
        val canResume = old?.status in setOf(WorkStatus.PAUSED, WorkStatus.FAILED, WorkStatus.MANUAL)
        state[id] = WorkRecord(id, title, kind, WorkStatus.RUNNING, "Preparando",
            if (canResume) old?.done ?: 0 else 0, if (canResume) old?.total ?: 0 else 0)
        save()
        val ready = services.getOrPut(kind) { CompletableDeferred() }
        val request = Intent(app, serviceClass)
        try {
            ContextCompat.startForegroundService(app, request)
        } catch (_: RuntimeException) {
            state[id] = state.getValue(id).copy(status = WorkStatus.PAUSED, detail = "Abra a laCreme para retomar.")
            save()
            return null
        }
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            var serviceReady = false
            val result = try {
                withTimeout(ServiceWaitMs) { ready.await() }
                serviceReady = true
                block(WorkProgress(this@BackgroundTasks, id))
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                // Prazo esgotado não é pausa pedida pelo usuário: diferencia serviço não liberado de tempo interno.
                val requested = requestedStops.remove(id)
                when {
                    requested != null -> WorkOutcome(requested, if (requested == WorkStatus.CANCELLED) "Cancelada" else "Pausada. O que foi salvo pode ser retomado.")
                    !serviceReady -> WorkOutcome(WorkStatus.PAUSED, ServiceWaitDetail)
                    else -> WorkOutcome(WorkStatus.FAILED, "Uma etapa excedeu o tempo máximo. O que foi salvo pode ser retomado.")
                }
            } catch (cancelled: CancellationException) {
                val status = requestedStops.remove(id) ?: WorkStatus.PAUSED
                WorkOutcome(status, if (status == WorkStatus.CANCELLED) "Cancelada" else "Pausada. O que foi salvo pode ser retomado.")
            } catch (failure: Exception) {
                WorkOutcome(WorkStatus.FAILED, sanitizeWorkDetails(failure.message ?: "Não foi possível concluir."))
            }
            val current = state.getValue(id)
            state[id] = current.copy(status = result.status, detail = sanitizeWorkDetails(result.detail), updated = System.currentTimeMillis())
            active.remove(id)
            save()
            publishStatus(state.getValue(id))
            if (running(kind).isEmpty()) {
                services.remove(kind)
                app.stopService(request)
            } else refresh(kind, true)
        }
        active[id] = job
        job.start()
        return job
    }

    private var hiddenOffice by mutableStateOf(prefs.getStringSet("hidden-office", emptySet()).orEmpty())
    fun officeVisible(id: String) = id !in hiddenOffice

    fun removeHistory(ids: Set<String>, office: List<DelegationTask>) {
        val removed = records.filter { it.id in ids && workHistoryRemovable(it.status) && it.id !in active }
        removed.forEach {
            state.remove(it.id)
            manager?.cancel("lacreme:${it.id}", 1207)
        }
        hiddenOffice = hiddenOffice + office.filter {
            "office-task:${it.id}" in ids && it.state in setOf(DelegationState.DONE, DelegationState.CANCELLED)
        }.map { it.id }
        prefs.edit().putStringSet("hidden-office", hiddenOffice).apply()
        save()
    }

    fun report(id: String, detail: String, done: Long, total: Long) {
        val current = state[id]?.takeIf { it.status == WorkStatus.RUNNING } ?: return
        state[id] = current.copy(detail = sanitizeWorkDetails(detail), done = done, total = total, updated = System.currentTimeMillis())
        save()
        refresh(current.kind)
    }

    fun note(id: String, title: String, status: WorkStatus, detail: String, done: Long? = null, total: Long? = null) {
        require(status != WorkStatus.RUNNING)
        val old = state[id]
        state[id] = WorkRecord(id, title, WorkKind.TRANSFER, status, sanitizeWorkDetails(detail),
            done ?: old?.done ?: 0L, total ?: old?.total ?: 0L)
        save()
    }

    fun stop(id: String, cancel: Boolean) {
        val desired = if (cancel) WorkStatus.CANCELLED else WorkStatus.PAUSED
        active[id]?.let { task -> requestedStops[id] = desired; task.cancel(); return }
        if (cancel) state[id]?.takeIf { it.status in setOf(WorkStatus.PAUSED, WorkStatus.MANUAL, WorkStatus.FAILED) }?.let {
            state[id] = it.copy(status = desired, detail = "Cancelada")
            save()
        }
    }

    fun stopKind(kind: WorkKind) = running(kind).forEach { stop(it.id, false) }

    fun attached(kind: WorkKind) {
        services.getOrPut(kind) { CompletableDeferred() }.complete(Unit)
    }

    fun detached(kind: WorkKind) {
        services.remove(kind)
        stopKind(kind)
    }

    private fun refresh(kind: WorkKind, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (force || now - (notificationTimes[kind] ?: 0) >= 800) {
            notificationTimes[kind] = now
            manager?.notify(notificationId(kind), notification(kind))
        }
    }

    fun notificationId(kind: WorkKind) = 1204 + kind.ordinal

    private fun publishStatus(row: WorkRecord) {
        val target = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open-activities", true)
        val open = PendingIntent.getActivity(app, 131, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(app, "lacreme-activities")
            .setSmallIcon(android.R.drawable.stat_notify_more)
            .setContentTitle(row.title).setContentText(row.status.label)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true).build()
        runCatching { manager?.notify("lacreme:${row.id}", 1207, notification) }
    }

    fun notification(kind: WorkKind): Notification {
        manager?.createNotificationChannel(NotificationChannel("lacreme-activities", "Atividades da laCreme",
            NotificationManager.IMPORTANCE_LOW))
        val rows = running(kind)
        val row = rows.firstOrNull()
        val target = Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("open-activities", true)
        val open = PendingIntent.getActivity(app, 131, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = Notification.Builder(app, "lacreme-activities")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(row?.title ?: "Atividades da laCreme")
            .setContentText(if (rows.size > 1) "${rows.size} atividades · ${row?.detail}" else row?.detail ?: "Preparando")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open)
        if (row != null) {
            val progress = if (row.total > 0) (row.done.coerceIn(0, row.total) * 100 / row.total).toInt() else 0
            builder.setProgress(100, progress, row.total <= 0)
            val serviceClass = if (kind == WorkKind.TRANSFER) TransferWorkService::class.java else ComputeWorkService::class.java
            listOf(false, true).forEach { cancel ->
                val command = Intent(app, serviceClass).setAction(if (cancel) "cancel" else "pause").putExtra("id", row.id)
                val action = PendingIntent.getService(app, notificationId(kind) * 10 + if (cancel) 1 else 0,
                    command, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                builder.addAction(Notification.Action.Builder(null, if (cancel) "Cancelar" else "Pausar", action).build())
            }
        }
        return builder.build()
    }

    companion object {
        // Only the application context is retained across activity recreation.
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile private var singleton: BackgroundTasks? = null
        fun get(context: Context): BackgroundTasks = singleton ?: synchronized(this) {
            singleton ?: BackgroundTasks(context.applicationContext).also { singleton = it }
        }
    }
}

internal fun sanitizeWorkDetails(text: String) = text.replace(Regex("https?://\\S+"), "[endereço privado]").take(160)
    .let { if (containsCredential(it)) "Consulte a configuração da atividade." else it }

internal class WorkProgress(private val tasks: BackgroundTasks, private val id: String) {
    fun update(detail: String, done: Long = 0, total: Long = 0) = tasks.report(id, detail, done, total)
}

abstract class LaCremeWorkService : Service() {
    internal abstract val kind: WorkKind
    private lateinit var tasks: BackgroundTasks
    private var wake: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onCreate() {
        super.onCreate()
        tasks = BackgroundTasks.get(this)
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                val type = if (kind == WorkKind.TRANSFER) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    else if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                startForeground(tasks.notificationId(kind), tasks.notification(kind), type)
            } else startForeground(tasks.notificationId(kind), tasks.notification(kind))
        } catch (_: RuntimeException) {
            tasks.stopKind(kind)
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (wake?.isHeld != true) {
            wake = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "laCreme:visible-work")
                ?.apply { setReferenceCounted(false) }
            wake?.acquire(WakeLockMs)
            renewer.removeCallbacksAndMessages(null)
            renewer.postDelayed(::renewWake, WakeRenewMs)
        }
        tasks.attached(kind)
        if (intent?.action in setOf("pause", "cancel")) intent?.getStringExtra("id")?.let {
            tasks.stop(it, intent.action == "cancel")
        }
        if (tasks.running(kind).isEmpty()) stopSelf(startId)
        return START_NOT_STICKY
    }
    override fun onTimeout(startId: Int, fgsType: Int) {
        tasks.stopKind(kind)
        stopSelf(startId)
    }
    // Execuções longas, como benchmarks em sequência, passavam dos 60 min do wake lock e o aparelho dormia.
    private val renewer = android.os.Handler(android.os.Looper.getMainLooper())
    private fun renewWake() {
        val lock = wake ?: return
        if (!wakeShouldRenew(tasks.running(kind).size)) return
        lock.acquire(WakeLockMs)
        renewer.postDelayed(::renewWake, WakeRenewMs)
    }
    override fun onDestroy() {
        renewer.removeCallbacksAndMessages(null)
        tasks.detached(kind)
        wake?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}

internal const val WakeLockMs = 60 * 60 * 1000L
internal const val WakeRenewMs = 50 * 60 * 1000L
internal fun wakeShouldRenew(runningInKind: Int) = runningInKind > 0

class TransferWorkService : LaCremeWorkService() { internal override val kind = WorkKind.TRANSFER }
class ComputeWorkService : LaCremeWorkService() { internal override val kind = WorkKind.COMPUTE }


internal fun workHistoryRemovable(status: WorkStatus) =
    status in setOf(WorkStatus.DONE, WorkStatus.CANCELLED)

// Espera pelo serviço em primeiro plano. Em aparelhos de entrada, o Android pode levar mais de 8 s sob carga.
internal const val ServiceWaitMs = 15_000L
internal const val ServiceWaitDetail = "O Android não liberou a execução em segundo plano a tempo. Toque em Retomar com a laCreme aberta."
internal const val OrphanDetail = "Execução sem atividade ativa. Confira o resultado salvo e retome."

// Uma etapa local tem prazo nativo de 90 s; sem nenhum progresso por 4 min, a atividade provavelmente travou.
internal const val StallMs = 4 * 60 * 1000L

/** Aviso para atividade em execução sem progresso recente, ou null. */
internal fun stalledNotice(record: WorkRecord, now: Long): String? {
    if (record.status != WorkStatus.RUNNING) return null
    val idle = now - record.updated
    if (idle < StallMs) return null
    return "Sem progresso há ${idle / 60_000} min. Pause e retome; o que já foi salvo é mantido."
}

/** Registros marcados como em execução sem job correspondente. */
internal fun orphanedRecords(records: List<WorkRecord>, activeIds: Set<String>): List<WorkRecord> =
    records.filter { it.status == WorkStatus.RUNNING && it.id !in activeIds }
