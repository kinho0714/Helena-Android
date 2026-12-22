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
    private val quotas = QuotaBook(context)
    private val preferences = context.getSharedPreferences("image-video", Context.MODE_PRIVATE)
    var job by mutableStateOf(preferences.getString("job", null)?.let { runCatching { ImageVideoJob.read(it) }.getOrNull() })
        private set
    var pendingRequest by mutableStateOf(preferences.getString("pending-request", null)?.let {
        runCatching { PendingMediaRequest.read(it) }.getOrNull()
    })
        private set
    val hasPendingTask: Boolean get() = pendingRequest != null ||
        job?.let { it.step != ImageVideoStep.DONE } == true
    var activeWebTab by mutableStateOf<String?>(null)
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

    suspend fun manual(plan:ImageVideoPlan, pick:()->Unit) {
        var ready=false
        operate({}) {
            requireNewTask()
            if(containsCredential(plan.videoPrompt)) throw ApiFailure("Remova credenciais antes de começar.")
            save(ImageVideoJob(plan.copy(source="manual",imagePrompt="Arquivo local")))
            ready=true
        }
        if(ready) pick()
    }

    suspend fun prepareTransfer(image:File,artifact:DelegationArtifact,destination:String,prompt:String,worker:String) {
        operate({}) {
            requireNewTask()
            if(tabs().none{it.id==destination} || artifact.mime !in ImageFormats || containsCredential(prompt))
                throw ApiFailure("Confira a aba interna, o tipo da imagem e a instrução.")
            val next=ImageVideoJob(ImageVideoPlan("manual",destination,"Arquivo do escritório",prompt.take(4000)),
                step=ImageVideoStep.VIDEO_REQUEST,imageType=artifact.mime,imageDigest=artifact.digest,plannerModel="Escritório",destinationWorker=worker)
            withContext(Dispatchers.IO) {
                copyVerifiedImage(image,mediaFile(next,artifact.mime,false),artifact)
            }
            save(next)
        }
    }

    suspend fun start(plan: ImageVideoPlan, showTab: (AccountTab) -> Unit, showChat: () -> Unit) {
        operate(showChat) {
            requireNewTask()
            save(ImageVideoJob(plan))
            execute(showTab)
        }
    }

    suspend fun startRequest(
        prompt: String, plan: suspend (String) -> PlannedMedia, showTab: (AccountTab) -> Unit, showChat: () -> Unit
    ) {
        operate(showChat) {
            requireNewTask()
            if (containsCredential(prompt)) throw ApiFailure("Remova senhas, códigos ou chaves do pedido antes de continuar.")
            val request = PendingMediaRequest(java.util.UUID.randomUUID().toString(), prompt)
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    check(preferences.edit().putString("pending-request", request.toJson()).commit())
                }
                pendingRequest = request
            }
            planPending(request, plan)
            execute(showTab)
        }
    }

    private fun requireNewTask() {
        if (hasPendingTask) throw ApiFailure("Retome ou encerre a tarefa aberta antes de iniciar outra.")
    }

    private suspend fun planPending(request: PendingMediaRequest, plan: suspend (String) -> PlannedMedia) {
        status = "Interpretando a solicitação…"
        val result = plan(request.prompt)
        status = "Organizando as etapas…"
        save(ImageVideoJob(result.plan, id = request.id, planner = result.engine, plannerModel = result.model))
    }

    suspend fun resume(plan: suspend (String) -> PlannedMedia, showTab: (AccountTab) -> Unit, showChat: () -> Unit) {
        operate(showChat) {
            status = "Retomando tarefa…"
            pendingRequest?.let { planPending(it, plan) }
            execute(showTab)
        }
    }

    suspend fun endTask(showChat: () -> Unit) {
        operate(showChat) {
            withContext(NonCancellable) {
                val keepResult = pendingRequest != null && job?.step == ImageVideoStep.DONE
                withContext(Dispatchers.IO) {
                    val edit = preferences.edit().remove("pending-request")
                    if (!keepResult) edit.remove("job")
                    check(edit.commit())
                }
                if (!keepResult) job = null
                pendingRequest = null
            }
        }
    }

    suspend fun switchToWan(showChat: () -> Unit) {
        val current = job ?: return
        if (current.plan.wan || current.step == ImageVideoStep.DONE || savedImage() == null) return
        operate(showChat) {
            val next = current.copy(plan = current.plan.copy(wan = true), step = ImageVideoStep.VIDEO_REQUEST)
            save(next)
            executeWan(next)
        }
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
            activeWebTab = null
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
        if (current.step in setOf(ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT)) {
            if(current.plan.source=="manual") throw ApiFailure("Escolha a imagem e depois toque em Continuar para vídeo.")
            val imageTab = source ?: throw ApiFailure("A aba da imagem foi removida. Você ainda pode escolher uma imagem.")
            status = "Abrindo a aba ${imageTab.label}…"
            activeWebTab = imageTab.id
            showTab(imageTab)
            if (current.step == ImageVideoStep.IMAGE_REQUEST) {
                browser.prepareMediaConversation(imageTab)
                current = send(imageTab, current, video = false)
            } else current.imageConversation?.let { browser.prepareMediaConversation(imageTab, it) }
            val mime = saveResult(imageTab, current, video = false)
            status = "Validando imagem salva…"
            val digest = validateTaskFile(mediaFile(current, mime, video = false), mime, ImageLimit)
            current = checkNotNull(job).copy(step = if (current.plan.imageOnly) ImageVideoStep.DONE else ImageVideoStep.VIDEO_REQUEST, imageType = mime, imageDigest = digest)
            save(current)
        }

        activeWebTab = null
        if (current.plan.imageOnly) return
        if (current.plan.wan) {
            executeWan(current)
            return
        }

        if(current.plan.source=="manual" && current.plannerModel=="Escritório") {
            val linked=workspace.employees().find{it.id==current.destinationWorker && it.link.kind==OfficeKind.WEB && it.link.target==current.plan.destination}
            if(linked==null || !linked.enabled || OfficePermission.OFFICE_FILES !in linked.permissions)
                throw ApiFailure("Permissão de arquivos indisponível. Confira o funcionário do destino.")
        }
        val destination = available.firstOrNull { it.id == current.plan.destination }
            ?: throw ApiFailure("A aba do vídeo não está disponível. A imagem está salva e pode ser usada no Wan.")
        if (source?.id == destination.id) throw ApiFailure("Escolha duas abas diferentes.")
        activeWebTab = destination.id
        showTab(destination)
        if (current.step == ImageVideoStep.VIDEO_REQUEST) {
            status = "Anexando a imagem em ${destination.label}…"
            val mime = current.imageType ?: throw ApiFailure("Escolha a imagem para anexar na segunda aba.")
            val image = mediaFile(current, mime, video = false)
            validateTaskFile(image, mime, ImageLimit, current.imageDigest)
            browser.prepareMediaConversation(destination)
            sendImage(destination, image, mime)
            current = send(destination, current, video = true)
        } else current.videoConversation?.let { browser.prepareMediaConversation(destination, it) }

        val mime = saveResult(destination, current, video = true)
        status = "Validando vídeo salvo…"
        val digest = validateTaskFile(mediaFile(current, mime, video = true), mime, VideoLimit)
        save(checkNotNull(job).copy(step = ImageVideoStep.DONE, videoType = mime, videoDigest = digest))
    }

    private suspend fun executeWan(initial: ImageVideoJob) {
        var current = initial
        val mime = current.imageType ?: throw ApiFailure("A imagem ainda não está salva.")
        val image = mediaFile(current, mime, video = false)
        validateTaskFile(image, mime, ImageLimit, current.imageDigest)
        val clip = File(image.parentFile, "wan-original.mp4")
        if (!clip.isFile) {
            try {
                if (current.wanEvent == null) {
                    if (!current.maySubmitWan()) throw ApiFailure(
                        "O envio ao Wan ficou sem confirmação. Verifique o resultado antes de encerrar e iniciar outra tarefa."
                    )
                    status = "Enviando a imagem ao Wan 2.2…"
                    val event = WanVideo.submit(
                        image, mime, "${current.plan.videoPrompt} Preserve the reference composition, shapes and readable lettering. " +
                            "Keep movement smooth. Do not add any playback controls or interface overlays."
                    ) {
                        current = current.copy(wanDispatchUnconfirmed = true)
                        save(current)
                    }
                    current = current.copy(step = ImageVideoStep.VIDEO_WAIT, wanEvent = event, wanDispatchUnconfirmed = false)
                    save(current)
                }
                status = "Aguardando o Wan 2.2 gratuito…"
                WanVideo.download(checkNotNull(current.wanEvent), clip)
                quotas.record(WanQuotaKey, QuotaReading(null, "Última geração concluída · saldo não informado"))
            } catch (rejected: WanRejected) {
                if (current.wanEvent != null || current.wanDispatchUnconfirmed) {
                    save(current.copy(step = ImageVideoStep.VIDEO_REQUEST, wanEvent = null, wanDispatchUnconfirmed = false))
                }
                if (rejected.quota) {
                    quotas.record(WanQuotaKey, QuotaReading(true, "Limite ou cota sinalizada pelo Space · saldo não informado"))
                    throw ApiFailure("O Wan sinalizou um limite na fila gratuita. A imagem continua salva.")
                }
                throw ApiFailure("O Wan não concluiu a geração. A imagem continua salva.")
            } catch (_: java.net.SocketTimeoutException) {
                throw ApiFailure("O Wan demorou para responder. Retome para continuar com a imagem salva.")
            }
        }
        validateTaskFile(clip, "video/mp4", VideoLimit)
        status = "Completando os 10 segundos com a tela final…"
        val output = mediaFile(current, "video/mp4", video = true)
        try {
            if (!output.isFile) completeWanClip(context, clip, image, output)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            throw ApiFailure("O clipe do Wan foi salvo, mas a montagem local falhou. Retome para tentar a montagem sem gerar de novo.")
        }
        val digest = validateTaskFile(output, "video/mp4", VideoLimit)
        save(current.copy(step = ImageVideoStep.DONE, videoType = "video/mp4", videoDigest = digest))
    }

    private suspend fun await(
        tab: AccountTab, script: String, timeout: Long, expired: String,
        onPosted: (suspend () -> Unit)? = null
    ): String {
        return withTimeoutOrNull(timeout) {
            var result = browser.runMediaScript(tab, script)
            while (result == "wait" || result == "posted") {
                if (result == "posted") onPosted?.invoke()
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
        status = "Preenchendo o pedido em ${tab.label}…"
        await(tab, MediaScripts.send(prompt), 45000L,
            "O campo de envio não ficou pronto na aba ${tab.label}. Confira a aba e retome.")
        status = "Enviando o pedido em ${tab.label}…"
        val pending = if (video) job.copy(step = ImageVideoStep.VIDEO_SUBMIT)
            else job.copy(step = ImageVideoStep.IMAGE_SUBMIT, submittedImagePrompt = prompt)
        save(pending)
        val click = withTimeoutOrNull(8000L) {
            browser.runMediaScript(tab, MediaScripts.send(prompt, submit = true, requestId = job.requestId(video)))
        }
        if (click != null && click != "clicked") {
            save(job)
            throw ApiFailure("O pedido ficou sem enviar. Confira a aba ${tab.label} e retome.")
        }
        return pending
    }

    private fun ImageVideoJob.requestId(video: Boolean): String = "$id-$video"

    private suspend fun saveResult(tab: AccountTab, job: ImageVideoJob, video: Boolean): String {
        val kind = if (video) "vídeo" else "imagem"
        val timeoutMessage = if (video) {
            "A aba ainda não mostrou um vídeo que eu possa salvar. Confira se ${tab.label} oferece geração de vídeo e retome para verificar o resultado."
        } else {
            "A aba ainda não mostrou uma imagem disponível. Retome para verificar ou use Escolher imagem se já tiver o arquivo."
        }
        val limit = if (video) VideoLimit else ImageLimit
        val prompt = if (video) job.plan.promptFor(true)
            else job.submittedImagePrompt ?: "Gere uma imagem. ${job.plan.imagePrompt}"
        val waiting = if (video) ImageVideoStep.VIDEO_WAIT else ImageVideoStep.IMAGE_WAIT
        status = if (job.step == waiting) "Recuperando $kind em ${tab.label}…" else "Confirmando envio em ${tab.label}…"
        val onPosted: suspend () -> Unit = {
            status = if (video) "Aguardando vídeo em ${tab.label}…" else "Aguardando imagem em ${tab.label}…"
            val latest = checkNotNull(this.job)
            val address = browser.mediaConversation(tab)
            val confirmed = if (video) {
                latest.copy(step = waiting, videoConversation = address ?: latest.videoConversation)
            } else {
                latest.copy(step = waiting, imageConversation = address ?: latest.imageConversation)
            }
            if (confirmed != latest) save(confirmed)
        }
        val metadata = JSONObject(await(tab, MediaScripts.findResult(prompt, video, limit, job.requestId(video)),
            180000L, timeoutMessage, onPosted))
        onPosted()
        metadata.optString("url").takeIf { it.isNotBlank() }?.let { url ->
            status = "Salvando $kind no laCreme…"
            val session = browser.mediaDownloadSession(tab, java.net.URL(url))
            try {
                return downloadChatGptMedia(url, if (video) VideoFormats.keys else ImageFormats.keys, limit, session) { type ->
                    mediaFile(job, type, video)
                }
            } finally {
                browser.runMediaScript(tab, MediaScripts.finishRead)
            }
        }
        status = "Salvando $kind no laCreme…"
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

    fun canUseDownloadedImage(tab: AccountTab, saved: PublishedTabDownload): Boolean {
        return !working && job?.acceptsDownloadedImage(tab.id, saved.mime) == true
    }

    suspend fun importImage(uri: Uri) {
        val current = job ?: return
        if (current.step !in setOf(ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT)) return
        operate(showChat = {}) {
            val mime = context.contentResolver.getType(uri)
                ?.takeIf { it in ImageFormats } ?: throw ApiFailure("Escolha uma imagem PNG, JPG, WebP ou GIF.")
            val target = mediaFile(current, mime, video = false)
            val temporary = File(target.parentFile, "${target.name}.partial")
            val digest = withContext(Dispatchers.IO) {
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
                    val verified = verifyTaskFile(temporary, mime, ImageLimit)
                    check(temporary.renameTo(target))
                    verified
                } finally {
                    temporary.delete()
                }
            }
            save(current.copy(step = if (current.plan.imageOnly) ImageVideoStep.DONE else ImageVideoStep.VIDEO_REQUEST, imageType = mime, imageDigest = digest))
        }
    }

    // 0.8.4.1 · 009 · Conversa de origem do resultado: ações de imagem/vídeo só aparecem onde a mídia foi pedida.
    fun claimOrigin(jobId: String, origin: String) {
        if (preferences.getString("origin:$jobId", null) == null)
            preferences.edit().putString("origin:$jobId", origin).apply()
    }
    fun originOf(jobId: String): String? = preferences.getString("origin:$jobId", null)

    fun savedImage(): File? = job?.let { current -> current.imageType?.let { mediaFile(current, it, video = false) } }?.takeIf(File::isFile)

    fun savedVideo(): File? = job?.let { current -> current.videoType?.let { mediaFile(current, it, video = true) } }?.takeIf(File::isFile)

    suspend fun export(file: File, target: Uri) {
        if (working) return
        operate(showChat = {}) {
            status = "Salvando ${file.name}…"
            val current = checkNotNull(job)
            if (file == savedVideo()) validateTaskFile(file, checkNotNull(current.videoType), VideoLimit, current.videoDigest)
            else validateTaskFile(file, checkNotNull(current.imageType), ImageLimit, current.imageDigest)
            withContext(Dispatchers.IO) {
                val out = context.contentResolver.openOutputStream(target) ?: throw ApiFailure("Não consegui abrir o destino.")
                out.use { output -> file.inputStream().use { input -> input.copyTo(output) } }
            }
            android.widget.Toast.makeText(context, "Arquivo salvo • ${file.name}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun mediaFile(job: ImageVideoJob, mime: String, video: Boolean): File {
        val extension = if (video) VideoFormats.getValue(mime) else ImageFormats.getValue(mime)
        val name = if (video) "helena-video" else "helena-imagem"
        return File(File(context.filesDir, "media-jobs/${job.id}"), "$name.$extension")
    }

    private suspend fun validateTaskFile(file: File, mime: String, limit: Long, expected: String? = null) =
        withContext(Dispatchers.IO) { verifyTaskFile(file, mime, limit, expected) }

    private suspend fun save(next: ImageVideoJob) {
        withContext(NonCancellable) {
            val finishedPlanning = pendingRequest?.id == next.id
            withContext(Dispatchers.IO) {
                val edit = preferences.edit().putString("job", next.toJson())
                if (finishedPlanning) edit.remove("pending-request")
                check(edit.commit())
            }
            job = next
            if (finishedPlanning) pendingRequest = null
        }
    }

    private companion object {
        const val ChunkSize = 48 * 1024
        const val ImageLimit = 20L * 1024 * 1024
        const val VideoLimit = 48L * 1024 * 1024
    }
}
