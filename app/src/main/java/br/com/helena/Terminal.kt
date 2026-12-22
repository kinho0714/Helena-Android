package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// 0.7.7 · Terminal do Workspace. Regras puras (sem Android), em quatro camadas separadas:
//   1. interpretação: tokens e comandos tipados de uma lista explícita (parseTerminalCommand);
//   2. escopo: tudo é lido do projeto ativo e filtrado de novo pelo ID do projeto (TerminalWorld + filtros locais);
//   3. autorização: leitura só depois do consentimento da sessão daquele projeto, revogável;
//   4. execução: efeitos tipados (TerminalEffect) que a camada Android realiza pelo SkillRunner existente.
// Nenhum texto chega a shell, Runtime.exec, ProcessBuilder, scripts, WebView ou interpretadores. Saídas, arquivos e
// sugestões são dados: uma ação de linha só preenche o campo ou abre o fluxo autorizado que já existe.

internal const val MaxTerminalInput = 400
internal const val MaxTerminalLines = 160
internal const val MaxTerminalOutputChars = 6000
internal const val MaxTerminalHistory = 40
internal const val MaxTerminalListItems = 20
internal const val TerminalRepeatWindowMs = 1_000L

// ---- 1. Interpretação ------------------------------------------------------------------------------------

internal sealed interface TerminalToken {
    data class Word(val text: String) : TerminalToken
    data class Quoted(val text: String) : TerminalToken
    data class Pair(val key: String, val value: String) : TerminalToken
}

internal enum class TerminalErrorCode {
    EMPTY, TOO_LONG, CONTROL, CHAINING, UNCLOSED_QUOTE, UNKNOWN, MISSING_ARGUMENT, EXTRA_ARGUMENT, INVALID_ARGUMENT,
    PATH, CREDENTIAL, NOT_AUTHORIZED, NO_PROJECT, NOT_FOUND, INACTIVE, BUSY
}

internal class TerminalError(val code: TerminalErrorCode, message: String) : Exception(message)

private val ChainingChars = setOf(';', '|', '&', '>', '<', '`', '$', '\\')
private val OpenQuotes = mapOf('"' to '"', '“' to '”', '„' to '”', '«' to '»')
private val ClosingQuotes = setOf('"', '”', '»')
private val KeyPattern = Regex("""[a-z][a-z0-9_]{0,31}""")

/** Divide a entrada em palavras, textos entre aspas e pares chave="valor". Recusa encadeamento fora das aspas. */
internal fun tokenizeTerminal(raw: String): List<TerminalToken> {
    val input = raw.trim()
    if (input.isEmpty()) throw TerminalError(TerminalErrorCode.EMPTY, "Digite um comando. Toque em ajuda para ver a lista.")
    if (input.length > MaxTerminalInput) throw TerminalError(TerminalErrorCode.TOO_LONG,
        "Entrada excessiva: ${input.length} caracteres. O limite é $MaxTerminalInput. Resuma o texto entre aspas.")
    if (input.any { it == '\n' || it == '\r' }) throw TerminalError(TerminalErrorCode.CHAINING,
        "Um comando por vez. Quebras de linha não são aceitas.")
    if (input.any { it.isISOControl() || it == '\u0000' }) throw TerminalError(TerminalErrorCode.CONTROL,
        "A entrada tem caracteres de controle. Digite o comando de novo.")
    if (containsCredential(input)) throw TerminalError(TerminalErrorCode.CREDENTIAL,
        "Remova senhas, códigos ou chaves. O Terminal não aceita credenciais e não guarda esta entrada.")
    val tokens = mutableListOf<TerminalToken>()
    var i = 0
    // Teclados do Android trocam aspas retas por curvas: qualquer aspa de fechamento conhecida fecha o texto.
    fun readQuoted(open: Char): String {
        val close = OpenQuotes.getValue(open)
        val start = i + 1
        var end = start
        while (end < input.length && input[end] != close && input[end] !in ClosingQuotes) end++
        if (end >= input.length) throw TerminalError(TerminalErrorCode.UNCLOSED_QUOTE,
            "Aspas incompletas. Feche o texto com ${close}. Ex.: memoria \"Nebulosa\".")
        i = end + 1
        return input.substring(start, end).trim()
    }
    while (i < input.length) {
        val c = input[i]
        when {
            c.isWhitespace() -> i++
            c in OpenQuotes -> tokens += TerminalToken.Quoted(readQuoted(c))
            c == '”' || c == '»' -> throw TerminalError(TerminalErrorCode.UNCLOSED_QUOTE, "Aspas incompletas: falta abrir o texto.")
            else -> {
                val start = i
                while (i < input.length && !input[i].isWhitespace() && input[i] !in OpenQuotes && input[i] != '=') {
                    if (input[i] in ClosingQuotes) throw TerminalError(TerminalErrorCode.UNCLOSED_QUOTE,
                        "Aspas incompletas: falta abrir o texto antes de ${input[i]}.")
                    if (input[i] in ChainingChars) throw TerminalError(TerminalErrorCode.CHAINING,
                        "Encadeamento, redirecionamento e variáveis (${input[i]}) não são aceitos. Um comando por vez; use aspas para texto livre.")
                    i++
                }
                val word = input.substring(start, i)
                if (i < input.length && input[i] == '=') {
                    val key = normalizedLabel(word)
                    if (!KeyPattern.matches(key)) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                        "Use campo=\"valor\", com o nome do campo em letras minúsculas.")
                    i++
                    val value = when {
                        i < input.length && input[i] in OpenQuotes -> readQuoted(input[i])
                        else -> {
                            val s = i
                            while (i < input.length && !input[i].isWhitespace()) {
                                if (input[i] in ChainingChars || input[i] in OpenQuotes || input[i] == '=') throw TerminalError(
                                    TerminalErrorCode.CHAINING, "Valor inválido em $key. Use aspas: $key=\"texto\".")
                                i++
                            }
                            input.substring(s, i)
                        }
                    }
                    if (value.isBlank()) throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT, "Falta o valor de $key. Use $key=\"texto\".")
                    tokens += TerminalToken.Pair(key, value)
                } else if (word.isNotEmpty()) tokens += TerminalToken.Word(word)
            }
        }
    }
    if (tokens.isEmpty()) throw TerminalError(TerminalErrorCode.EMPTY, "Digite um comando. Toque em ajuda para ver a lista.")
    return tokens
}

internal sealed interface TerminalCommand {
    val name: String
    data class Help(val topic: String?) : TerminalCommand { override val name = "ajuda" }
    data object Project : TerminalCommand { override val name = "projeto" }
    data class Files(val filter: String?) : TerminalCommand { override val name = "arquivos" }
    data class Memory(val term: String) : TerminalCommand { override val name = "memoria" }
    data object Skills : TerminalCommand { override val name = "skills" }
    data class Run(val skillId: String, val positional: String?, val named: Map<String, String>) : TerminalCommand { override val name = "executar" }
    data object Tasks : TerminalCommand { override val name = "tarefas" }
    data object Results : TerminalCommand { override val name = "resultados" }
    data class Status(val id: String) : TerminalCommand { override val name = "status" }
    data class Cancel(val id: String) : TerminalCommand { override val name = "cancelar" }
    data object Clear : TerminalCommand { override val name = "limpar" }
    data object History : TerminalCommand { override val name = "historico" }
    /** 0.7.8 · Fluxos do projeto atual. */
    data object Flows : TerminalCommand { override val name = "fluxos" }
    data class Flow(val action: String, val id: String) : TerminalCommand { override val name = "fluxo" }
    /** 0.7.9 · Central de integrações: executores, ferramentas MCP e sugestão por regra. */
    data object Agents : TerminalCommand { override val name = "agentes" }
    data object Tools : TerminalCommand { override val name = "ferramentas" }
    data class Suggest(val text: String) : TerminalCommand { override val name = "sugerir" }
}

/** 0.7.8 · Ações do comando fluxo. */
internal val TerminalFlowActions = listOf("iniciar", "status", "retomar", "cancelar")
private val FlowDefinitionPattern = Regex("""[a-z][a-z0-9_]{0,31}(?:\.[a-z][a-z0-9_]{0,31}){0,2}""")

/** Gramática documentada em docs/TERMINAL.md. A lista é explícita: nada fora dela é interpretado. */
internal data class TerminalCommandSpec(val name: String, val usage: String, val detail: String, val example: String,
    val aliases: Set<String> = emptySet(), val reads: Boolean = true)

internal val TerminalCommands = listOf(
    TerminalCommandSpec("ajuda", "ajuda [comando]", "Comandos, exemplos, limites e permissões.", "ajuda executar", setOf("?", "help"), reads = false),
    TerminalCommandSpec("projeto", "projeto", "Resumo, próxima ação e números do espaço atual.", "projeto"),
    TerminalCommandSpec("arquivos", "arquivos [\"filtro\"]", "Somente arquivos vinculados a este projeto. Toque para abrir.", "arquivos"),
    TerminalCommandSpec("memoria", "memoria \"termo\"", "Busca na memória aprovada deste projeto, com a origem.", "memoria \"Nebulosa\"", setOf("memória")),
    TerminalCommandSpec("skills", "skills", "Skills da biblioteca: ID, versão, estado neste projeto e executores.", "skills"),
    TerminalCommandSpec("executar", "executar ID [\"texto\"] [campo=\"valor\"] [executor=aparelho]",
        "Abre a prévia real do Skills Engine. Nada roda sem a sua confirmação.", "executar lacreme.resumir_projeto"),
    TerminalCommandSpec("tarefas", "tarefas", "Tarefas do escritório e execuções em aberto deste projeto.", "tarefas"),
    TerminalCommandSpec("resultados", "resultados", "Entregas registradas nas tarefas e nas skills deste projeto.", "resultados"),
    TerminalCommandSpec("status", "status ID", "Estado de uma execução deste projeto (ID curto de 8 caracteres).", "status 1a2b3c4d"),
    TerminalCommandSpec("cancelar", "cancelar ID", "Pede o cancelamento de uma execução deste projeto, com confirmação.", "cancelar 1a2b3c4d"),
    TerminalCommandSpec("limpar", "limpar", "Limpa só a saída visual. Tarefas, memória, resultados e histórico ficam.", "limpar", reads = false),
    TerminalCommandSpec("historico", "historico", "Comandos recentes deste projeto. Toque para preencher, sem executar.", "historico", setOf("histórico"), reads = false),
    TerminalCommandSpec("fluxos", "fluxos", "Fluxos salvos neste projeto e execuções em aberto, com os IDs.", "fluxos"),
    TerminalCommandSpec("fluxo", "fluxo iniciar|status|retomar|cancelar ID",
        "Inicia com prévia, consulta, retoma ou cancela um fluxo deste projeto. A prévia não autoriza envio.", "fluxo status 1a2b3c4d"),
    TerminalCommandSpec("agentes", "agentes", "Executores do projeto: origem, disponibilidade verificada, dados e destino.", "agentes"),
    TerminalCommandSpec("ferramentas", "ferramentas", "Ferramentas MCP ativas neste projeto, com destino e bloqueios de esquema.", "ferramentas"),
    TerminalCommandSpec("sugerir", "sugerir \"pedido\"", "Helena indica quem executaria o pedido e explica a regra. Não executa nada.",
        "sugerir \"contar palavras do resumo\"")
)

internal fun terminalSpec(word: String): TerminalCommandSpec? {
    val key = normalizedLabel(word)
    return TerminalCommands.firstOrNull { it.name == key || key in it.aliases.map(::normalizedLabel) }
}

internal fun editDistance(a: String, b: String): Int {
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        var prev = dp[0]; dp[0] = i
        for (j in 1..b.length) {
            val tmp = dp[j]
            dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = tmp
        }
    }
    return dp[b.length]
}

internal fun closestTerminalCommand(word: String): String? {
    val key = normalizedLabel(word)
    return TerminalCommands.map { it.name to editDistance(key, it.name) }.filter { it.second <= 2 }.minByOrNull { it.second }?.first
}

private val RunIdPattern = Regex("""[0-9a-f]{4,8}(?:-[0-9a-f]{0,4}){0,3}(?:-[0-9a-f]{0,12})?""")
private val PathLike = Regex("""(^[~/.]|/|\.\.|^[a-z]:|\\|file:|content:|https?:)""", RegexOption.IGNORE_CASE)

/** Converte tokens em comando tipado. Erros descrevem o que falta e dão um exemplo. */
internal fun parseTerminalCommand(raw: String): TerminalCommand {
    val tokens = tokenizeTerminal(raw)
    val head = tokens.first()
    val word = (head as? TerminalToken.Word)?.text ?: throw TerminalError(TerminalErrorCode.UNKNOWN,
        "Comece pelo nome do comando, sem aspas. Ex.: memoria \"termo\".")
    val spec = terminalSpec(word) ?: throw TerminalError(TerminalErrorCode.UNKNOWN,
        "Comando desconhecido: “${word.take(30)}”." + (closestTerminalCommand(word)?.let { " Você quis dizer “$it”?" } ?: "") +
            " Digite ajuda para ver a lista.")
    val args = tokens.drop(1)
    fun noArgs() { if (args.isNotEmpty()) throw TerminalError(TerminalErrorCode.EXTRA_ARGUMENT,
        "“${spec.name}” não recebe argumentos. Use apenas: ${spec.usage}.") }
    fun text(token: TerminalToken) = when (token) { is TerminalToken.Word -> token.text; is TerminalToken.Quoted -> token.text; is TerminalToken.Pair -> null }
    fun single(what: String): String? {
        if (args.size > 1) throw TerminalError(TerminalErrorCode.EXTRA_ARGUMENT,
            "Use aspas para textos com espaços: ${spec.example}.")
        val arg = args.firstOrNull() ?: return null
        return text(arg) ?: throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "“${spec.name}” recebe $what, não campo=valor.")
    }
    fun runId(): String {
        val value = single("um ID") ?: throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
            "Informe o ID da execução. Ex.: ${spec.example}. Os IDs aparecem em tarefas e resultados.")
        val id = value.lowercase()
        if (!RunIdPattern.matches(id) || id.length > 36) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
            "ID inválido: use os 8 primeiros caracteres mostrados em tarefas ou resultados.")
        return id
    }
    return when (spec.name) {
        "ajuda" -> TerminalCommand.Help(single("o nome de um comando")?.let { terminalSpec(it)?.name ?: throw TerminalError(
            TerminalErrorCode.UNKNOWN, "Não há ajuda para “${it.take(30)}”. Digite ajuda.") })
        "projeto" -> { noArgs(); TerminalCommand.Project }
        "arquivos" -> {
            val filter = single("um filtro entre aspas")
            if (filter != null && PathLike.containsMatchIn(filter)) throw TerminalError(TerminalErrorCode.PATH,
                "Caminhos não são aceitos. O Terminal lista só arquivos vinculados a este projeto; use um trecho do nome.")
            TerminalCommand.Files(filter?.takeIf(String::isNotBlank))
        }
        "memoria" -> {
            val term = single("um termo entre aspas") ?: throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
                "Informe o termo. Ex.: memoria \"Nebulosa\".")
            if (term.isBlank()) throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT, "O termo está vazio. Ex.: memoria \"Nebulosa\".")
            if (term.length > 120) throw TerminalError(TerminalErrorCode.TOO_LONG, "Use um termo de até 120 caracteres.")
            TerminalCommand.Memory(term)
        }
        "skills" -> { noArgs(); TerminalCommand.Skills }
        "executar" -> {
            val first = args.firstOrNull() ?: throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
                "Informe o ID da skill. Ex.: executar lacreme.resumir_projeto. Digite skills para ver os IDs.")
            val id = (first as? TerminalToken.Word)?.text?.lowercase() ?: throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                "O ID da skill vem logo após executar, sem aspas. Ex.: executar lacreme.resumir_projeto.")
            if (PathLike.containsMatchIn(id)) throw TerminalError(TerminalErrorCode.PATH, "Use o ID da skill, não um caminho. Digite skills.")
            var positional: String? = null
            val named = linkedMapOf<String, String>()
            for (token in args.drop(1)) when (token) {
                is TerminalToken.Pair -> {
                    if (token.key in named) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "Campo repetido: ${token.key}.")
                    named[token.key] = token.value
                }
                is TerminalToken.Quoted, is TerminalToken.Word -> {
                    if (positional != null) throw TerminalError(TerminalErrorCode.EXTRA_ARGUMENT,
                        "Use aspas para texto com espaços. Ex.: executar lacreme.briefing_zeric \"Escreva um parágrafo\".")
                    positional = text(token)
                }
            }
            TerminalCommand.Run(id, positional, named)
        }
        "tarefas" -> { noArgs(); TerminalCommand.Tasks }
        "resultados" -> { noArgs(); TerminalCommand.Results }
        "status" -> TerminalCommand.Status(runId())
        "cancelar" -> TerminalCommand.Cancel(runId())
        "limpar" -> { noArgs(); TerminalCommand.Clear }
        "historico" -> { noArgs(); TerminalCommand.History }
        "fluxos" -> { noArgs(); TerminalCommand.Flows }
        "agentes" -> { noArgs(); TerminalCommand.Agents }
        "ferramentas" -> { noArgs(); TerminalCommand.Tools }
        "sugerir" -> {
            val text = single("o pedido entre aspas") ?: throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
                "Descreva o pedido. Ex.: sugerir \"contar palavras do resumo\".")
            if (text.isBlank()) throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT, "O pedido está vazio. Ex.: sugerir \"resumo privado\".")
            if (text.length > 300) throw TerminalError(TerminalErrorCode.TOO_LONG, "Use um pedido de até 300 caracteres.")
            TerminalCommand.Suggest(text)
        }
        "fluxo" -> {
            val words = args.map { text(it) ?: throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "“fluxo” recebe uma ação e um ID, não campo=valor.") }
            if (words.isEmpty()) throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
                "Informe a ação: fluxo iniciar ID, fluxo status ID, fluxo retomar ID ou fluxo cancelar ID. Digite fluxos para ver os IDs.")
            val action = normalizedLabel(words[0])
            if (action !in TerminalFlowActions) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                "Ação desconhecida: “${words[0].take(20)}”." + (TerminalFlowActions.map { it to editDistance(action, it) }.filter { it.second <= 2 }
                    .minByOrNull { it.second }?.let { " Você quis dizer “${it.first}”?" } ?: "") + " Use iniciar, status, retomar ou cancelar.")
            if (words.size > 2) throw TerminalError(TerminalErrorCode.EXTRA_ARGUMENT, "Use apenas: fluxo $action ID.")
            val raw = words.getOrNull(1) ?: throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
                "Informe o ID. Ex.: fluxo $action ${if (action == "iniciar") "fluxo.preparar_atualizacao" else "1a2b3c4d"}. Digite fluxos para ver os IDs.")
            val id = raw.lowercase()
            if (PathLike.containsMatchIn(id)) throw TerminalError(TerminalErrorCode.PATH, "Use o ID do fluxo, não um caminho. Digite fluxos.")
            if (action == "iniciar") {
                if (!FlowDefinitionPattern.matches(id)) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                    "ID de fluxo inválido. Ex.: fluxo iniciar fluxo.preparar_atualizacao. Digite fluxos para ver os IDs.")
            } else if (!RunIdPattern.matches(id) || id.length > 36) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                "ID inválido: use os 8 primeiros caracteres da execução mostrados em fluxos.")
            TerminalCommand.Flow(action, id)
        }
        else -> throw TerminalError(TerminalErrorCode.UNKNOWN, "Comando desconhecido. Digite ajuda.")
    }
}

/** Resolve o texto livre e os campos de `executar` contra as entradas declaradas pela skill. */
internal fun terminalSkillInputs(skill: SkillDefinition, command: TerminalCommand.Run): kotlin.Pair<Map<String, String>, SkillExecutor> {
    val known = skill.inputs.associateBy(SkillInput::name)
    val inputs = linkedMapOf<String, String>()
    var executor = defaultSkillExecutor(skill)
    for ((key, value) in command.named) {
        if (key == "executor") {
            val chosen = SkillExecutor.parse(value) ?: throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                "Executor inválido: use ${allowedSkillExecutors(skill).joinToString { it.key }}.")
            if (chosen !in allowedSkillExecutors(skill)) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
                "“${skill.name}” aceita: ${allowedSkillExecutors(skill).joinToString { it.key }}.")
            executor = chosen
            continue
        }
        if (key !in known) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
            "Entrada desconhecida: $key. " + (if (known.isEmpty()) "Esta skill não recebe entradas." else "Esta skill aceita: ${known.keys.joinToString()}."))
        inputs[key] = value
    }
    command.positional?.let { text ->
        val target = skill.inputs.firstOrNull { it.name !in inputs && !it.data } ?: throw TerminalError(TerminalErrorCode.EXTRA_ARGUMENT,
            if (skill.inputs.isEmpty()) "“${skill.name}” não recebe texto. Use apenas: executar ${skill.id}."
            else "Todas as entradas já foram informadas. Remova o texto extra.")
        inputs[target.name] = text
    }
    skill.inputs.filter { it.required && inputs[it.name].isNullOrBlank() }.firstOrNull()?.let { missing ->
        throw TerminalError(TerminalErrorCode.MISSING_ARGUMENT,
            "“${skill.name}” pede ${missing.name}: ${missing.description}. Ex.: executar ${skill.id} \"texto\".")
    }
    inputs.forEach { (key, value) ->
        val limit = known.getValue(key).limit
        if (value.length > limit) throw TerminalError(TerminalErrorCode.TOO_LONG, "“$key” excede $limit caracteres.")
    }
    return inputs to executor
}

// ---- 2. Escopo ----------------------------------------------------------------------------------------------

internal data class TerminalProjectView(val id: String, val title: String, val summary: String, val next: String,
    val files: Int, val memories: Int)
internal data class TerminalFile(val nodeId: String, val title: String, val source: String)
internal data class TerminalSkillView(val skill: SkillDefinition, val active: Boolean, val stale: Boolean)

/** Leitura somente do projeto pedido. A sessão filtra de novo por ID: um mundo que vaze dados não passa. */
internal interface TerminalWorld {
    fun project(projectId: String): TerminalProjectView?
    fun files(projectId: String): List<TerminalFile>
    fun memory(projectId: String, term: String): MemoryRecall
    fun skills(projectId: String): List<TerminalSkillView>
    fun runs(projectId: String): List<SkillRun>
    fun tasks(projectId: String): List<DelegationTask>
    /** O nó pertence ao recorte deste projeto (arquivos vinculados ou memória aprovada do espaço)? */
    fun ownsNode(projectId: String, nodeId: String): Boolean
    /** 0.7.8 · Fluxos salvos e execuções do projeto. Os padrões vazios mantêm mundos anteriores compatíveis. */
    fun workflows(projectId: String): List<WorkflowDefinition> = emptyList()
    fun workflowRuns(projectId: String): List<WorkflowRun> = emptyList()
    fun workflowIssues(projectId: String, def: WorkflowDefinition): List<WorkflowIssue> = emptyList()
    /** 0.7.9 · Executores e servidores MCP. Somente leitura: o Terminal nunca chama ferramenta. */
    fun agents(projectId: String): List<IntegrationEntry> = emptyList()
    fun integrations(): IntegrationsState = IntegrationsState()
}

internal fun shortRunId(id: String) = id.take(8)

/** Encontra uma execução deste projeto por prefixo. IDs de outros projetos não existem para o Terminal. */
internal fun findTerminalRun(runs: List<SkillRun>, projectId: String, id: String): SkillRun {
    val key = id.lowercase()
    val matches = runs.filter { it.projectId == projectId && it.id.startsWith(key) }
    return when (matches.size) {
        0 -> throw TerminalError(TerminalErrorCode.NOT_FOUND, "Nenhuma execução com ID $key neste projeto. Veja os IDs em tarefas ou resultados.")
        1 -> matches.single()
        else -> throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "Mais de uma execução começa com $key. Use mais caracteres: " +
            matches.take(3).joinToString { it.id.take(13) } + ".")
    }
}

// ---- 3 e 4. Sessão, autorização e efeitos -----------------------------------------------------------------

internal enum class TerminalLineKind(val prefix: String) { COMMAND("›"), OUTPUT(""), RESULT(""), NOTICE("·"), ERROR("!") }

internal data class TerminalAction(val label: String, val kind: Kind, val value: String) {
    enum class Kind { FILL, OPEN_NODE, OPEN_TASK, OPEN_WORKFLOW }
}

internal data class TerminalLine(val id: Long, val kind: TerminalLineKind, val text: String, val actions: List<TerminalAction> = emptyList())

internal sealed interface TerminalPending {
    val skillName: String
    data class Preparing(override val skillName: String, val skillId: String) : TerminalPending
    data class Preview(val run: SkillRun, val notes: List<String>) : TerminalPending { override val skillName get() = run.skillName }
    data class CancelRequest(val run: SkillRun) : TerminalPending { override val skillName get() = run.skillName }
    /** 0.7.8 · Prévia de início de fluxo. Confirmar só inicia: etapas que saem do aparelho pedem aprovação na tela do fluxo. */
    data class WorkflowStart(val definition: WorkflowDefinition, val steps: List<String>, val approvals: List<String>) : TerminalPending {
        override val skillName get() = definition.name
    }
    data class WorkflowCancel(val run: WorkflowRun) : TerminalPending { override val skillName get() = run.name }
}

internal enum class TerminalAccess { ASK, GRANTED, DENIED }

/** Estado de um espaço. Nada aqui é compartilhado entre projetos. */
internal data class TerminalSpace(
    val projectId: String,
    val title: String,
    val access: TerminalAccess = TerminalAccess.ASK,
    val input: String = "",
    val output: List<TerminalLine> = emptyList(),
    val pending: TerminalPending? = null,
    val watched: Map<String, SkillRunState> = emptyMap(),
    val cursor: Int? = null,
    val lastSubmit: String? = null,
    val lastSubmitAt: Long = 0,
    val restoredChecked: Boolean = false,
    /** 0.7.8 · Execuções de fluxo acompanhadas neste espaço: estado e progresso já mostrados. */
    val flows: Map<String, String> = emptyMap()
)

internal sealed interface TerminalEffect {
    val projectId: String
    data class Prepare(override val projectId: String, val skillId: String, val inputs: Map<String, String>, val executor: SkillExecutor) : TerminalEffect
    data class Confirm(override val projectId: String, val runId: String) : TerminalEffect
    data class Cancel(override val projectId: String, val runId: String) : TerminalEffect
    /** Prévia abandonada (troca de espaço, revogação, descarte): a execução preparada é cancelada, nada roda. */
    data class Discard(override val projectId: String, val runId: String) : TerminalEffect
    data class OpenNode(override val projectId: String, val nodeId: String) : TerminalEffect
    data class OpenTask(override val projectId: String, val taskId: String) : TerminalEffect
    data class SaveHistory(override val projectId: String) : TerminalEffect
    data class WorkflowStart(override val projectId: String, val definitionId: String) : TerminalEffect
    data class WorkflowResume(override val projectId: String, val runId: String) : TerminalEffect
    data class WorkflowCancel(override val projectId: String, val runId: String) : TerminalEffect
    data class OpenWorkflow(override val projectId: String, val runId: String) : TerminalEffect
}

private val terminalDate = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR"))
internal fun terminalTime(value: Long): String = synchronized(terminalDate) { terminalDate.format(java.util.Date(value)) }

internal fun clipTerminalText(text: String, limit: Int = MaxTerminalOutputChars): String =
    if (text.length <= limit) text else text.take(limit) + "\n… saída truncada: ${text.length - limit} caracteres omitidos. Abra o registro completo em Resultados."

/** Linha de estado de uma execução, com o tipo de pausa e o horário de retomada quando houver. */
internal fun terminalRunState(run: SkillRun): String = buildString {
    append("${run.skillName} · ${run.state.title} · id ${shortRunId(run.id)}")
    run.issue?.let { issue ->
        val pause = pauseKind(issue)
        append("\n").append(if (pause != PauseKind.NONE) "${pause.title} · " else "").append(issue)
    }
}

/**
 * Sessão do Terminal. Mantém um [TerminalSpace] por projeto, na memória: autorização, entrada, saída e prévia nunca
 * passam de um projeto para outro e não sobrevivem ao processo. O histórico de comandos é guardado à parte, por
 * projeto, sem credenciais. Não é thread-safe: use na thread principal.
 */
internal class TerminalSession(history: Map<String, List<String>> = emptyMap()) {
    private val spaces = linkedMapOf<String, TerminalSpace>()
    private val histories = history.mapValues { it.value.takeLast(MaxTerminalHistory) }.toMutableMap()
    private var lineId = 0L
    var currentId: String? = null
        private set

    val current: TerminalSpace? get() = currentId?.let(spaces::get)
    fun space(projectId: String): TerminalSpace? = spaces[projectId]
    fun history(projectId: String): List<String> = histories[projectId].orEmpty()
    fun allHistory(): Map<String, List<String>> = histories.filterValues { it.isNotEmpty() }

    private fun update(projectId: String, change: (TerminalSpace) -> TerminalSpace) {
        spaces[projectId]?.let { spaces[projectId] = change(it) }
    }

    private fun line(kind: TerminalLineKind, text: String, actions: List<TerminalAction> = emptyList()) =
        TerminalLine(++lineId, kind, clipTerminalText(text), actions.take(MaxTerminalListItems * 2))

    private fun print(projectId: String, vararg lines: TerminalLine) = update(projectId) { s ->
        s.copy(output = (s.output + lines).takeLast(MaxTerminalLines))
    }

    private fun error(projectId: String, text: String) = print(projectId, line(TerminalLineKind.ERROR, text))

    /**
     * Troca o espaço do Terminal. O espaço anterior perde a prévia em aberto (cancelada, nada roda) e não empresta
     * autorização, entrada nem saída ao novo. Devolve os efeitos a realizar.
     */
    fun focus(projectId: String?, title: String?, world: TerminalWorld?): List<TerminalEffect> {
        val effects = mutableListOf<TerminalEffect>()
        val previous = currentId
        if (previous != null && previous != projectId) effects += abandonPending(previous,
            "Prévia descartada porque você trocou de projeto. Nada foi executado.")
        currentId = projectId
        if (projectId == null) return effects
        val existing = spaces[projectId]
        spaces[projectId] = (existing ?: TerminalSpace(projectId, title ?: "Projeto")).copy(title = title ?: existing?.title ?: "Projeto", cursor = null)
        if (world != null) restore(projectId, world)
        return effects
    }

    /** Projeto apagado enquanto o Terminal estava aberto: nada mais é lido nem executado ali. */
    fun projectGone(projectId: String): List<TerminalEffect> {
        val effects = abandonPending(projectId, "O projeto não existe mais. A prévia foi descartada e nada foi executado.")
        update(projectId) { it.copy(access = TerminalAccess.ASK) }
        if (currentId == projectId) currentId = null
        return effects
    }

    private fun abandonPending(projectId: String, reason: String): List<TerminalEffect> {
        val space = spaces[projectId] ?: return emptyList()
        val effect = when (val p = space.pending) {
            is TerminalPending.Preview -> TerminalEffect.Discard(projectId, p.run.id)
            else -> null
        }
        if (space.pending != null) {
            update(projectId) { it.copy(pending = null) }
            if (space.pending !is TerminalPending.CancelRequest && space.pending !is TerminalPending.WorkflowCancel)
                print(projectId, line(TerminalLineKind.NOTICE, reason))
        }
        return listOfNotNull(effect)
    }

    /** Após a recriação do processo: execuções do Terminal interrompidas são sinalizadas; as que aguardam retorno são acompanhadas. */
    private fun restore(projectId: String, world: TerminalWorld) {
        val space = spaces[projectId] ?: return
        if (space.restoredChecked) return
        val mine = world.runs(projectId).filter { it.projectId == projectId && it.origin == SkillOrigin.TERMINAL }
        val interrupted = mine.filter { it.state == SkillRunState.INTERRUPTED }
        val waiting = mine.filter { it.state == SkillRunState.WAITING || it.state == SkillRunState.RUNNING }
        update(projectId) { it.copy(restoredChecked = true, watched = it.watched + waiting.associate { r -> r.id to r.state }) }
        if (interrupted.isNotEmpty()) print(projectId, line(TerminalLineKind.NOTICE,
            "${interrupted.size} execução(ões) do Terminal foram interrompidas quando o app fechou. Nada foi reenviado automaticamente.",
            interrupted.take(5).map { TerminalAction("status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(it.id)}") }))
        if (waiting.isNotEmpty()) print(projectId, line(TerminalLineKind.NOTICE,
            "${waiting.size} execução(ões) do Terminal seguem em andamento ou aguardando retorno manual.",
            waiting.take(5).map { TerminalAction("status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(it.id)}") }))
    }

    fun authorize(): Boolean {
        val id = currentId ?: return false
        if (spaces[id]?.access == TerminalAccess.GRANTED) return false
        update(id) { it.copy(access = TerminalAccess.GRANTED) }
        print(id, line(TerminalLineKind.NOTICE, "Leitura local de ${spaces.getValue(id).title} autorizada nesta sessão. Revogue quando quiser."))
        return true
    }

    fun deny() {
        val id = currentId ?: return
        update(id) { it.copy(access = TerminalAccess.DENIED) }
        print(id, line(TerminalLineKind.NOTICE, "Autorização negada. O Terminal não lê dados deste projeto. ajuda e limpar continuam disponíveis."))
    }

    fun revoke(): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        val effects = abandonPending(id, "Prévia descartada: a autorização foi revogada. Nada foi executado.")
        update(id) { it.copy(access = TerminalAccess.ASK) }
        print(id, line(TerminalLineKind.NOTICE, "Autorização revogada. Nada mais é lido até você autorizar de novo."))
        return effects
    }

    fun setInput(text: String) {
        val id = currentId ?: return
        update(id) { it.copy(input = text.take(MaxTerminalInput + 40), cursor = null) }
    }

    /** Uma sugestão, um exemplo ou um ID tocado só preenchem o campo. Nunca executam. */
    fun fill(text: String) = setInput(text)

    /** Recupera o comando anterior (ou o seguinte) para o campo, sem executar. */
    fun recall(older: Boolean) {
        val id = currentId ?: return
        val items = history(id)
        if (items.isEmpty()) return
        update(id) { s ->
            val position = when {
                s.cursor == null -> if (older) items.lastIndex else return@update s
                older -> (s.cursor - 1).coerceAtLeast(0)
                else -> s.cursor + 1
            }
            if (position > items.lastIndex) s.copy(cursor = null, input = "") else s.copy(cursor = position, input = items[position])
        }
    }

    fun clearOutput() {
        val id = currentId ?: return
        update(id) { it.copy(output = emptyList()) }
    }

    fun eraseHistory(): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        histories[id] = emptyList()
        update(id) { it.copy(cursor = null) }
        print(id, line(TerminalLineKind.NOTICE, "Histórico de comandos deste projeto apagado. Saída, tarefas e resultados não mudaram."))
        return listOf(TerminalEffect.SaveHistory(id))
    }

    private fun remember(projectId: String, command: String): Boolean {
        if (containsCredential(command) || command.length > MaxTerminalInput || command.isBlank()) return false
        val list = histories[projectId].orEmpty()
        if (list.lastOrNull() == command) return false
        histories[projectId] = (list + command).takeLast(MaxTerminalHistory)
        return true
    }

    /**
     * Interpreta e executa a entrada do espaço atual. Toque duplo e Enter simultâneo: a entrada é esvaziada na hora e
     * o mesmo texto dentro de [TerminalRepeatWindowMs] é ignorado; com uma prévia sendo preparada, nada novo começa.
     */
    fun submit(world: TerminalWorld, now: Long): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        val space = spaces.getValue(id)
        val raw = space.input.trim()
        if (raw.isEmpty()) return emptyList()
        if (raw == space.lastSubmit && now - space.lastSubmitAt < TerminalRepeatWindowMs) {
            update(id) { it.copy(input = "") }
            return emptyList()
        }
        update(id) { it.copy(input = "", cursor = null, lastSubmit = raw, lastSubmitAt = now) }
        val effects = mutableListOf<TerminalEffect>()
        val safeEcho = if (containsCredential(raw)) "(entrada com credencial omitida)" else raw.take(MaxTerminalInput)
        print(id, line(TerminalLineKind.COMMAND, safeEcho))
        if (remember(id, raw)) effects += TerminalEffect.SaveHistory(id)
        try {
            effects += run(id, parseTerminalCommand(raw), world)
        } catch (e: TerminalError) {
            error(id, e.message ?: "Comando inválido.")
        }
        return effects
    }

    private fun requireAccess(id: String, world: TerminalWorld): TerminalProjectView {
        val project = world.project(id)?.takeIf { it.id == id } ?: throw TerminalError(TerminalErrorCode.NO_PROJECT,
            "O projeto não existe mais. Escolha outro espaço; nada foi lido.")
        val space = spaces.getValue(id)
        if (space.access != TerminalAccess.GRANTED) throw TerminalError(TerminalErrorCode.NOT_AUTHORIZED,
            if (space.access == TerminalAccess.DENIED) "Autorização negada para ${project.title}. Toque em Autorizar para permitir a leitura local nesta sessão. Nada foi lido."
            else "Autorize o Terminal em ${project.title} para ler os dados deste projeto. Nada foi lido.")
        return project
    }

    private fun run(id: String, command: TerminalCommand, world: TerminalWorld): List<TerminalEffect> {
        when (command) {
            is TerminalCommand.Help -> { print(id, line(TerminalLineKind.OUTPUT, terminalHelp(command.topic), helpActions(command.topic))); return emptyList() }
            TerminalCommand.Clear -> { clearOutput(); return emptyList() }
            TerminalCommand.History -> {
                val items = history(id)
                print(id, line(TerminalLineKind.OUTPUT, if (items.isEmpty()) "Nenhum comando no histórico deste projeto."
                    else "Histórico deste projeto (${items.size}/$MaxTerminalHistory). Toque para preencher, sem executar.",
                    items.takeLast(MaxTerminalListItems).reversed().map { TerminalAction(it.take(48), TerminalAction.Kind.FILL, it) }))
                return emptyList()
            }
            else -> Unit
        }
        val project = requireAccess(id, world)
        return when (command) {
            TerminalCommand.Project -> { projectReport(id, project, world); emptyList() }
            is TerminalCommand.Files -> { filesReport(id, command.filter, world); emptyList() }
            is TerminalCommand.Memory -> { memoryReport(id, project, command.term, world); emptyList() }
            TerminalCommand.Skills -> { skillsReport(id, project, world); emptyList() }
            TerminalCommand.Tasks -> { tasksReport(id, world); emptyList() }
            TerminalCommand.Results -> { resultsReport(id, world); emptyList() }
            is TerminalCommand.Status -> { statusReport(id, findTerminalRun(world.runs(id), id, command.id), world); emptyList() }
            is TerminalCommand.Cancel -> requestCancel(id, findTerminalRun(world.runs(id), id, command.id))
            is TerminalCommand.Run -> prepare(id, project, command, world)
            TerminalCommand.Flows -> { flowsReport(id, project, world); emptyList() }
            is TerminalCommand.Flow -> flow(id, project, command, world)
            TerminalCommand.Agents -> { agentsReport(id, project, world); emptyList() }
            TerminalCommand.Tools -> { toolsReport(id, project, world); emptyList() }
            is TerminalCommand.Suggest -> { suggestReport(id, command.text, world); emptyList() }
            else -> emptyList()
        }
    }

    private fun projectReport(id: String, project: TerminalProjectView, world: TerminalWorld) {
        val tasks = world.tasks(id).filter { it.projectId == id }
        val open = tasks.filter { it.state !in setOf(DelegationState.DONE, DelegationState.CANCELLED) }
        val runs = world.runs(id).filter { it.projectId == id }
        val active = world.skills(id).count { it.active }
        val next = when {
            project.next.isNotBlank() -> "Próxima ação registrada: ${project.next}"
            open.isNotEmpty() -> "Próxima ação não registrada. Sugestão (não registrada): ${open.first().request.take(120)}"
            else -> "Próxima ação não registrada. Defina em Workspace → Resumo → Editar visão geral."
        }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            append("${project.title}\n")
            append("Resumo: ${project.summary.ifBlank { "não registrado" }}\n")
            append("$next\n")
            append("Arquivos ${project.files} · Memórias ${project.memories} · Tarefas ${open.size} aberta(s) de ${tasks.size} · " +
                "Skills ativas $active · Execuções em aberto ${runs.count { it.state.open }}")
        }, listOf(TerminalAction("arquivos", TerminalAction.Kind.FILL, "arquivos"), TerminalAction("tarefas", TerminalAction.Kind.FILL, "tarefas"),
            TerminalAction("skills", TerminalAction.Kind.FILL, "skills"))))
    }

    private fun filesReport(id: String, filter: String?, world: TerminalWorld) {
        val key = filter?.let(::normalizedLabel)
        val all = world.files(id).filter { world.ownsNode(id, it.nodeId) }
        val rows = all.filter { key == null || key in normalizedLabel(it.title + " " + it.source) }
        if (rows.isEmpty()) {
            print(id, line(TerminalLineKind.OUTPUT, if (all.isEmpty()) "Nenhum arquivo vinculado a este projeto. Vincule em Workspace → Vínculos."
                else "Nenhum arquivo vinculado com “${filter.orEmpty().take(40)}”."))
            return
        }
        print(id, line(TerminalLineKind.OUTPUT, "${rows.size} arquivo(s) vinculado(s)" + (if (rows.size > MaxTerminalListItems) ", mostrando $MaxTerminalListItems" else "") + ":\n" +
            rows.take(MaxTerminalListItems).joinToString("\n") { "• ${it.title.take(80)} · ${it.source.take(60)}" },
            rows.take(MaxTerminalListItems).map { TerminalAction("Abrir ${it.title.take(28)}", TerminalAction.Kind.OPEN_NODE, it.nodeId) }))
    }

    private fun memoryReport(id: String, project: TerminalProjectView, term: String, world: TerminalWorld) {
        val recall = world.memory(id, term)
        val found = recall.found.filter { world.ownsNode(id, it.node.id) }
        if (found.isEmpty()) {
            print(id, line(TerminalLineKind.OUTPUT, "Nenhum registro aprovado sobre “${term.take(60)}” em ${project.title}. Nada foi inventado." +
                (recall.unknownTerms.takeIf { it.isNotEmpty() }?.let { " Termos sem registro: ${it.joinToString()}." } ?: "")))
            return
        }
        print(id, line(TerminalLineKind.OUTPUT, "Memória de ${project.title} · “${term.take(60)}” · ${found.size} registro(s):\n" +
            found.joinToString("\n") { item ->
                "• ${item.node.title.take(80)} · ${item.status.title}\n  ${item.node.body.replace(Regex("\\s+"), " ").trim().take(220).ifBlank { "Sem texto além do título." }}\n  Origem: ${item.source.take(80)}"
            } + (if (found.any { it.status != KnowledgeStatus.FACT }) "\nHipóteses e registros substituídos não são fatos atuais." else ""),
            found.map { TerminalAction("Origem · ${it.node.title.take(24)}", TerminalAction.Kind.OPEN_NODE, it.node.id) }))
    }

    private fun skillsReport(id: String, project: TerminalProjectView, world: TerminalWorld) {
        val all = world.skills(id)
        val active = all.filter { it.active }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            append(if (active.isEmpty()) "Nenhuma skill ativa em ${project.title}. Ative em Workspace → Skills.\n" else "Skills ativas em ${project.title}:\n")
            active.forEach { v ->
                append("• ${v.skill.id} · ${v.skill.name} v${v.skill.version}\n  Executor: ${defaultSkillExecutor(v.skill).key}")
                val others = allowedSkillExecutors(v.skill) - defaultSkillExecutor(v.skill)
                if (others.isNotEmpty()) append(" (permitidos: ${others.joinToString { it.key }})")
                if (v.skill.inputs.isNotEmpty()) append(" · Entradas: " + v.skill.inputs.joinToString { it.name + if (it.required) "*" else "" })
                append("\n")
            }
            val inactive = all.filterNot { it.active }
            if (inactive.isNotEmpty()) append("Inativas aqui: " + inactive.joinToString { it.skill.id + if (it.stale) " (revisar alcance)" else "" })
        }.trimEnd(), active.map { TerminalAction("executar ${it.skill.id.removePrefix(BuiltinSkillPrefix)}", TerminalAction.Kind.FILL, "executar ${it.skill.id}") }))
    }

    private fun tasksReport(id: String, world: TerminalWorld) {
        val tasks = world.tasks(id).filter { it.projectId == id }.sortedByDescending { it.created }
        val runs = world.runs(id).filter { it.projectId == id && it.state.open }.sortedByDescending { it.updated }
        if (tasks.isEmpty() && runs.isEmpty()) { print(id, line(TerminalLineKind.OUTPUT, "Nenhuma tarefa nem execução em aberto neste projeto.")); return }
        val shown = tasks.take(MaxTerminalListItems)
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            if (tasks.isNotEmpty()) append("Tarefas do escritório (${tasks.size}):\n")
            shown.forEach { t -> append("• ${t.request.take(90)} · ${t.state.title} · ${t.stages.count { it.attempt == Attempt.DONE }}/${t.stages.size}\n") }
            if (runs.isNotEmpty()) append("Execuções de skills em aberto (${runs.size}):\n")
            runs.take(MaxTerminalListItems).forEach { r -> append("• ${r.skillName} · ${r.state.title} · id ${shortRunId(r.id)}\n") }
        }.trimEnd(), shown.map { TerminalAction("Abrir · ${it.request.take(22)}", TerminalAction.Kind.OPEN_TASK, it.id) } +
            runs.take(MaxTerminalListItems).map { TerminalAction("status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(it.id)}") }))
    }

    private fun resultsReport(id: String, world: TerminalWorld) {
        val tasks = world.tasks(id).filter { it.projectId == id && it.stages.any { s -> s.text != null || s.artifact != null } }
            .sortedByDescending { it.created }
        val runs = world.runs(id).filter { it.projectId == id && it.taskId == null && it.state == SkillRunState.DONE }
            .sortedByDescending { it.updated }
        if (tasks.isEmpty() && runs.isEmpty()) { print(id, line(TerminalLineKind.OUTPUT, "Nenhum resultado registrado neste projeto.")); return }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            tasks.take(MaxTerminalListItems).forEach { t ->
                val stage = t.stages.lastOrNull { it.text != null || it.artifact != null }
                append("• Tarefa · ${t.request.take(70)} · ${stage?.route?.name ?: "Retorno manual"}\n  ")
                append((stage?.text ?: stage?.artifact?.let { "Arquivo ${it.mime}" }).orEmpty().replace(Regex("\\s+"), " ").take(160)).append("\n")
            }
            runs.take(MaxTerminalListItems).forEach { r ->
                append("• Skill · ${r.skillName} · ${terminalTime(r.updated)} · id ${shortRunId(r.id)}\n  ")
                append(r.result.orEmpty().replace(Regex("\\s+"), " ").take(160)).append("\n")
            }
        }.trimEnd(), tasks.take(MaxTerminalListItems).map { TerminalAction("Abrir · ${it.request.take(22)}", TerminalAction.Kind.OPEN_TASK, it.id) } +
            runs.take(MaxTerminalListItems).map { TerminalAction("status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(it.id)}") }))
    }

    private fun statusReport(id: String, run: SkillRun, world: TerminalWorld) {
        val tasks = world.tasks(id).filter { it.projectId == id }
        val result = skillRunResult(run, tasks)
        val actions = mutableListOf<TerminalAction>()
        run.taskId?.takeIf { t -> tasks.any { it.id == t } }?.let { actions += TerminalAction("Abrir tarefa", TerminalAction.Kind.OPEN_TASK, it) }
        if (run.state.open) actions += TerminalAction("cancelar ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "cancelar ${shortRunId(run.id)}")
        if (run.state in setOf(SkillRunState.FAILED, SkillRunState.INTERRUPTED, SkillRunState.CANCELLED))
            actions += TerminalAction("executar de novo", TerminalAction.Kind.FILL, "executar ${run.skillId}")
        run.sources.filter { world.ownsNode(id, it.nodeId) }.take(6).forEach {
            actions += TerminalAction("Origem · ${it.title.take(24)}", TerminalAction.Kind.OPEN_NODE, it.nodeId)
        }
        print(id, line(if (run.state == SkillRunState.DONE) TerminalLineKind.RESULT else TerminalLineKind.OUTPUT, buildString {
            append(terminalRunState(run)).append("\n")
            append("Skill ${run.skillId} v${run.skillVersion} · ${run.executor.title}${run.engine?.let { " ($it)" }.orEmpty()} · origem ${run.origin.title}\n")
            append("Destino: ${run.destination}\n")
            append("Criada ${terminalTime(run.created)} · atualizada ${terminalTime(run.updated)}" + (if (run.attempt > 1) " · tentativa ${run.attempt}" else "") + "\n")
            if (run.state == SkillRunState.WAITING) append("Aguardando: aprove a tarefa, copie o pedido, envie manualmente na aba e cole a resposta em “Registrar resultado”.\n")
            if (run.state == SkillRunState.PREPARED) append("Prévia aguardando confirmação em outra tela. Confirme lá ou cancele aqui.\n")
            result?.let { append("\n").append(it) }
        }.trimEnd(), actions))
    }

    private fun requestCancel(id: String, run: SkillRun): List<TerminalEffect> {
        if (!run.state.open) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT,
            "${run.skillName} (id ${shortRunId(run.id)}) já está ${run.state.title.lowercase()}. Nada a cancelar.")
        val space = spaces.getValue(id)
        if (space.pending is TerminalPending.Preparing || space.pending is TerminalPending.Preview) throw TerminalError(TerminalErrorCode.BUSY,
            "Há uma prévia em aberto. Confirme ou descarte antes de cancelar outra execução.")
        update(id) { it.copy(pending = TerminalPending.CancelRequest(run)) }
        return emptyList()
    }

    fun confirmCancel(world: TerminalWorld): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        (spaces[id]?.pending as? TerminalPending.WorkflowCancel)?.let { return confirmFlowCancel(id, it, world) }
        val pending = spaces[id]?.pending as? TerminalPending.CancelRequest ?: return emptyList()
        update(id) { it.copy(pending = null) }
        val fresh = world.runs(id).firstOrNull { it.id == pending.run.id && it.projectId == id }
        if (fresh == null || !fresh.state.open || spaces.getValue(id).access != TerminalAccess.GRANTED) {
            error(id, "A execução mudou de estado ou a autorização foi revogada. Nada foi cancelado.")
            return emptyList()
        }
        update(id) { it.copy(watched = it.watched + (fresh.id to fresh.state)) }
        print(id, line(TerminalLineKind.NOTICE, "Cancelamento pedido para ${fresh.skillName} (id ${shortRunId(fresh.id)})." +
            if (fresh.state == SkillRunState.WAITING) " Cancelar aqui não desfaz um envio manual já feito na aba." else ""))
        return listOf(TerminalEffect.Cancel(id, fresh.id))
    }

    fun keepRunning() {
        val id = currentId ?: return
        if (spaces[id]?.pending is TerminalPending.CancelRequest || spaces[id]?.pending is TerminalPending.WorkflowCancel) {
            update(id) { it.copy(pending = null) }
            print(id, line(TerminalLineKind.NOTICE, "Nada foi cancelado."))
        }
    }

    private fun prepare(id: String, project: TerminalProjectView, command: TerminalCommand.Run, world: TerminalWorld): List<TerminalEffect> {
        val space = spaces.getValue(id)
        if (space.pending != null) throw TerminalError(TerminalErrorCode.BUSY,
            "Há uma prévia ou um pedido em aberto. Confirme ou descarte antes de executar outra skill.")
        val view = world.skills(id).firstOrNull { it.skill.id == command.skillId } ?: throw TerminalError(TerminalErrorCode.NOT_FOUND,
            "Skill “${command.skillId.take(60)}” não existe na biblioteca. Digite skills para ver os IDs.")
        if (!view.active) throw TerminalError(TerminalErrorCode.INACTIVE,
            if (view.stale) "“${view.skill.name}” tem versão nova com alcance a revisar em ${project.title}. Revise em Workspace → Skills."
            else "“${view.skill.name}” não está ativa em ${project.title}. Ative em Workspace → Skills e revise o alcance.")
        val (inputs, executor) = terminalSkillInputs(view.skill, command)
        update(id) { it.copy(pending = TerminalPending.Preparing(view.skill.name, view.skill.id)) }
        print(id, line(TerminalLineKind.NOTICE, "Preparando a prévia de ${view.skill.name} em ${project.title}. Nada é executado antes da sua confirmação."))
        return listOf(TerminalEffect.Prepare(id, view.skill.id, inputs, executor))
    }

    /**
     * Resultado da preparação. Chega de forma assíncrona: só vira prévia se o espaço ainda for o atual, autorizado e
     * esperando esta skill. Caso contrário a execução preparada é descartada e nada roda.
     */
    fun prepared(projectId: String, preparation: SkillPreparation): List<TerminalEffect> {
        val space = spaces[projectId]
        val waiting = space?.pending as? TerminalPending.Preparing
        when (preparation) {
            is SkillPreparation.Blocked -> {
                if (waiting != null) update(projectId) { it.copy(pending = null) }
                if (space != null) print(projectId, line(TerminalLineKind.ERROR, "Prévia recusada. Nada foi executado:\n" +
                    preparation.reasons.joinToString("\n") { "• $it" }))
                return emptyList()
            }
            is SkillPreparation.Ready -> {
                val run = preparation.run
                val valid = space != null && waiting != null && waiting.skillId == run.skillId && run.projectId == projectId &&
                    currentId == projectId && space.access == TerminalAccess.GRANTED
                if (!valid) {
                    if (space != null && waiting != null) update(projectId) { it.copy(pending = null) }
                    if (space != null) print(projectId, line(TerminalLineKind.NOTICE, "Prévia de ${run.skillName} descartada: o espaço mudou ou a autorização foi revogada. Nada foi executado."))
                    return listOf(TerminalEffect.Discard(projectId, run.id))
                }
                update(projectId) { it.copy(pending = TerminalPending.Preview(run, preparation.notes)) }
                return emptyList()
            }
        }
    }

    fun prepareFailed(projectId: String, reason: String) {
        if (spaces[projectId]?.pending is TerminalPending.Preparing) update(projectId) { it.copy(pending = null) }
        if (spaces[projectId] != null) error(projectId, "Não foi possível preparar a prévia: $reason Nada foi executado.")
    }

    /** Confirmação explícita da prévia mostrada. Um segundo toque não encontra prévia e não faz nada. */
    fun confirmPreview(world: TerminalWorld): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        (spaces[id]?.pending as? TerminalPending.WorkflowStart)?.let { return confirmFlowStart(id, it, world) }
        val preview = spaces[id]?.pending as? TerminalPending.Preview ?: return emptyList()
        update(id) { it.copy(pending = null) }
        val run = preview.run
        val project = world.project(id)
        val reason = when {
            run.projectId != id -> "Esta prévia é de outro projeto."
            project == null -> "O projeto não existe mais."
            spaces.getValue(id).access != TerminalAccess.GRANTED -> "A autorização do Terminal foi revogada."
            world.skills(id).none { it.skill.id == run.skillId && it.active } -> "A skill foi desativada neste projeto."
            else -> null
        }
        if (reason != null) {
            error(id, "$reason Nada foi executado.")
            return listOf(TerminalEffect.Discard(id, run.id))
        }
        update(id) { it.copy(watched = it.watched + (run.id to SkillRunState.PREPARED)) }
        print(id, line(TerminalLineKind.NOTICE, "Confirmado: ${run.skillName} · id ${shortRunId(run.id)}. Acompanhe aqui ou com status ${shortRunId(run.id)}.",
            listOf(TerminalAction("status ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(run.id)}"))))
        return listOf(TerminalEffect.Confirm(id, run.id))
    }

    fun discardPreview(): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        if (spaces[id]?.pending is TerminalPending.WorkflowStart) {
            update(id) { it.copy(pending = null) }
            print(id, line(TerminalLineKind.NOTICE, "Prévia do fluxo descartada. Nada foi iniciado."))
            return emptyList()
        }
        val preview = spaces[id]?.pending as? TerminalPending.Preview ?: return emptyList()
        update(id) { it.copy(pending = null) }
        print(id, line(TerminalLineKind.NOTICE, "Prévia descartada. Nada foi executado."))
        return listOf(TerminalEffect.Discard(id, preview.run.id))
    }

    /** A confirmação foi recusada pela reconferência do Skills Engine (alcance, projeto, prévia desatualizada). */
    fun confirmRefused(projectId: String, runId: String, reason: String) {
        update(projectId) { it.copy(watched = it.watched - runId) }
        if (spaces[projectId] != null) error(projectId, "Execução não iniciada: $reason")
    }

    /**
     * Acompanha as execuções confirmadas pelo Terminal. Cada mudança de estado é escrita só no espaço de origem,
     * mesmo que o usuário esteja em outro projeto. Execuções de outro projeto nunca entram.
     */
    fun observe(runs: List<SkillRun>, world: TerminalWorld) {
        for (space in spaces.values.toList()) {
            if (space.watched.isEmpty()) continue
            var watched = space.watched
            for ((runId, last) in space.watched) {
                val run = runs.firstOrNull { it.id == runId }
                if (run == null || run.projectId != space.projectId) { watched = watched - runId; continue }
                if (run.state == last) continue
                val finished = run.state in setOf(SkillRunState.DONE, SkillRunState.CANCELLED, SkillRunState.FAILED, SkillRunState.INTERRUPTED)
                watched = if (finished) watched - runId else watched + (runId to run.state)
                if (run.state == SkillRunState.PREPARED) continue
                val allowed = spaces[space.projectId]?.access == TerminalAccess.GRANTED
                val result = if (run.state == SkillRunState.DONE && allowed)
                    skillRunResult(run, world.tasks(space.projectId).filter { it.projectId == space.projectId }) else null
                val actions = buildList {
                    run.taskId?.let { add(TerminalAction("Abrir tarefa", TerminalAction.Kind.OPEN_TASK, it)) }
                    add(TerminalAction("status ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "status ${shortRunId(run.id)}"))
                }
                val text = buildString {
                    append(terminalRunState(run))
                    if (run.state == SkillRunState.WAITING) append("\nAprove a tarefa, copie o pedido, envie manualmente na aba e cole a resposta em “Registrar resultado”.")
                    if (run.state == SkillRunState.DONE && !allowed) append("\nAutorize o Terminal para ver o resultado aqui.")
                    result?.let { append("\n\n").append(it) }
                }
                print(space.projectId, line(when (run.state) {
                    SkillRunState.DONE -> TerminalLineKind.RESULT
                    SkillRunState.FAILED, SkillRunState.INTERRUPTED -> TerminalLineKind.ERROR
                    else -> TerminalLineKind.NOTICE
                }, text, actions))
            }
            update(space.projectId) { it.copy(watched = watched) }
        }
    }

    // ---- 0.7.8 · Fluxos ------------------------------------------------------------------------------------------

    private fun flowLine(run: WorkflowRun) = "${run.name} · ${run.state.title} · ${run.progress} · id ${shortRunId(run.id)}"

    private fun flowsReport(id: String, project: TerminalProjectView, world: TerminalWorld) {
        val defs = world.workflows(id).filter { it.projectId == id }
        val runs = world.workflowRuns(id).filter { it.projectId == id }.sortedByDescending { it.created }
        val open = runs.filter { it.state.open }
        if (defs.isEmpty() && runs.isEmpty()) {
            print(id, line(TerminalLineKind.OUTPUT, "Nenhum fluxo salvo em ${project.title}. Crie em Workspace → Fluxos (há dois modelos prontos)."))
            return
        }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            if (defs.isNotEmpty()) append("Fluxos de ${project.title}:\n")
            defs.take(MaxTerminalListItems).forEach { d ->
                append("• ${d.id} · ${d.name} · ${d.steps.size} etapa(s) · rev ${d.revision}")
                if (!d.enabled) append(" · desativado")
                blockingIssues(world.workflowIssues(id, d)).firstOrNull()?.let { append("\n  Bloqueado: ${it.text.take(140)}") }
                append("\n")
            }
            if (open.isNotEmpty()) append("Execuções em aberto (${open.size}):\n")
            open.take(MaxTerminalListItems).forEach { append("• ${flowLine(it)}\n") }
            val closed = runs.filterNot { it.state.open }.take(5)
            if (closed.isNotEmpty()) append("Recentes:\n")
            closed.forEach { append("• ${flowLine(it)}\n") }
        }.trimEnd(), defs.filter { it.enabled }.take(MaxTerminalListItems).map { TerminalAction("iniciar ${it.id.take(28)}", TerminalAction.Kind.FILL, "fluxo iniciar ${it.id}") } +
            open.take(MaxTerminalListItems).map { TerminalAction("status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "fluxo status ${shortRunId(it.id)}") }))
    }

    private fun agentsReport(id: String, project: TerminalProjectView, world: TerminalWorld) {
        val entries = world.agents(id)
        if (entries.isEmpty()) {
            print(id, line(TerminalLineKind.OUTPUT, "Nenhum executor cadastrado. Abra Workspace → Integrações."))
            return
        }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            append("Executores para ${project.title} (pronto = verificado, não só configurado):\n")
            entries.take(MaxTerminalListItems).forEach { e ->
                append("• ${e.name} · ${e.kind.short} · ${if (e.ready) "pronto" else "não verificado"}")
                append(if (e.activeHere) " · ativo aqui" else " · inativo aqui")
                append("\n  Origem: ${e.origin.take(80)} · Destino: ${e.destination.take(80)}")
                append("\n  Dados: ${e.data.take(120)}\n")
            }
        }.trimEnd()))
    }

    private fun toolsReport(id: String, project: TerminalProjectView, world: TerminalWorld) {
        val servers = world.integrations().servers.filter { it.activeIn(id) }
        if (servers.isEmpty()) {
            print(id, line(TerminalLineKind.OUTPUT, "Nenhum servidor MCP ativo em ${project.title}. Ative em Workspace → Integrações. Nada é ativado por padrão."))
            return
        }
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            servers.forEach { s ->
                append("${s.name} → ${s.destination} · ${s.status.title}\n")
                if (s.tools.isEmpty()) append("  Teste o servidor para listar as ferramentas.\n")
                s.tools.take(MaxTerminalListItems).forEach { t ->
                    append("• ${t.name}")
                    if (t.support.supported) append(" (${t.support.params.joinToString { p -> p.name }.ifEmpty { "sem entradas" }})")
                    else append(" · bloqueada: ${t.support.issue?.take(100) ?: "esquema não suportado"}")
                    append("\n")
                }
            }
            append("Ferramentas só rodam como etapa de fluxo, com aprovação dos argumentos exatos.")
        }))
    }

    private fun suggestReport(id: String, text: String, world: TerminalWorld) {
        val s = suggestExecutor(text, world.agents(id), world.integrations(), id)
        print(id, line(TerminalLineKind.OUTPUT, buildString {
            append("Sugestão: ${s.entry?.name ?: "skills locais"}")
            s.tool?.let { append(" · ferramenta $it") }
            append("\n${s.reason}\n${s.basis}")
        }))
    }

    private fun findFlowRun(id: String, key: String, world: TerminalWorld): WorkflowRun {
        val matches = world.workflowRuns(id).filter { it.projectId == id && it.id.startsWith(key) }
        return when (matches.size) {
            0 -> throw TerminalError(TerminalErrorCode.NOT_FOUND, "Nenhuma execução de fluxo com ID $key neste projeto. Digite fluxos para ver os IDs.")
            1 -> matches.single()
            else -> throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "Mais de uma execução começa com $key. Use mais caracteres.")
        }
    }

    private fun flow(id: String, project: TerminalProjectView, command: TerminalCommand.Flow, world: TerminalWorld): List<TerminalEffect> {
        val space = spaces.getValue(id)
        when (command.action) {
            "iniciar" -> {
                if (space.pending != null) throw TerminalError(TerminalErrorCode.BUSY, "Há uma prévia ou um pedido em aberto. Confirme ou descarte antes.")
                val def = world.workflows(id).firstOrNull { it.projectId == id && it.id == command.id } ?: throw TerminalError(TerminalErrorCode.NOT_FOUND,
                    if (command.id.startsWith(WorkflowTemplatePrefix)) "Modelos são salvos no projeto antes de rodar: Workspace → Fluxos → Usar modelo."
                    else "Fluxo “${command.id.take(60)}” não existe em ${project.title}. Digite fluxos para ver os IDs.")
                if (!def.enabled) throw TerminalError(TerminalErrorCode.INACTIVE, "“${def.name}” está desativado. Ative em Workspace → Fluxos.")
                world.workflowRuns(id).firstOrNull { it.projectId == id && it.definitionId == def.id && it.state.open }?.let {
                    throw TerminalError(TerminalErrorCode.BUSY, "Já existe uma execução em aberto de “${def.name}”: id ${shortRunId(it.id)} · ${it.state.title}. " +
                        "Use fluxo status ${shortRunId(it.id)} ou fluxo retomar ${shortRunId(it.id)}.")
                }
                val blocking = blockingIssues(world.workflowIssues(id, def))
                if (blocking.isNotEmpty()) throw TerminalError(TerminalErrorCode.INACTIVE, "Fluxo não pode iniciar:\n" + blocking.take(6).joinToString("\n") { "• ${it.text}" })
                val skills = world.skills(id).associateBy { it.skill.id }
                val steps = def.steps.mapIndexed { i, s ->
                    "${i + 1}. ${skills[s.skillId]?.skill?.name ?: s.skillId} · ${s.executor.title}" +
                        (if (s.inputs.values.any { it is WorkflowValue.Ref }) " · usa saídas anteriores" else "")
                }
                val approvals = def.steps.withIndex().filter { it.value.executor.external }.map { (i, s) ->
                    "A etapa ${i + 1} sai do aparelho (${s.executor.title}). O fluxo para e mostra o texto exato; nada é enviado sem sua aprovação na tela do fluxo."
                }
                update(id) { it.copy(pending = TerminalPending.WorkflowStart(def, steps, approvals)) }
                print(id, line(TerminalLineKind.NOTICE, "Prévia do fluxo ${def.name}. Confirmar só inicia; esta prévia não autoriza envio."))
                return emptyList()
            }
            "status" -> { flowStatus(id, findFlowRun(id, command.id, world)); return emptyList() }
            "retomar" -> {
                val run = findFlowRun(id, command.id, world)
                if (!run.state.open) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "${run.name} (id ${shortRunId(run.id)}) já está ${run.state.title.lowercase()}.")
                update(id) { it.copy(flows = it.flows + (run.id to "${run.state}|${run.done}")) }
                print(id, line(TerminalLineKind.NOTICE, "Retomando ${run.name} (id ${shortRunId(run.id)}) com nova conferência de projeto, versões e autorizações."))
                return listOf(TerminalEffect.WorkflowResume(id, run.id))
            }
            "cancelar" -> {
                val run = findFlowRun(id, command.id, world)
                if (!run.state.open) throw TerminalError(TerminalErrorCode.INVALID_ARGUMENT, "${run.name} (id ${shortRunId(run.id)}) já está ${run.state.title.lowercase()}. Nada a cancelar.")
                if (space.pending != null) throw TerminalError(TerminalErrorCode.BUSY, "Há uma prévia ou um pedido em aberto. Confirme ou descarte antes.")
                update(id) { it.copy(pending = TerminalPending.WorkflowCancel(run)) }
                return emptyList()
            }
        }
        return emptyList()
    }

    private fun flowStatus(id: String, run: WorkflowRun) {
        val actions = mutableListOf(TerminalAction("Abrir fluxo", TerminalAction.Kind.OPEN_WORKFLOW, run.id))
        if (run.state in setOf(WorkflowRunState.PAUSED, WorkflowRunState.FAILED))
            actions += TerminalAction("fluxo retomar ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "fluxo retomar ${shortRunId(run.id)}")
        if (run.state.open) actions += TerminalAction("fluxo cancelar ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "fluxo cancelar ${shortRunId(run.id)}")
        run.steps.mapNotNull { it.taskId }.distinct().forEach { actions += TerminalAction("Abrir tarefa", TerminalAction.Kind.OPEN_TASK, it) }
        print(id, line(if (run.state == WorkflowRunState.DONE) TerminalLineKind.RESULT else TerminalLineKind.OUTPUT, buildString {
            append(flowLine(run)).append("\n")
            append("Origem ${run.origin.title} · iniciado ${terminalTime(run.created)} · revisão ${run.snapshot.revision}\n")
            run.steps.forEachIndexed { i, s ->
                append("${i + 1}. ${run.snapshot.steps[i].skillId} · ${s.state.title}")
                if (s.attempt > 1) append(" · tentativa ${s.attempt}")
                s.skillRunId?.let { append(" · execução ${shortRunId(it)}") }
                s.taskId?.let { append(" · tarefa ${shortRunId(it)}") }
                append("\n")
            }
            run.pause?.let { append(it).append("\n") }
            run.notice?.let { append(it).append("\n") }
            if (run.state == WorkflowRunState.APPROVAL) append("Abra o fluxo para conferir o texto exato e aprovar ou recusar.\n")
            if (run.state == WorkflowRunState.REPLY) append("Aguardando: envie manualmente na aba e registre a resposta na tarefa do escritório.\n")
            run.result?.let { append("\n").append(it) }
        }.trimEnd(), actions))
    }

    private fun confirmFlowStart(id: String, pending: TerminalPending.WorkflowStart, world: TerminalWorld): List<TerminalEffect> {
        update(id) { it.copy(pending = null) }
        val def = world.workflows(id).firstOrNull { it.projectId == id && it.id == pending.definition.id }
        val reason = when {
            world.project(id) == null -> "O projeto não existe mais."
            spaces.getValue(id).access != TerminalAccess.GRANTED -> "A autorização do Terminal foi revogada."
            def == null || !def.enabled -> "O fluxo foi removido ou desativado."
            def.revision != pending.definition.revision -> "O fluxo foi editado depois da prévia. Peça a prévia de novo."
            else -> null
        }
        if (reason != null) { error(id, "$reason Nada foi iniciado."); return emptyList() }
        print(id, line(TerminalLineKind.NOTICE, "Iniciando ${pending.definition.name}…"))
        return listOf(TerminalEffect.WorkflowStart(id, pending.definition.id))
    }

    private fun confirmFlowCancel(id: String, pending: TerminalPending.WorkflowCancel, world: TerminalWorld): List<TerminalEffect> {
        update(id) { it.copy(pending = null) }
        val fresh = world.workflowRuns(id).firstOrNull { it.id == pending.run.id && it.projectId == id }
        if (fresh == null || !fresh.state.open || spaces.getValue(id).access != TerminalAccess.GRANTED) {
            error(id, "A execução mudou de estado ou a autorização foi revogada. Nada foi cancelado.")
            return emptyList()
        }
        update(id) { it.copy(flows = it.flows + (fresh.id to "${fresh.state}|${fresh.done}")) }
        print(id, line(TerminalLineKind.NOTICE, "Cancelamento pedido para ${fresh.name} (id ${shortRunId(fresh.id)})."))
        return listOf(TerminalEffect.WorkflowCancel(id, fresh.id))
    }

    /** Resposta do motor a um pedido do Terminal, escrita no espaço de origem. */
    fun workflowReply(projectId: String, message: String, refused: Boolean, run: WorkflowRun? = null) {
        if (spaces[projectId] == null) return
        if (run != null && run.projectId == projectId) update(projectId) { it.copy(flows = it.flows + (run.id to "${run.state}|${run.done}")) }
        print(projectId, line(if (refused) TerminalLineKind.ERROR else TerminalLineKind.NOTICE, message,
            run?.takeIf { it.projectId == projectId }?.let { listOf(TerminalAction("fluxo status ${shortRunId(it.id)}", TerminalAction.Kind.FILL, "fluxo status ${shortRunId(it.id)}"),
                TerminalAction("Abrir fluxo", TerminalAction.Kind.OPEN_WORKFLOW, it.id)) }.orEmpty()))
    }

    /** Mudanças de estado dos fluxos acompanhados, escritas só no espaço de origem. */
    fun observeFlows(runs: List<WorkflowRun>) {
        for (space in spaces.values.toList()) {
            if (space.flows.isEmpty()) continue
            var flows = space.flows
            for ((runId, last) in space.flows) {
                val run = runs.firstOrNull { it.id == runId }
                if (run == null || run.projectId != space.projectId) { flows = flows - runId; continue }
                val now = "${run.state}|${run.done}"
                if (now == last) continue
                flows = if (run.state.open) flows + (runId to now) else flows - runId
                print(space.projectId, line(when (run.state) {
                    WorkflowRunState.DONE -> TerminalLineKind.RESULT
                    WorkflowRunState.FAILED, WorkflowRunState.CHECK -> TerminalLineKind.ERROR
                    else -> TerminalLineKind.NOTICE
                }, buildString {
                    append("Fluxo ${flowLine(run)}")
                    run.pause?.let { append("\n").append(it) }
                    if (run.state == WorkflowRunState.APPROVAL) append("\nAbra o fluxo para conferir o texto exato e aprovar.")
                    if (run.state == WorkflowRunState.DONE) run.notice?.let { append("\n").append(it) }
                }, listOf(TerminalAction("fluxo status ${shortRunId(run.id)}", TerminalAction.Kind.FILL, "fluxo status ${shortRunId(run.id)}"),
                    TerminalAction("Abrir fluxo", TerminalAction.Kind.OPEN_WORKFLOW, run.id))))
            }
            update(space.projectId) { it.copy(flows = flows) }
        }
    }

    /** Abre a origem ou a tarefa só se ainda pertencerem ao projeto atual e a leitura estiver autorizada. */
    fun open(action: TerminalAction, world: TerminalWorld): List<TerminalEffect> {
        val id = currentId ?: return emptyList()
        if (action.kind == TerminalAction.Kind.FILL) { fill(action.value); return emptyList() }
        if (spaces[id]?.access != TerminalAccess.GRANTED || world.project(id) == null) {
            error(id, "Autorize o Terminal neste projeto para abrir fontes e tarefas.")
            return emptyList()
        }
        return when (action.kind) {
            TerminalAction.Kind.OPEN_NODE -> if (world.ownsNode(id, action.value)) listOf(TerminalEffect.OpenNode(id, action.value))
                else { error(id, "Esta origem não pertence mais a este projeto. Nada foi aberto."); emptyList() }
            TerminalAction.Kind.OPEN_TASK -> if (world.tasks(id).any { it.id == action.value && it.projectId == id }) listOf(TerminalEffect.OpenTask(id, action.value))
                else { error(id, "Esta tarefa não pertence a este projeto. Nada foi aberto."); emptyList() }
            TerminalAction.Kind.OPEN_WORKFLOW -> if (world.workflowRuns(id).any { it.id == action.value && it.projectId == id }) listOf(TerminalEffect.OpenWorkflow(id, action.value))
                else { error(id, "Esta execução de fluxo não pertence a este projeto. Nada foi aberto."); emptyList() }
            TerminalAction.Kind.FILL -> emptyList()
        }
    }
}

// ---- Ajuda ---------------------------------------------------------------------------------------------------

internal const val TerminalScopeText = "O Terminal lê, somente neste aparelho e só deste projeto: resumo e próxima ação, arquivos vinculados, " +
    "memória aprovada do espaço, skills ativas, fluxos, tarefas e resultados. Executa apenas skills ativas, sempre com prévia e a sua confirmação. " +
    "Nunca usa shell, scripts, caminhos do aparelho, cookies, senhas, tokens ou dados de outros projetos e contas. " +
    "A autorização vale para esta sessão do app e pode ser revogada a qualquer momento."

internal fun terminalHelp(topic: String?): String {
    val spec = topic?.let(::terminalSpec)
    if (spec != null) return "${spec.usage}\n${spec.detail}\nExemplo: ${spec.example}" + when (spec.name) {
        "executar" -> "\nTexto entre aspas vai para a primeira entrada da skill. Campos: nome=\"valor\". executor= aceita os executores permitidos da skill." +
            "\nA prévia mostra projeto, entradas, executor, destino, dados compartilhados e o texto que sai do aparelho."
        "cancelar" -> "\nO cancelamento pede confirmação. Cancelar aqui não desfaz um envio manual já feito na aba."
        "memoria" -> "\nSó registros aprovados ligados a este projeto. Toque em Origem para abrir pelo fluxo da Memória."
        "fluxo" -> "\nfluxo iniciar ID abre a prévia das etapas; confirmar só inicia. Etapas que saem do aparelho param e pedem aprovação na tela do fluxo." +
            "\nfluxo status ID mostra etapas, tarefas e resultado. fluxo retomar ID confere de novo projeto, versões e autorizações." +
            "\nfluxo cancelar ID pede confirmação e explica o que já saiu do aparelho."
        "agentes", "ferramentas" -> "\nSó leitura. Pronto significa verificado por teste; configurado não conta. Ativar, revogar e chamar ferramentas acontece em Integrações e nos fluxos, com aprovação."
        "sugerir" -> "\nA sugestão é uma regra por palavras-chave, não decisão do modelo. Nada é executado; você troca o executor na tela de Integrações."
        else -> ""
    }
    return buildString {
        append("Comandos (um por vez, sem encadeamento):\n")
        TerminalCommands.forEach { append("• ${it.usage} · ${it.detail}\n") }
        append("\nLimites: entrada de até $MaxTerminalInput caracteres, texto livre entre aspas, histórico de $MaxTerminalHistory comandos por projeto, ")
        append("saída de até $MaxTerminalLines linhas na tela.\n")
        append("Permissões: ").append(TerminalScopeText)
    }
}

private fun helpActions(topic: String?): List<TerminalAction> =
    if (topic != null) emptyList() else TerminalCommands.filter { it.name != "ajuda" }.map { TerminalAction(it.example, TerminalAction.Kind.FILL, it.example) }

/** Exemplos tocáveis do campo vazio: preenchem, não executam. */
internal val TerminalExamples = listOf("ajuda", "projeto", "arquivos", "memoria \"termo\"", "skills", "executar lacreme.resumir_projeto", "fluxos", "tarefas", "resultados")

// ---- Histórico persistente ---------------------------------------------------------------------------------

/** Histórico de comandos por projeto, em arquivo privado. Sem credenciais, limitado e apagável por projeto. */
internal class TerminalHistoryStore(directory: File) {
    private val file = File(directory, "history-v1.json")

    @Synchronized fun read(): Map<String, List<String>> {
        if (!file.isFile) return emptyMap()
        return runCatching {
            val json = JSONObject(readBrainBytes(file, 512 * 1024).toString(Charsets.UTF_8))
            require(json.optString("format") == "lacreme-terminal-history" && json.optInt("version") == 1)
            val projects = json.getJSONObject("projects")
            projects.keys().asSequence().mapNotNull { id ->
                if (runCatching { requireOfficeId(id) }.isFailure) return@mapNotNull null
                val list = projects.getJSONArray(id)
                id to List(list.length(), list::getString).filter { it.length <= MaxTerminalInput && !containsCredential(it) && it.none(Char::isISOControl) }
                    .takeLast(MaxTerminalHistory)
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    @Synchronized fun write(history: Map<String, List<String>>) {
        val projects = JSONObject()
        history.toSortedMap().forEach { (id, list) ->
            val clean = list.filter { !containsCredential(it) }.takeLast(MaxTerminalHistory)
            if (clean.isNotEmpty()) projects.put(id, JSONArray(clean))
        }
        writeBrainFile(file, JSONObject().put("format", "lacreme-terminal-history").put("version", 1).put("projects", projects).toString().toByteArray())
    }
}
