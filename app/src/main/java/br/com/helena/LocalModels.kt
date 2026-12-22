package br.com.helena

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

internal enum class LocalModel(val title: String, val sizeLabel: String, val source: String,
    val bytes: Long, val sha256: String, val experimental: Boolean = false, val retired: Boolean = false) {
    LFM("LFM3 1.7B Q4_K_M", "1,10 GB", "LiquidAI/LFM3-1.7B-GGUF/resolve/b3f2ae5d73cd3c91bf40e8ba752c648aa05dffdf/LFM3-1.7B-Q4_K_M.gguf",
        1099627808, "3793e1e6e2266919d6e015287221b41100175a98eddaba92e111aed3b05c93c4"),
    MINICPM("MiniCPM5-2B Q4_K_M", "1,56 GB", "openbmb/MiniCPM5-2B-GGUF/resolve/b74025117049301344ce12fd704b2059fda58811/MiniCPM5-2B-Q4_K_M.gguf",
        1561318368, "ec2d5801640099e97d8d7e8003ad4d81f336e757811f03a26173dddf386602fd", experimental = true),
    QWEN_2B("Qwen3.5-2B Q4_K_M", "1,28 GB", "unsloth/Qwen3.5-2B-GGUF/resolve/802854bfd388ed92748de119df31327962811548/Qwen3.5-2B-Q4_K_M.gguf",
        1280835840, "aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223", experimental = true),
    LFM_QAD("LFM3 1.7B QAD Q4_0", "1,05 GB", "LiquidAI/LFM3-1.7B-GGUF/resolve/b3f2ae5d73cd3c91bf40e8ba752c648aa05dffdf/LFM3-1.7B-QAD-Q4_0.gguf",
        1049615680, "43a7d09a0e9cba91b63eb7052488b9564569bddfd65754d2e426465e572a7452", experimental = true),
    QWEN("Qwen3.5 0.8B", "533 MB", "", 532517120, "", retired = true),
    GEMMA("Gemma 3 270M IT", "292 MB", "", 291545600, "", retired = true);

    val labProfile get() = if (this == LFM || this == LFM_QAD) 1 else 2

    fun format(system: String, user: String, assistantPrefix: String = "", measured: Boolean = false): String {
        require(!retired)
        fun quoted(text: String) = text.replace("<", "‹").replace(">", "›")
        val lfm = this == LFM || this == LFM_QAD
        val prefix = if (lfm) "<|startoftext|>" else ""
        val thinking = if (lfm && measured) "<think></think>" else "<think>\n\n</think>\n\n"
        return "${prefix}<|im_start|>system\n${quoted(system)}<|im_end|>\n" +
            "<|im_start|>user\n${quoted(user)}<|im_end|>\n<|im_start|>assistant\n" + thinking + quoted(assistantPrefix)
    }

    companion object {
        val catalog get() = entries.filterNot(LocalModel::retired)
    }
}

internal object LocalInference {
    val supported: Boolean get() = "arm64-v8a" in Build.SUPPORTED_ABIS && loaded
    private val loaded by lazy { runCatching { System.loadLibrary("helena_local") }.isSuccess }

    external fun generate(path: ByteArray, input: ByteArray, plan: Boolean, threads: Int, stop: AtomicBoolean, profile: Int): ByteArray?
}

internal data class LocalMetrics(val firstMs: Long?, val totalMs: Long, val tokens: Int, val peakRssKiB: Long?) {
    val tokensPerSecond: Double? get() = firstMs?.let {
        if (tokens > 1 && totalMs > it) (tokens - 1) * 1000.0 / (totalMs - it) else null
    }
}
internal data class LocalAnswer(val text: String, val model: LocalModel, val elapsedMs: Long,
    val incomplete: Boolean, val metrics: LocalMetrics? = null, val timedOut: Boolean = false)

private val inferenceLease = AtomicBoolean(false)

internal class LocalModels(context: Context, private val tasks: BackgroundTasks) {
    private val store = context.getSharedPreferences("helena_local_v1", Context.MODE_PRIVATE)
    private val directory = File(context.filesDir, "local-models")
    private val app=context.applicationContext
    var economy by mutableStateOf(store.getBoolean("core-economy",true))
        private set
    var diagnostic by mutableStateOf(store.getString("last-diagnostic",null))
        private set
    fun setEconomical(value:Boolean){
        economy=value
        store.edit().putBoolean("core-economy",value).apply()
    }
    fun thermalStatus(): Int? = runCatching {
        if(Build.VERSION.SDK_INT>=29) app.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus else null
    }.getOrNull()
    private fun sample():Pair<String,String?> {
        val pressure=LocalLab(app).memorySnapshot()
        val level=thermalStatus()
        val label="RAM livre ${pressure?.availMem?.div(1048576) ?: "?"} MiB · nível térmico Android ${level ?: "?"}"
        return label to resourceNotice(pressure?.availMem,level,pressure?.lowMemory==true,economy)
    }
    val supported get() = LocalInference.supported
    var selected by mutableStateOf(LocalModel.LFM)
        private set
    var enabled by mutableStateOf(store.getBoolean("enabled", false) && file(LocalModel.LFM).length() == LocalModel.LFM.bytes)
        private set
    var installed by mutableStateOf(LocalModel.catalog.filter { file(it).length() == it.bytes }.toSet())
        private set
    var downloading by mutableStateOf<LocalModel?>(null)
        private set
    var fraction by mutableStateOf(0f)
        private set
    var running by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var legacyFiles by mutableStateOf(LocalModel.entries.filter { it.retired && file(it).isFile }.toSet())
        private set

    fun refreshInstalled() {
        installed = LocalModel.catalog.filter { file(it).length() == it.bytes }.toSet()
    }

    fun checkBenchmarkModel(model: LocalModel): String? {
        if (!supported) return "O runtime local exige Android ARM64."
        val target = file(model)
        if (model.retired || target.length() != model.bytes) return "Arquivo do modelo ausente ou incompleto. Confira Modelos locais."
        return try {
            target.inputStream().use { stream ->
                val header = ByteArray(4)
                if (stream.read(header) == 4 && header.contentEquals("GGUF".toByteArray())) null
                else "O arquivo não possui um cabeçalho GGUF válido."
            }
        } catch (_: IOException) { "Não foi possível ler o arquivo GGUF." }
    }

    // onProgress informa os bytes conferidos; a primeira conferência de 1 GB leva dezenas de segundos no A14.
    suspend fun verifyBenchmarkModel(model: LocalModel, onProgress: (suspend (Long, Long) -> Unit)? = null) = withContext(Dispatchers.IO) {
        checkBenchmarkModel(model)?.let { throw IOException(it) }
        val target = file(model)
        val marker = "${target.length()}:${target.lastModified()}:${model.sha256}"
        val key = "verified-gguf-${model.name}"
        if (store.getString(key, null) == marker) return@withContext
        val hash = MessageDigest.getInstance("SHA-256")
        val total = target.length()
        var read = 0L
        var reported = 0L
        target.inputStream().buffered().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                hash.update(buffer, 0, count)
                read += count
                val now = SystemClock.elapsedRealtime()
                if (onProgress != null && now - reported >= 750) {
                    reported = now
                    withContext(Dispatchers.Main) { onProgress(read, total) }
                }
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != model.sha256)
            throw IOException("${model.title}: SHA-256 diferente do catálogo. O arquivo foi preservado.")
        store.edit().putString(key, marker).apply()
    }

    private fun file(model: LocalModel) = File(directory, "${model.name}.gguf")

    fun activate(model: LocalModel) {
        if (running || model.experimental || model.retired || model !in installed || !supported) return
        selected = model
        enabled = true
        store.edit().putString("model", model.name).putBoolean("enabled", true).apply()
    }

    fun deactivate() {
        if (running) return
        enabled = false
        store.edit().putBoolean("enabled", false).apply()
    }

    fun delete(model: LocalModel) {
        if (running || downloading != null) return
        if (!file(model).delete() && file(model).exists()) {
            status = "Não foi possível remover o arquivo."
            return
        }
        installed = installed - model
        legacyFiles = legacyFiles - model
        if (selected == model) deactivate()
    }

    fun download(model: LocalModel) {
        if (!supported || model.retired || downloading != null || model in installed || running) return
        downloading = model
        fraction = 0f
        status = null
        val id = "model:${model.name}"
        val job = tasks.start(id, model.title, WorkKind.TRANSFER) { progress ->
            fetch(model, progress)
            installed = installed + model
            status = "${model.title} baixado e verificado."
            WorkOutcome(detail = "Modelo baixado e verificado.")
        }
        if (job == null) downloading = null
        else job.invokeOnCompletion {
            downloading = null
            status = tasks.record(id)?.detail
            if (file(model).length() == model.bytes) installed = installed + model
        }
    }

    fun cancelDownload() { downloading?.let { tasks.stop("model:${it.name}", false) } }

    private suspend fun fetch(model: LocalModel, progress: WorkProgress) = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val part = File(directory, "${model.name}.part")
        var offset = part.length()
        if (offset > model.bytes) { part.delete(); offset = 0 }
        if (directory.usableSpace < model.bytes - offset + 80_000_000) throw IOException("Libere espaço para baixar ${model.sizeLabel}.")
        if (offset < model.bytes) {
            val connection = (URL("https://huggingface.co/${model.source}").openConnection() as HttpsURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 20_000
                setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            try {
                when (connection.responseCode) {
                    200 -> offset = 0
                    206 -> if (connection.getHeaderField("Content-Range") != "bytes $offset-${model.bytes - 1}/${model.bytes}")
                        throw IOException("A origem devolveu um intervalo inesperado.")
                    else -> throw IOException("Falha no servidor do modelo (HTTP ${connection.responseCode}).")
                }
                if (connection.contentLengthLong >= 0 && connection.contentLengthLong != model.bytes - offset)
                    throw IOException("O tamanho anunciado do modelo mudou.")
                var total = offset
                var last = 0L
                connection.inputStream.buffered().use { input ->
                    java.io.FileOutputStream(part, offset > 0).buffered().use { output ->
                        val bytes = ByteArray(128 * 1024)
                        while (true) {
                            ensureActive()
                            val count = input.read(bytes)
                            if (count < 0) break
                            if (total + count > model.bytes) throw IOException("O arquivo excedeu o tamanho esperado.")
                            output.write(bytes, 0, count)
                            total += count
                            val now = SystemClock.elapsedRealtime()
                            if (now - last >= 750) {
                                last = now
                                withContext(Dispatchers.Main) {
                                    fraction = total.toFloat() / model.bytes
                                    progress.update("Baixando modelo", total, model.bytes)
                                }
                            }
                        }
                    }
                }
            } finally { connection.disconnect() }
        }
        if (part.length() != model.bytes) throw IOException("Download incompleto. Retome para continuar.")
        withContext(Dispatchers.Main) { progress.update("Verificando SHA-256", model.bytes, model.bytes) }
        val hash = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { input ->
            val bytes = ByteArray(128 * 1024)
            while (true) {
                ensureActive()
                val count = input.read(bytes)
                if (count < 0) break
                hash.update(bytes, 0, count)
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it) } != model.sha256) {
            part.delete()
            throw IOException("SHA-256 diferente do catálogo. Baixe novamente.")
        }
        ensureActive()
        if (!part.renameTo(file(model))) throw IOException("Não foi possível salvar o modelo.")
        val installedFile = file(model)
        store.edit().putString("verified-gguf-${model.name}",
            "${installedFile.length()}:${installedFile.lastModified()}:${model.sha256}").apply()
    }

    suspend fun generate(system: String, user: String, plan: Boolean, assistantPrefix: String = ""): LocalAnswer {
        val model = selected
        if (tasks.running(WorkKind.COMPUTE).any { it.id.startsWith("lab:") })
            throw ApiFailure("Aguarde o Benchmark local ou pause em Atividade.")
        if (!supported || !enabled || model !in installed) throw ApiFailure(
            "Baixe e selecione um modelo em Inteligência da Helena → Modelos locais.", ApiIssue.CONFIGURATION)
        return infer(model, system, user, plan, assistantPrefix, 0)
    }

    suspend fun measured(model: LocalModel, system: String, user: String): LocalAnswer {
        if (!supported || model !in installed || model.retired) throw ApiFailure("O modelo ainda não está instalado.")
        return infer(model, system, user, false, "", model.labProfile)
    }

    private suspend fun infer(model: LocalModel, system: String, user: String, plan: Boolean,
        assistantPrefix: String, profile: Int): LocalAnswer {
        if (!inferenceLease.compareAndSet(false, true)) throw ApiFailure("Runtime ocupado por outra inferência local.")
        running = true
        val start = SystemClock.elapsedRealtime()
        var result="Interrupção"
        val threads=modelThreads(economy,Runtime.getRuntime().availableProcessors(),thermalStatus())
        var before=""
        try {
            val reading=sample()
            before=reading.first
            reading.second?.let { throw ApiFailure(it) }
            val input = model.format(system, user, assistantPrefix, measured = profile != 0)
            val output = withContext(Dispatchers.IO) {
                suspendCancellableCoroutine { continuation ->
                    val stop = AtomicBoolean()
                    continuation.invokeOnCancellation { stop.set(true) }

                    continuation.resume(LocalInference.generate(file(model).absolutePath.toByteArray(),
                        input.toByteArray(), plan, threads, stop, profile))
                }
            }
            val elapsed = SystemClock.elapsedRealtime() - start
            // No chat (perfil 0), um tempo esgotado com texto já gerado vira resposta parcial que pode continuar.
            val answer = if (profile == 0) decodeLocalAnswer(output, model, elapsed, plan, partialOnTimeout = !plan,
                    timeoutMessage = localStopMessage(LocalStop.TIMEOUT_BEFORE_ANSWER, elapsed, input.length, economy))
                else decodeLocalAnswer(output, model, elapsed, plan)
            status = if (answer.timedOut) localStopMessage(LocalStop.TIMEOUT_DURING_ANSWER, answer.elapsedMs, input.length, economy)
                else if (answer.incomplete) "${model.title} atingiu o limite de resposta."
                else "${model.title} respondeu em ${answer.elapsedMs / 1000.0} s."
            result=if(answer.timedOut) "Tempo máximo com resposta parcial" else if(answer.incomplete) "Resposta parcial" else "Concluída"
            return answer
        } catch(e:Exception) {
            result=if(e is ApiFailure) e.message.orEmpty().take(120) else e.javaClass.simpleName
            throw e
        } finally {
            runCatching {
                val elapsed=SystemClock.elapsedRealtime()-start
                diagnostic="${model.title} · $threads threads · $elapsed ms · $result · pedido ${system.length + user.length + assistantPrefix.length} caracteres\n$before → ${sample().first}"
                store.edit().putString("last-diagnostic",diagnostic).apply()
            }
            running = false
            inferenceLease.set(false)
        }
    }
}

internal fun decodeLocalAnswer(packet: ByteArray?, model: LocalModel, elapsedMs: Long, plan: Boolean,
    partialOnTimeout: Boolean = false, timeoutMessage: String? = null): LocalAnswer {
    val text = packet?.let { String(it, Charsets.UTF_8) }.orEmpty()
    val payload = text.drop(1)
    val separator = if (payload.startsWith("@")) payload.indexOf('\n') else -1
    val metrics = if (separator > 0) payload.substring(1, separator).split(',').map { it.toLongOrNull() }.let { measured ->
        if (measured.size == 4 && measured.all { it != null }) LocalMetrics(measured[0]?.takeIf { it >= 0 },
            measured[1]!!, measured[2]!!.toInt(), measured[3]?.takeIf { it > 0 }) else null
    } else null
    val result = (if (metrics == null) payload else payload.substring(separator + 1)).trimEnd('\uFFFD')
    val capped = text.firstOrNull() == 'B'
    if ((text.firstOrNull() == 'O' || (capped && !plan)) && result.isNotBlank()) {
        return LocalAnswer(result, model, elapsedMs, capped, metrics)
    }
    if (text.firstOrNull() == 'T' && partialOnTimeout && !plan && result.isNotBlank()) {
        return LocalAnswer(result, model, elapsedMs, incomplete = true, metrics = metrics, timedOut = true)
    }
    throw ApiFailure(when (text.firstOrNull()) {
        'T' -> timeoutMessage ?: "Timeout no modelo local. Tente uma solicitação mais curta."
        'M' -> "Não foi possível carregar o modelo local. Verifique a RAM e a compatibilidade do GGUF."
        'L' -> "O pedido é longo para o teste local. Encurte a mensagem."
        else -> "O modelo local não concluiu a resposta. Tente novamente ou escolha outro."
    }, ApiIssue.INVALID_RESPONSE)
}
