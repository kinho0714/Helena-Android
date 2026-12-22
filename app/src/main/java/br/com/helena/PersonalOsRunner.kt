package br.com.helena

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 0.8.0 · Personal OS no ViewModel da Helena. Junta os registros que já existem (tarefas do escritório, execuções de
 * fluxos e de skills, propostas da CLI, sugestões, conversas e resumo dos espaços) e calcula Hoje fora da thread
 * principal, com atraso curto para agrupar rajadas. Não executa nada: só lê e aponta para o registro real pelo ID.
 */
internal class PersonalOsRunner(private val chat: HelenaChat, private val scope: CoroutineScope, context: Context) {
    private val prefs = context.getSharedPreferences("helena_os", Context.MODE_PRIVATE)

    /** Hoje mostra o projeto ativo (padrão) ou o geral, com a origem de cada item. Escolha persistida. */
    var general by mutableStateOf(prefs.getBoolean("general", false))
        private set
    var today by mutableStateOf<OsToday?>(null)
        private set
    /** Pendências do espaço ativo (contador no chat). */
    var needsHere by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    var message by mutableStateOf<String?>(null)
    @Volatile private var input: OsInput? = null
    private var started = false

    /** Último registro aberto por Hoje ou pelo chat, para retomar depois de recriar o processo. */
    val lastRef: OsRef? get() = OsRef.decode(prefs.getString("last-ref", null))

    fun chooseGeneral(value: Boolean) {
        general = value
        prefs.edit().putBoolean("general", value).apply()
        scope.launch { refresh() }
    }

    fun remember(ref: OsRef) { prefs.edit().putString("last-ref", ref.encode()).apply() }

    /** Carrega os motores locais (sem rede) uma vez e acompanha mudanças. F1: antes só carregavam ao abrir o Workspace. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            try { chat.workflows.load() } catch (cancel: CancellationException) { throw cancel } catch (_: Exception) { }
            snapshotFlow {
                listOf(chat.orchestrator.tasks, chat.workflows.runs, chat.workflows.suggestions, chat.skills.runs, chat.projects,
                    chat.project?.id, chat.activeThread, chat.entries.size, chat.integrations.state, general)
            }.debounce(300).collect { refresh() }
        }
    }

    suspend fun refresh() {
        try {
            // Listas imutáveis lidas na thread principal; a montagem (preferências, regras) roda fora dela.
            val tasks = chat.orchestrator.tasks
            val flows = chat.workflows.runs
            val suggestions = chat.workflows.suggestions
            val skills = chat.skills.runs
            val names = chat.workflows.definitions.definitions.associate { it.id to it.name }
            val activeId = chat.project?.id
            val scopeGeneral = general || activeId == null
            val built = withContext(Dispatchers.IO) {
                val proposals = if (chat.integrations.loaded) runCatching { chat.integrations.bridge.state.proposals }.getOrDefault(emptyList()) else emptyList()
                OsInput(System.currentTimeMillis(), chat.personalProjects(), chat.personalThreads(), tasks, chat::taskThreadOrNull, flows, skills,
                    suggestions, names, proposals)
            }
            val (view, here) = withContext(Dispatchers.Default) {
                personalOsToday(built, if (scopeGeneral) null else activeId) to personalOsToday(built, activeId).needs.size
            }
            input = built
            today = view
            needsHere = here
        } catch (cancel: CancellationException) { throw cancel }
        catch (error: Exception) { message = "Hoje: ${error.message ?: "não foi possível ler os registros"}." }
    }

    /** Resposta local às três perguntas. Nenhum provedor é usado; os dados são os registros deste aparelho. */
    suspend fun answer(ask: OsAsk): OsAnswer {
        refresh()
        val current = input ?: OsInput(System.currentTimeMillis(), chat.personalProjects())
        return withContext(Dispatchers.Default) { personalAnswer(ask, current, chat.project?.id) }
    }

    /** O registro ainda existe? Sem ele, a tela explica e oferece outros destinos. */
    fun exists(ref: OsRef): Boolean = when (ref.kind) {
        OsRefKind.PROJECT -> chat.projects.any { it.id == ref.id }
        OsRefKind.THREAD -> chat.threadKnown(ref.projectId, ref.id)
        OsRefKind.TASK -> chat.orchestrator.tasks.any { it.id == ref.id }
        OsRefKind.FLOW -> chat.workflows.run(ref.id) != null
        OsRefKind.SKILL -> chat.skills.runs.any { it.id == ref.id }
        OsRefKind.PROPOSAL -> runCatching { chat.integrations.bridge.state.proposals.any { it.id == ref.id && it.state == ProposalState.PENDING } }.getOrDefault(false)
        OsRefKind.SUGGESTION -> chat.workflows.suggestions.any { it.id == ref.id }
    }
}
