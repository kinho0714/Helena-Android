package br.com.helena

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// 0.7.7 · Ponte Android do Terminal. Vive no ViewModel da Helena, como o SkillRunner: sobrevive à troca de tela, mas
// não ao processo (autorização, saída e prévia somem; o histórico de comandos fica em arquivo, sem credenciais).
// A sessão só é tocada numa fila serial fora da thread principal; a interface lê cópias imutáveis publicadas aqui.

/** Ações da tela. A interface não conhece o ViewModel: recebe estado imutável e devolve intenções. */
internal interface TerminalActions {
    fun type(text: String)
    fun submit(text: String)
    fun fill(text: String)
    fun recall(older: Boolean)
    fun tap(action: TerminalAction)
    fun authorize()
    fun deny()
    fun revoke()
    fun clear()
    fun eraseHistory()
    fun confirmPreview()
    fun discardPreview()
    fun confirmCancel()
    fun keepRunning()
}

internal class TerminalController(directory: File, private val chat: HelenaChat, private val scope: CoroutineScope) : TerminalActions {
    private val historyStore = TerminalHistoryStore(directory)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private var session: TerminalSession? = null
    private var observing = false

    /** Espaço atual, publicado depois de cada operação. */
    var space by mutableStateOf<TerminalSpace?>(null)
        private set
    var history by mutableStateOf<List<String>>(emptyList())
        private set
    var loaded by mutableStateOf(false)
        private set
    /** Terminal aberto no Workspace. Fica aberto ao voltar de uma fonte ou tarefa aberta por ele. */
    var visible by mutableStateOf(false)
    /** Rascunho do campo, por projeto. Trocar de espaço nunca leva o texto junto. */
    val drafts = mutableStateMapOf<String, String>()

    /** Fluxos autorizados que já existem no app (Memória e Tarefas), fornecidos pela tela. */
    var openNode: ((String) -> Unit)? = null
    var openTask: ((String) -> Unit)? = null

    private suspend fun session(): TerminalSession {
        session?.let { return it }
        return TerminalSession(runCatching { historyStore.read() }.getOrDefault(emptyMap())).also { session = it }
    }

    /** Leitura de um único projeto, com o grafo carregado uma vez por operação. */
    private inner class World : TerminalWorld {
        private val graphs = mutableMapOf<String, BrainGraph>()
        private fun graph(projectId: String) = graphs.getOrPut(projectId) { chat.brainStore.scopedGraph(projectId) }
        private fun scoped(projectId: String): List<BrainNode> {
            val root = brainProjectId(projectId)
            return graph(projectId).nodes.filter { it.id != root && it.origin != BrainOrigin.SECTION }
        }

        override fun project(projectId: String): TerminalProjectView? {
            val doc = chat.projects.firstOrNull { it.id == projectId } ?: return null
            val links = chat.brainStore.links(projectId)
            val nodes = scoped(projectId)
            return TerminalProjectView(doc.id, doc.title, links.summary, links.next,
                nodes.count { it.kind == BrainKind.DOCUMENT }, nodes.count { it.kind != BrainKind.DOCUMENT })
        }

        override fun files(projectId: String): List<TerminalFile> {
            if (chat.projects.none { it.id == projectId }) return emptyList()
            val g = graph(projectId)
            return scoped(projectId).filter { it.kind == BrainKind.DOCUMENT }.map { TerminalFile(it.id, it.title, readableSource(g, it)) }
        }

        override fun memory(projectId: String, term: String): MemoryRecall =
            if (chat.projects.none { it.id == projectId }) MemoryRecall(term, emptyList()) else chat.brainStore.recall(term, projectId)

        override fun skills(projectId: String): List<TerminalSkillView> {
            val library = chat.skills.library
            return library.all.map { skill ->
                val activation = library.activation(projectId, skill.id)
                val active = activation?.covers(skill) == true
                TerminalSkillView(skill, active, activation != null && activation.enabled && !active)
            }
        }

        override fun runs(projectId: String): List<SkillRun> = chat.skills.runs.filter { it.projectId == projectId }
        override fun tasks(projectId: String): List<DelegationTask> = tasksInSpace(chat.orchestrator.tasks, projectId)
        override fun ownsNode(projectId: String, nodeId: String): Boolean =
            chat.projects.any { it.id == projectId } && scoped(projectId).any { it.id == nodeId }
        override fun workflows(projectId: String): List<WorkflowDefinition> = chat.workflows.definitionsFor(projectId)
        override fun workflowRuns(projectId: String): List<WorkflowRun> = chat.workflows.runsFor(projectId)
        override fun workflowIssues(projectId: String, def: WorkflowDefinition): List<WorkflowIssue> = chat.workflows.issues(def)
        override fun agents(projectId: String): List<IntegrationEntry> = chat.integrations.entries(projectId)
        override fun integrations(): IntegrationsState = chat.integrations.state
    }

    /**
     * Executa uma operação da sessão na fila serial, publica o resultado e realiza os efeitos na thread principal.
     * Erros de leitura (arquivo do grafo inválido, por exemplo) aparecem como mensagem, sem derrubar o app.
     */
    private fun act(operation: TerminalSession.(TerminalWorld) -> List<TerminalEffect>) {
        scope.launch {
            val effects = try {
                withContext(serial) {
                    val s = session()
                    val world = World()
                    val before = s.current?.let { it.projectId to it.input }
                    val result = s.operation(world)
                    if (result.any { it is TerminalEffect.SaveHistory }) runCatching { historyStore.write(s.allHistory()) }
                    val current = s.current
                    val list = current?.let { s.history(it.projectId) }.orEmpty()
                    // Só um preenchimento feito pela sessão substitui o rascunho; retornos assíncronos não apagam o que você digita.
                    val filled = current != null && before?.first == current.projectId && before.second != current.input
                    withContext(Dispatchers.Main) { publish(current, list, filled) }
                    result
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                chat.skills.message = "Terminal: ${error.message ?: "falha ao ler os dados do projeto"}."
                emptyList()
            }
            effects.forEach(::perform)
        }
    }

    private fun publish(current: TerminalSpace?, list: List<String>, filled: Boolean) {
        space = current
        history = list
        loaded = true
        // Preenchimentos (exemplo tocado, ID, comando anterior) chegam pela sessão; digitação fica só no rascunho.
        if (filled && current != null) drafts[current.projectId] = current.input
    }

    private fun perform(effect: TerminalEffect) {
        when (effect) {
            is TerminalEffect.Prepare -> prepare(effect)
            is TerminalEffect.Confirm -> chat.skills.confirm(effect.runId, effect.projectId) { reason ->
                act { confirmRefused(effect.projectId, effect.runId, reason); emptyList() }
            }
            is TerminalEffect.Cancel -> chat.skills.cancel(effect.runId, effect.projectId)
            is TerminalEffect.Discard -> chat.skills.discard(effect.runId, effect.projectId, "Prévia do Terminal descartada. Nada foi executado.")
            is TerminalEffect.OpenNode -> if (chat.project?.id == effect.projectId) openNode?.invoke(effect.nodeId)
            is TerminalEffect.OpenTask -> if (chat.project?.id == effect.projectId) openTask?.invoke(effect.taskId)
            is TerminalEffect.SaveHistory -> Unit
            // 0.7.8 · Fluxos: o Terminal só pede; o motor dos fluxos confere tudo de novo e responde no espaço de origem.
            is TerminalEffect.WorkflowStart -> chat.workflows.start(effect.projectId, effect.definitionId, WorkflowOrigin.TERMINAL, showRun = false) { outcome ->
                act { workflowReply(effect.projectId, outcome.message, outcome is WorkflowOutcome.Refused, (outcome as? WorkflowOutcome.Ok)?.run); emptyList() }
            }
            is TerminalEffect.WorkflowResume -> chat.workflows.act({ outcome ->
                act { workflowReply(effect.projectId, outcome.message, outcome is WorkflowOutcome.Refused, (outcome as? WorkflowOutcome.Ok)?.run); emptyList() }
            }) { resume(effect.runId, effect.projectId) }
            is TerminalEffect.WorkflowCancel -> chat.workflows.act({ outcome ->
                act { workflowReply(effect.projectId, outcome.message, outcome is WorkflowOutcome.Refused, (outcome as? WorkflowOutcome.Ok)?.run); emptyList() }
            }) { cancel(effect.runId, effect.projectId) }
            is TerminalEffect.OpenWorkflow -> if (chat.project?.id == effect.projectId) {
                visible = false
                chat.workflows.open(WorkflowScreen.Run(effect.runId))
            }
        }
    }

    private fun prepare(effect: TerminalEffect.Prepare) {
        scope.launch {
            try {
                val runner = chat.skills
                val skill = runner.library.find(effect.skillId) ?: throw IllegalStateException("A skill foi removida da biblioteca.")
                val workers = if (effect.executor == SkillExecutor.WEB_ASSISTED) runner.webWorkers() else emptyList()
                val worker = workers.firstOrNull { normalizedLabel(it.employee.name).contains("zeric") } ?: workers.firstOrNull()
                val preparation = runner.prepare(skill, effect.projectId, effect.inputs, effect.executor, worker, SkillOrigin.TERMINAL)
                act { prepared(effect.projectId, preparation) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (error: Exception) {
                act { prepareFailed(effect.projectId, error.message ?: "erro inesperado."); emptyList() }
            }
        }
    }

    /** Abre o Terminal no espaço ativo do chat. Sem projeto, a tela oferece a seleção. */
    fun open() {
        scope.launch {
            chat.skills.load()
            chat.workflows.load()
            startObserving()
            val project = chat.project
            act { world -> focus(project?.id, project?.title, world) }
        }
    }

    /** Chamado quando o projeto ativo muda: o Terminal acompanha, sem herdar nada do anterior. */
    fun follow(project: ProjectDocument?) {
        if (!loaded) return
        act { world ->
            val previous = currentId
            val effects = mutableListOf<TerminalEffect>()
            if (previous != null && chat.projects.none { it.id == previous }) effects += projectGone(previous)
            effects += focus(project?.id, project?.title, world)
            effects
        }
    }

    private fun startObserving() {
        if (observing) return
        observing = true
        // Retornos tardios: cada mudança de estado vai para o espaço de origem da execução, mesmo em outro projeto.
        scope.launch { snapshotFlow { chat.skills.runs }.collect { runs -> act { world -> observe(runs, world); emptyList() } } }
        scope.launch { snapshotFlow { chat.workflows.runs }.collect { runs -> act { observeFlows(runs); emptyList() } } }
    }

    override fun submit(text: String) {
        val id = space?.projectId ?: return
        if (text.isBlank()) return
        drafts[id] = ""
        val now = System.currentTimeMillis()
        act { world -> setInput(text); submit(world, now) }
    }

    override fun type(text: String) {
        val id = space?.projectId ?: return
        drafts[id] = text.take(MaxTerminalInput + 40)
    }

    override fun fill(text: String) = act { fill(text); emptyList() }
    override fun recall(older: Boolean) = act { recall(older); emptyList() }
    override fun tap(action: TerminalAction) = act { world -> open(action, world) }
    override fun authorize() = act { authorize(); emptyList() }
    override fun deny() = act { deny(); emptyList() }
    override fun revoke() = act { revoke() }
    override fun clear() = act { clearOutput(); emptyList() }
    override fun eraseHistory() = act { eraseHistory() }
    override fun confirmPreview() = act { world -> confirmPreview(world) }
    override fun discardPreview() = act { discardPreview() }
    override fun confirmCancel() = act { world -> confirmCancel(world) }
    override fun keepRunning() = act { keepRunning(); emptyList() }
}
