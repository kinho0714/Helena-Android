package br.com.helena

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.File

internal class ImageVideoWorkflow(
    private val context: Context,
    private val workspace: Workspace,
    private val browser: AccountBrowser
) {
    private val preferences = context.getSharedPreferences("image-video", Context.MODE_PRIVATE)
    var job by mutableStateOf(preferences.getString("job", null)?.let { runCatching { ImageVideoJob.read(it) }.getOrNull() })
        private set
    var working by mutableStateOf(false)
        private set
    var status by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun tabs(): List<AccountTab> = workspace.tabs().filter {
        it.provider == Provider.CHATGPT && it.usesInternalBrowser(browser.supportsProfiles)
    }

    suspend fun start(plan: suspend () -> ImageVideoPlan, showTab: (AccountTab) -> Unit, showChat: () -> Unit) {
        operate(showChat) {
            status = "Preparando o pedido…"
            save(ImageVideoJob(plan()))
            execute(showTab)
        }
    }

    suspend fun resume(showTab: (AccountTab) -> Unit, showChat: () -> Unit) {
        operate(showChat) { execute(showTab) }
    }

    private suspend fun operate(showChat: () -> Unit, block: suspend () -> Unit) {
        if (working) return
        working = true
        error = null
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: ApiFailure) {
            error = failure.message
        } catch (_: Exception) {
            error = "Não consegui concluir a etapa. Seu progresso foi mantido."
        } finally {
            working = false
            status = null
            showChat()
        }
    }

    private suspend fun execute(showTab: (AccountTab) -> Unit) {
        var current = job ?: return
        if (current.step == ImageVideoStep.DONE) return
        val available = tabs()
        val source = available.firstOrNull { it.id == current.plan.source }
        val destination = available.firstOrNull { it.id == current.plan.destination }
            ?: throw ApiFailure("A aba de vídeo não está disponível. Abra duas abas internas do ChatGPT.")
        if (source?.id == destination.id) throw ApiFailure("Escolha duas abas diferentes.")
        if (current.step == ImageVideoStep.IMAGE_REQUEST || current.step == ImageVideoStep.IMAGE_WAIT) {
            val imageTab = source ?: throw ApiFailure("A aba da imagem foi removida. Você ainda pode escolher uma imagem.")
            status = "Gerando imagem em ${imageTab.label}…"
            showTab(imageTab)
            if (current.step == ImageVideoStep.IMAGE_REQUEST) {
                browser.prepareMediaConversation(imageTab)
                current = send(imageTab, current, video = false)
            }
            val mime = saveResult(imageTab, current, video = false)
            current = current.copy(step = ImageVideoStep.VIDEO_REQUEST, imageType = mime)
            save(current)
        }

        showTab(destination)
        if (current.step == ImageVideoStep.VIDEO_REQUEST) {
            status = "Anexando a imagem em ${destination.label}…"
            val mime = current.imageType ?: throw ApiFailure("Escolha a imagem para anexar na segunda aba.")
            val image = mediaFile(current, mime, video = false)
            if (!image.isFile) throw ApiFailure("A imagem salva não está disponível. Escolha o arquivo para continuar.")
            browser.prepareMediaConversation(destination)
            sendImage(destination, image, mime)
            current = send(destination, current, video = true)
        }

        status = "Aguardando o vídeo em ${destination.label}…"
        val mime = saveResult(destination, current, video = true)
        save(current.copy(step = ImageVideoStep.DONE, videoType = mime))
    }

    private suspend fun await(tab: AccountTab, script: String, timeout: Long, expired: String): String {
        return withTimeoutOrNull(timeout) {
            var result = browser.runMediaScript(tab, script)
            while (result == "wait") {
                delay(350)
                result = browser.runMediaScript(tab, script)
            }
            when (result) {
                "sign-in" -> throw ApiFailure("Entre no ChatGPT na aba ${tab.label} e retome o fluxo.")
                "draft" -> throw ApiFailure("A aba ${tab.label} contém um rascunho diferente. Abra a aba para conferir o envio.")
                "media-error" -> throw ApiFailure("A interface da aba não liberou o arquivo. Confira o resultado na aba.")
                "upload-error" -> throw ApiFailure("O envio da imagem foi interrompido. A imagem continua salva.")
                "video-unavailable" -> throw ApiFailure("A segunda aba informou que não consegue gerar o vídeo. A imagem continua salva.")
                else -> result
            }
        } ?: throw ApiFailure(expired)
    }

    private suspend fun send(tab: AccountTab, job: ImageVideoJob, video: Boolean): ImageVideoJob {
        val prompt = job.plan.promptFor(video)
        val waiting = if (video) ImageVideoStep.VIDEO_WAIT else ImageVideoStep.IMAGE_WAIT
        if (await(tab, MediaScripts.send(prompt), 20000L,
                "O campo de envio não ficou pronto na aba ${tab.label}. Confira a aba e retome.") != "ready"
        ) throw ApiFailure("O campo de envio não ficou pronto.")
        val current = job.copy(step = waiting)
        save(current)
        val submitted = withTimeoutOrNull(8000L) { browser.runMediaScript(tab, MediaScripts.send(prompt, submit = true)) }
        if (submitted == null) throw ApiFailure("Não consegui confirmar o envio. Confira a aba antes de retomar.")
        if (submitted != "sent") {
            save(job)
            throw ApiFailure("O pedido ficou sem enviar. Confira a aba ${tab.label} e retome.")
        }
        return current
    }

    private suspend fun saveResult(tab: AccountTab, job: ImageVideoJob, video: Boolean): String {
        val kind = if (video) "vídeo" else "imagem"
        val timeoutMessage = if (video) {
            "A aba ainda não mostrou um vídeo que eu possa salvar. Confira se ${tab.label} oferece geração de vídeo e retome para verificar o resultado."
        } else {
            "A aba ainda não mostrou uma imagem disponível. Retome para verificar ou use Escolher imagem se já tiver o arquivo."
        }
        val limit = if (video) VideoLimit else ImageLimit
        val prompt = job.plan.promptFor(video)
        val metadata = JSONObject(await(tab, MediaScripts.findResult(prompt, video, limit), 180000L, timeoutMessage))
        val mime = metadata.getString("type")
        val length = metadata.getLong("size")
        if (length !in 1..limit || mime !in (if (video) VideoFormats else ImageFormats)) {
            throw ApiFailure("A $kind está em um formato ou tamanho indisponível para salvar.")
        }
        val destination = mediaFile(job, mime, video)
        val temporary = File(destination.parentFile, "${destination.name}.partial")
        try {
            withContext(Dispatchers.IO) { destination.parentFile?.mkdirs() }
            temporary.outputStream().buffered().use { output ->
                var offset = 0L
                while (offset < length) {
                    val end = minOf(length, offset + ChunkSize)
                    val encoded = await(tab, MediaScripts.readChunk(offset, end), 9000L, "A leitura do arquivo foi interrompida.")
                    val bytes = Base64.decode(encoded, Base64.NO_WRAP)
                    check(bytes.size.toLong() == end - offset)
                    withContext(Dispatchers.IO) { output.write(bytes) }
                    offset = end
                }
            }
            withContext(Dispatchers.IO) { check(temporary.renameTo(destination)) }
            browser.runMediaScript(tab, MediaScripts.finishRead)
            return mime
        } finally {
            temporary.delete()
        }
    }

    private suspend fun sendImage(tab: AccountTab, file: File, mime: String) {
        file.inputStream().buffered().use { input ->
            var first = true
            val buffer = ByteArray(ChunkSize)
            while (true) {
                val size = withContext(Dispatchers.IO) { input.read(buffer) }
                if (size < 0) break
                val encoded = Base64.encodeToString(buffer, 0, size, Base64.NO_WRAP)
                val result = await(tab, MediaScripts.uploadChunk(encoded, first), 18000L, "A aba de vídeo não abriu a tempo. A imagem está salva.")
                check(result == "ok")
                first = false
            }
        }
        await(tab, MediaScripts.attach(file.name, mime), 18000L, "O campo de anexos não apareceu. A imagem está salva.")
        await(tab, MediaScripts.attachmentReady(file.name), 45000L, "O ChatGPT não confirmou o anexo. Confira a aba antes de retomar. A imagem está salva.")
    }

    suspend fun importImage(uri: Uri) {
        val current = job ?: return
        if (current.step != ImageVideoStep.IMAGE_WAIT) return
        operate(showChat = {}) {
            val mime = context.contentResolver.getType(uri)
                ?.takeIf { it in ImageFormats } ?: throw ApiFailure("Escolha uma imagem PNG, JPG, WebP ou GIF.")
            val target = mediaFile(current, mime, video = false)
            val temporary = File(target.parentFile, "${target.name}.partial")
            withContext(Dispatchers.IO) {
                try {
                    target.parentFile?.mkdirs()
                    val input = context.contentResolver.openInputStream(uri) ?: throw ApiFailure("Não consegui abrir a imagem.")
                    input.use { source ->
                        temporary.outputStream().use { output ->
                            val buffer = ByteArray(ChunkSize)
                            var total = 0L
                            while (true) {
                                val count = source.read(buffer)
                                if (count < 0) break
                                total += count
                                if (total > ImageLimit) throw ApiFailure("Escolha uma imagem de até 20 MB.")
                                output.write(buffer, 0, count)
                            }
                            if (total == 0L) throw ApiFailure("O arquivo escolhido está vazio.")
                        }
                    }
                    check(temporary.renameTo(target))
                } finally {
                    temporary.delete()
                }
            }
            save(current.copy(step = ImageVideoStep.VIDEO_REQUEST, imageType = mime))
        }
    }

    fun savedImage(): File? = job?.let { current -> current.imageType?.let { mediaFile(current, it, video = false) } }?.takeIf(File::isFile)

    fun savedVideo(): File? = job?.let { current -> current.videoType?.let { mediaFile(current, it, video = true) } }?.takeIf(File::isFile)

    suspend fun export(file: File, target: Uri) {
        if (working) return
        operate(showChat = {}) {
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(target) ?: throw ApiFailure("Não consegui abrir o destino.")
                file.inputStream().use { input -> out.use { output -> input.copyTo(output) } }
            }
        }
    }

    private fun mediaFile(job: ImageVideoJob, mime: String, video: Boolean): File {
        val extension = if (video) VideoFormats.getValue(mime) else ImageFormats.getValue(mime)
        val name = if (video) "helena-video" else "helena-imagem"
        return File(File(context.filesDir, "media-jobs/${job.id}"), "$name.$extension")
    }

    private suspend fun save(next: ImageVideoJob) {
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                check(preferences.edit().putString("job", next.toJson()).commit())
            }
            job = next
        }
    }

    private companion object {
        const val ChunkSize = 48 * 1024
        const val ImageLimit = 20L * 1024 * 1024
        const val VideoLimit = 48L * 1024 * 1024
    }
}
