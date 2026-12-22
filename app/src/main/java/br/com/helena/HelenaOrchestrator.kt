package br.com.helena

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File

internal class HelenaOrchestrator(context: Context, private val chat: HelenaChat) {
    private val resolver = context.contentResolver
    private val usage = OfficeUsageBook(context)

    fun usageLines(employee: Employee): List<String> {
        val api = if (employee.link.kind == OfficeKind.API) runCatching { usage.apiUsage(employee.id) }
            .getOrElse { return listOf("O registro de uso local está indisponível.") }
        else EmployeeApiUsage()
        return employeeUsageLines(employee, api, tasks)
    }
    private val store = DelegationStore(File(context.filesDir, "office-tasks"))
    private val files = File(context.filesDir, "office-artifacts")
    var tasks by mutableStateOf<List<DelegationTask>>(emptyList())
        private set
    var ready by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private var initializing = false
    suspend fun initialize() {
        if (ready || initializing) return
        initializing = true
        try {
            tasks = withContext(Dispatchers.IO) {
                store.load().map { task ->
                    task.afterRestart().also { if (it != task) store.save(it) }
                }.also { recovered ->
                    val retained = recovered.flatMap { task -> task.stages.mapNotNull { it.artifact?.id } }.toSet()
                    files.listFiles().orEmpty().filter { it.name !in retained }.forEach(File::delete)
                }
            }
            ready = true
            // Reconcile a result stored immediately before a process interruption.
            tasks.filter { it.state == DelegationState.DONE && it.history.any { event -> event.description == "Plano híbrido registrado." } }
                .forEach(chat::deliverOfficeResults)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            error = "Não foi possível carregar a fila sem risco de perder dados."
        } finally { initializing = false }
    }

    private suspend fun persist(task: DelegationTask) = withContext(NonCancellable) {
        withContext(Dispatchers.IO) { store.save(task) }
        tasks = (tasks.filterNot { it.id == task.id } + task).sortedByDescending(DelegationTask::created)
        if (task.state == DelegationState.DONE) chat.deliverOfficeResults(task)
        chat.skills.sync(task)
    }

    private suspend fun operate(block: suspend () -> Unit) {
        if (busy || !ready) return
        busy = true
        error = null
        try {
            block()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: IllegalArgumentException) {
            error = failure.message
        } catch (failure: ApiFailure) {
            error = failure.message
        } catch (_: Exception) {
            error = "A fila não pôde salvar a alteração. Confira o armazenamento antes de continuar."
        } finally {
            busy = false
        }
    }

    /**
     * Cria o plano (nunca executa). [targetEmployeeId] vem do motor de ferramentas, que já resolveu o nome e
     * conferiu permissões; sem ele, vale o pedido dirigido por texto ou a ordenação de [routesFor].
     */
    suspend fun add(request: String, projectId: String?, team: List<WorkerCandidate>, targetEmployeeId: String? = null,
                    announce: Boolean = true, thread: String? = null, orchestrated: Boolean = false, created: (String) -> Unit) = operate {
        require(tasks.size < MaxDelegationTasks) { "O histórico atingiu o limite de 48 tarefas. Apague uma tarefa encerrada para continuar." }
        val directed = if (targetEmployeeId != null) null else directOfficeRequest(request)
        // 0.8.2 · Etapa de um pedido orquestrado: exatamente uma etapa de texto (o texto da etapa anterior é dado e
        // nunca é reinterpretado como pedido de imagem ou vídeo).
        val task = if (orchestrated) orchestratedTask(request, projectId) else draftDelegation(directed?.task ?: request, projectId)
        val now = System.currentTimeMillis()
        val stages = task.stages.map { stage ->
            val eligible = routesFor(stage, team, now)
            val route = if (targetEmployeeId != null) {
                eligible.firstOrNull { it.employeeId == targetEmployeeId } ?: eligible.firstOrNull().takeIf { stage.kind != Deliverable.TEXT }
            } else if (directed != null) {
                eligible.filter { routeMatchesName(it, directed.target) }.let { matches ->
                    matches.singleOrNull()
                }
            } else if(preferDevice(chat.mode,chat.localModels.enabled) && chat.localModels.enabled && eligible.size>1)
                chat.selectLocalWorker(stage,eligible) ?: eligible.firstOrNull()
            else eligible.firstOrNull()
            stage.copy(route = route)
        }
        val plan = task.copy(stages = stages).event("Plano híbrido registrado.").let { if (orchestrated) it.event(OrchestratedTaskEvent) else it }
        persist(plan)
        chat.recordOfficePlan(projectId, plan.id, request, stages.mapNotNull { it.route?.name }.distinct(), announce, thread)
        created(plan.id)
    }

    suspend fun assign(taskId: String, stageId: String, route: WorkerRoute) = operate {
        val task = tasks.firstOrNull { it.id == taskId && !it.cancelled } ?: return@operate
        val stage = task.stages.firstOrNull { it.id == stageId && it.attempt in setOf(Attempt.READY, Attempt.FAILED) }
            ?: return@operate
        persist(task.change(stage.copy(route = route, attempt = Attempt.READY, issue = null, retryAt = null, submissionId = null))
            .copy(approved = false, allowPaid = false).event("Funcionário selecionado para revisão.", stageId))
    }

    suspend fun approve(taskId: String, allowPaid: Boolean) = operate {
        val task = tasks.firstOrNull { it.id == taskId && !it.approved && !it.cancelled } ?: return@operate
        require(task.stages.all { it.attempt == Attempt.DONE || it.route != null }) { "Escolha um funcionário para cada etapa." }
        require(allowPaid || task.stages.none { it.attempt != Attempt.DONE && it.route?.possiblyPaid == true }) {
            "Autorize o possível custo deste plano ou selecione outra integração."
        }
        persist(task.copy(approved = true, allowPaid = allowPaid).event("Plano aprovado pelo usuário."))
    }

    suspend fun control(taskId: String, state: DelegationState) = operate {
        val task = tasks.firstOrNull { it.id == taskId && it.current != null && !it.cancelled } ?: return@operate
        val next = when (state) {
            DelegationState.PAUSED -> task.copy(paused = true)
            DelegationState.QUEUED -> task.copy(paused = false)
            DelegationState.CANCELLED -> task.copy(cancelled = true)
            else -> return@operate
        }
        if (next != task) persist(next.event(state.title))
    }

    suspend fun erase(taskId: String) = operate {
        val task = tasks.firstOrNull { it.id == taskId && (it.cancelled || it.current == null) } ?: return@operate
        withContext(NonCancellable) {
            withContext(Dispatchers.IO) {
                store.delete(task.id)
                task.stages.mapNotNull { it.artifact }.forEach { File(files, it.id).delete() }
            }
            tasks = tasks.filterNot { it.id == task.id }
        }
    }

    fun start(taskId: String, team: () -> List<WorkerCandidate>) {
        val task = tasks.find { it.id == taskId } ?: return
        val kind = if (task.stages.any { it.attempt != Attempt.DONE && it.route?.link?.kind == OfficeKind.LOCAL })
            WorkKind.COMPUTE else WorkKind.TRANSFER
        chat.activities.start("office:$taskId", "Tarefa do escritório", kind) { progress ->
            run(taskId, team, progress)
            val current = tasks.firstOrNull { it.id == taskId }
            when (current?.state) {
                DelegationState.DONE -> WorkOutcome(detail = "Resultado salvo no escritório e no chat da Helena.")
                DelegationState.MANUAL -> WorkOutcome(WorkStatus.MANUAL, "Abra a tarefa no escritório para continuar.")
                DelegationState.FAILED -> WorkOutcome(WorkStatus.FAILED, current.current?.issue.orEmpty().ifBlank { "Revise o plano." })
                else -> WorkOutcome(WorkStatus.PAUSED, error ?: current?.current?.issue ?: "Abra o escritório para retomar.")
            }
        }
    }

    suspend fun run(taskId: String, team: () -> List<WorkerCandidate>, progress: WorkProgress? = null) = operate {
        if (chat.busy || chat.connectionBusy || chat.progress != null) return@operate
        var task = tasks.firstOrNull { it.id == taskId } ?: return@operate
        require(task.current?.retryAt?.let { task.current?.attempt != Attempt.RETRY || it <= System.currentTimeMillis() } != false) {
            "A integração ainda está na pausa por limite. Retome depois do horário indicado."
        }
        chat.setDelegationRunning(true)
        try {
            while (true) {
                val now = System.currentTimeMillis()
                val stage = task.ready(now) ?: break
                val route = checkNotNull(stage.route)
                progress?.update("Executando etapa de ${stage.kind.title.lowercase()}",
                    task.stages.count { it.attempt == Attempt.DONE }.toLong(), task.stages.size.toLong())
                val candidates = team()
                val current = routesFor(stage, candidates, now).find { route.sameTarget(it) }
                if (current == null) {
                    persist(task.change(stage.copy(attempt = Attempt.FAILED,
                        issue = if (route.link.kind == OfficeKind.API && route.link.target == Engine.GEMINI.name)
                            geminiModelReview(chat.model(Engine.GEMINI))
                                ?: "A origem, o modelo ou as permissões mudaram. Revise a atribuição."
                        else "A origem, o modelo ou as permissões mudaram. Revise a atribuição."))
                        .event("Atribuição precisa de revisão.", stage.id))
                    break
                }
                val deadline = candidates.first { it.employee.id == current.employeeId }.availableAt
                if (deadline > now) {
                    persist(task.change(stage.copy(attempt = Attempt.RETRY,
                        retryAt = deadline, issue = "A integração está em pausa por limite configurado ou informado."))
                        .event("Aguardando o limite da integração.", stage.id))
                    break
                }
                if (route.assisted) {
                    persist(task.change(stage.copy(attempt = Attempt.MANUAL, issue = null))
                        .event("Aba pronta para atuação manual.", stage.id))
                    break
                }
                task = prepareDelegationDispatch(task, now)
                val started = checkNotNull(task.current)
                persist(task)
                val sentAt = android.os.SystemClock.elapsedRealtime()
                val result = try {
                    val answer = chat.executeDelegatedText(
                        route, stage.instruction, task.allowPaid,
                        onApiStart = { usage.update(route.employeeId) { it.copy(attempts = it.attempts + 1) } },
                        onApiResponse = { tokens ->
                            // Failure to update statistics must not discard a received answer.
                            runCatching { usage.update(route.employeeId) { it.response(tokens) } }
                        },
                        onApiLimit = {
                            runCatching { usage.update(route.employeeId) { it.copy(limits = it.limits + 1) } }
                        }
                    ).trim()
                    if (answer.isEmpty() || answer.length > MaxDelegationText || containsCredential(answer)) {
                        throw ApiFailure("A resposta está vazia, contém dados sensíveis ou ultrapassa o limite.", ApiIssue.INVALID_RESPONSE)
                    }
                    started.copy(attempt = Attempt.DONE, text = answer, executed = true,
                        elapsedMs = android.os.SystemClock.elapsedRealtime() - sentAt)
                } catch (cancel: CancellationException) {
                    persist(task.change(uncertainStage(started)).event("Execução interrompida; resultado aguardando conferência.", stage.id))
                    throw cancel
                } catch (failure: ApiFailure) {
                    failedStage(started, failure, System.currentTimeMillis())
                } catch (_: Exception) {
                    uncertainStage(started)
                }
                task = task.change(result).event(if (result.attempt == Attempt.DONE) "Resultado recebido." else result.issue.orEmpty(), stage.id)
                persist(task)
                if (result.attempt != Attempt.DONE) break
            }
        } finally {
            chat.setDelegationRunning(false)
            // A failed final write leaves the durable send record in place. Show the same
            // intervention state that the next startup would derive from that record.
            tasks = tasks.map { current ->
                if (current.id == taskId && current.current?.attempt == Attempt.DISPATCHED) current.afterRestart()
                else current
            }
        }
    }

    private fun accepting(taskId: String, stageId: String): Pair<DelegationTask, DelegationStage>? {
        val task = tasks.firstOrNull { it.id == taskId && it.approved && !it.cancelled && !it.paused } ?: return null
        val stage = task.current?.takeIf { it.id == stageId && it.attempt in setOf(Attempt.MANUAL, Attempt.UNCERTAIN) } ?: return null
        return task to stage
    }

    suspend fun takeOver(taskId: String, stageId: String) = operate {
        val task = tasks.firstOrNull { it.id == taskId && it.approved && !it.cancelled && !it.paused } ?: return@operate
        val stage = task.current?.takeIf { it.id == stageId && it.attempt in setOf(Attempt.READY, Attempt.FAILED, Attempt.RETRY) }
            ?: return@operate
        if (task.stageState(stage) == DelegationState.DEPENDENCY) return@operate
        persist(task.change(stage.copy(attempt = Attempt.MANUAL)).event("Usuário assumiu a etapa.", stage.id))
    }

    suspend fun submitText(taskId: String, stageId: String, text: String) = operate {
        val (task, stage) = accepting(taskId, stageId) ?: return@operate
        require(stage.kind == Deliverable.TEXT && text.trim().length in 1..MaxDelegationText && !containsCredential(text)) {
            "Cole um resultado de texto válido, sem credenciais."
        }
        persist(task.change(stage.copy(attempt = Attempt.DONE, text = text.trim(), issue = null))
            .event("Resultado registrado manualmente.", stage.id))
    }

    suspend fun submitFile(taskId: String, stageId: String, uri: Uri) = submitArtifact(taskId, stageId) { stage ->
        val mime = resolver.getType(uri) ?: throw IllegalArgumentException("Não foi possível identificar o formato.")
        importDelegationArtifact(files, stage, mime) {
            resolver.openInputStream(uri) ?: throw IllegalArgumentException("Não foi possível abrir o arquivo.")
        }
    }

    suspend fun prepareVideo(id:String,stageId:String,media:ImageVideoWorkflow) = operate {
        val (task,stage)=accepting(id,stageId) ?: return@operate
        val route=requireNotNull(stage.route)
        require(stage.kind==Deliverable.VIDEO && route.link.kind==OfficeKind.WEB && task.approved)
        val artifact=task.stages.single{it.id in stage.dependsOn && it.kind==Deliverable.IMAGE}.artifact ?: return@operate
        val image=withContext(Dispatchers.IO){resolveDelegationArtifact(files,artifact)}
        media.prepareTransfer(image,artifact,route.link.target,stage.instruction,route.employeeId)
        require(media.error==null && media.job?.imageDigest==artifact.digest) {media.error ?: "Não foi possível preparar a imagem."}
        persist(task.event("Imagem conferida e preparada. Continue no chat e confirme o resultado na tarefa.",stage.id))
    }

    suspend fun useFlowFile(
        taskId: String, stageId: String, source: File, mime: String, digest: String, sourceImageDigest: String?
    ) = submitArtifact(taskId, stageId) { stage ->
            val task = checkNotNull(tasks.firstOrNull { it.id == taskId })
            require(task.stages.filter { it.id in stage.dependsOn && it.kind==Deliverable.IMAGE }.all { it.artifact?.digest == sourceImageDigest }) {
                "O fluxo de vídeo usou outra imagem. Selecione o resultado desta tarefa."
            }
            verifyTaskFile(source, mime, delegationFileLimit(mime), digest)
            importDelegationArtifact(files, stage, mime, source::inputStream).also {
                if (it.digest != digest) {
                    File(files, it.id).delete()
                    throw ApiFailure("O arquivo do fluxo mudou durante a importação.")
                }
            }
        }

    private suspend fun submitArtifact(
        taskId: String, stageId: String, read: suspend (DelegationStage) -> DelegationArtifact
    ) = operate {
        val (task, stage) = accepting(taskId, stageId) ?: return@operate
        for (dependency in stage.dependsOn) {
            val artifact = task.stages.first { it.id == dependency }.artifact ?: return@operate
            withContext(Dispatchers.IO) { resolveDelegationArtifact(files, artifact) }
        }
        val artifact = withContext(Dispatchers.IO) { read(stage) }
        persist(task.change(stage.copy(attempt = Attempt.DONE, artifact = artifact, issue = null))
            .event("Arquivo conferido e recebido.", stage.id))
    }

    suspend fun exportArtifact(id: String, target: Uri, finished: () -> Unit) = operate {
        val artifact = tasks.asSequence().flatMap { it.stages.asSequence() }.mapNotNull { it.artifact }
            .firstOrNull { it.id == id } ?: return@operate
        withContext(Dispatchers.IO) {
            val file = resolveDelegationArtifact(files, artifact)
            val out = resolver.openOutputStream(target, "wt") ?: throw ApiFailure("Não foi possível abrir o destino.")
            out.use { output -> file.inputStream().use { it.copyTo(output) } }
        }
        finished()
    }
}
