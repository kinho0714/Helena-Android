package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// 0.7.8 · Intelligent Workflows. Regras puras (sem Android): definição versionada de fluxos lineares por Workspace,
// validação de etapas e mapeamentos, catálogo de saídas das skills e os dois modelos da laCreme.
// Um fluxo é uma sequência de execuções de skills que já existem. Ele não ganha permissões: cada etapa passa pelo
// Skills Engine (prévia, alcance aprovado no projeto, consentimento da conversa) e etapas que saem do aparelho
// esperam a sua aprovação. Saídas de etapas são dados: nunca viram comandos nem concedem permissões.

internal const val MaxWorkflowSteps = 8
internal const val MaxWorkflowDefinitions = 40
internal const val MaxWorkflowRuns = 60
internal const val MaxWorkflowOutput = 6000
internal const val MaxWorkflowFinal = 12_000
internal const val MaxWorkflowNameLength = 60
internal const val WorkflowTemplatePrefix = "modelo."

internal const val UpdateWorkflowTemplateId = "modelo.preparar_atualizacao"
internal const val OfflineWorkflowTemplateId = "modelo.revisao_offline"
internal const val BranchWorkflowTemplateId = "modelo.ramos_locais"

private val WorkflowIdPattern = Regex("""[a-z][a-z0-9_]{0,31}(?:\.[a-z][a-z0-9_]{0,31}){0,2}""")

// ---- Saídas das etapas ---------------------------------------------------------------------------------------

/** Saída que uma etapa produz. [fromMemory]: contém memória aprovada e só sai do aparelho com o consentimento da conversa. */
internal data class WorkflowOutputSpec(val name: String, val title: String, val fromMemory: Boolean)

/** Catálogo estático: o editor valida mapeamentos antes de qualquer execução. */
internal fun workflowOutputs(skill: SkillDefinition, executor: SkillExecutor): List<WorkflowOutputSpec> = buildList {
    if (executor == SkillExecutor.WEB_ASSISTED) {
        add(WorkflowOutputSpec("resposta", "Resposta registrada por você", false))
        return@buildList
    }
    // 0.8.2 · Texto de funcionário: a memória só chegou a ele com a autorização da conversa, a mesma que vale para a
    // etapa seguinte; a saída dele é texto produzido, não registro de memória.
    val memory = SkillCapability.MEMORY_READ in skill.capabilities && executor != SkillExecutor.TEAM
    add(WorkflowOutputSpec("resultado", if (executor == SkillExecutor.TEAM) "Texto entregue pelo funcionário" else "Resultado completo", memory))
    if (skill.id == SummarySkillId && executor == SkillExecutor.DEVICE) add(WorkflowOutputSpec("resumo", "Resumo e próxima ação", false))
    if (memory) add(WorkflowOutputSpec("fontes", "Identificação das fontes aprovadas", true))
    if (skill.id == PendingSkillId && executor == SkillExecutor.DEVICE) {
        add(WorkflowOutputSpec("registrado", "Tarefas registradas", false))
        add(WorkflowOutputSpec("sugestoes", "Sugestões (não registradas)", false))
    }
}

/** Saída principal: a que aparece no resultado consolidado. */
internal fun mainWorkflowOutput(executor: SkillExecutor) = if (executor == SkillExecutor.WEB_ASSISTED) "resposta" else "resultado"

/** 0.7.9 · Saídas de qualquer etapa: skill (catálogo), ferramenta MCP (resultado + campos tipados) ou junção. */
internal fun stepOutputs(step: WorkflowStep, library: SkillLibraryState): List<WorkflowOutputSpec>? = when (step.kind) {
    WorkflowStepKind.SKILL -> library.find(step.skillId)?.let { workflowOutputs(it, step.executor) }
    WorkflowStepKind.TOOL -> listOf(WorkflowOutputSpec("resultado", "Resposta da ferramenta", false)) +
        step.tool!!.outputs.map { WorkflowOutputSpec(it, "Campo “$it” da ferramenta", false) }
    WorkflowStepKind.JOIN -> listOf(WorkflowOutputSpec("resultado", "Ramos juntados", false))
}

/** Título curto da etapa para listas, prévias e resultado. */
internal fun stepTitle(step: WorkflowStep, library: SkillLibraryState): String = step.label ?: when (step.kind) {
    WorkflowStepKind.SKILL -> library.find(step.skillId)?.name ?: step.skillId
    WorkflowStepKind.TOOL -> "Ferramenta ${step.tool!!.tool} (MCP)"
    WorkflowStepKind.JOIN -> "Juntar ramos"
} + (step.branch?.let { " · ramo $it" } ?: "")

/** Junção local: cada entrada vira uma seção, na ordem do mapeamento. Determinística, sem modelo. */
internal fun joinBranches(inputs: Map<String, String>, titles: Map<String, String>): String =
    inputs.entries.filter { it.value.isNotBlank() }.joinToString("\n\n") { (k, v) -> "### ${titles[k] ?: k}\n\n" + v.replace(Regex("(?m)^## "), "#### ") }
        .ifBlank { "_Nenhum ramo produziu saída._" }

internal fun workflowJoinStep(): WorkflowStep = WorkflowStep(newWorkflowStepId(), JoinStepSkillId, "1.0.0", SkillExecutor.DEVICE, kind = WorkflowStepKind.JOIN)

internal fun workflowToolStep(serverId: String, tool: McpTool): WorkflowStep = WorkflowStep(newWorkflowStepId(), ToolStepSkillId, tool.schemaHash,
    SkillExecutor.API, kind = WorkflowStepKind.TOOL, tool = WorkflowToolRef(serverId, tool.name, tool.schemaHash, tool.outputFields))

/** “HH:mm” → minutos do dia. */
internal fun parseSchedule(text: String?): Int? {
    val m = Regex("""([01]?\d|2[0-3]):([0-5]\d)""").matchEntire(text?.trim() ?: return null) ?: return null
    return m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
}

/**
 * Dependências de cada etapa (por índice). Sem ramos, cada etapa depende de todas as anteriores (fluxo linear da 0.7.8).
 * Etapa de ramo depende das anteriores sem ramo e das anteriores do mesmo ramo; etapa sem ramo depende de todas as
 * anteriores (é a junção). Referências e condições só apontam para trás, então não há ciclo.
 */
internal fun workflowDependencies(def: WorkflowDefinition): List<Set<Int>> = def.steps.mapIndexed { i, step ->
    (0 until i).filter { j -> step.branch == null || def.steps[j].branch == null || def.steps[j].branch == step.branch }.toSet()
}

internal fun clipWorkflowText(text: String, limit: Int): String {
    val clean = text.trim()
    if (clean.length <= limit) return clean
    val note = "\n… trecho truncado: ${clean.length - (limit - 80)} caracteres omitidos."
    return clean.take(limit - 80).trimEnd() + note
}

private fun section(text: String, start: String, end: String?): String? {
    val from = text.indexOf(start).takeIf { it >= 0 } ?: return null
    val body = text.substring(from + start.length)
    val stop = end?.let { body.indexOf(it) }?.takeIf { it >= 0 } ?: body.length
    return body.substring(0, stop).trim().takeIf(String::isNotEmpty)
}

/**
 * Extrai as saídas de uma etapa concluída a partir do resultado e das fontes registradas na execução da skill.
 * Só os dados declarados no catálogo saem daqui; textos com aparência de credencial são omitidos.
 */
internal fun workflowStepOutputs(skill: SkillDefinition, executor: SkillExecutor, run: SkillRun, text: String): Map<String, String> {
    val out = linkedMapOf<String, String>()
    fun put(name: String, value: String?, limit: Int = MaxSkillDataLength) {
        val v = value?.trim()?.takeIf(String::isNotEmpty) ?: return
        out[name] = if (containsCredential(v)) "[omitido: possível credencial]" else clipWorkflowText(v, limit)
    }
    val specs = workflowOutputs(skill, executor).map { it.name }.toSet()
    if ("resposta" in specs) { put("resposta", text, MaxWorkflowOutput); return out }
    put("resultado", text, MaxWorkflowOutput)
    if ("resumo" in specs) {
        // Resumo sem a memória (que segue em "fontes", sob consentimento), mantendo o foco pedido na etapa.
        val focus = Regex("""(?m)^_Foco pedido: .*$""").find(text)?.value
        put("resumo", listOfNotNull(section(text, "", "### Memória aprovada") ?: text, focus?.takeIf { it !in (section(text, "", "### Memória aprovada") ?: text) })
            .joinToString("\n\n"))
    }
    if ("fontes" in specs && run.sources.isNotEmpty())
        put("fontes", run.sources.joinToString("\n") { "- ${it.title} · ${it.status} · origem: ${it.origin}" })
    if ("registrado" in specs) put("registrado", section(text, "### Registrado", "### Sugestões"))
    if ("sugestoes" in specs) put("sugestoes", section(text, "### Sugestões (não registradas)", null))
    return out
}

// ---- Definição -----------------------------------------------------------------------------------------------

/** Valor de uma entrada: texto digitado por você ou a saída de uma etapa anterior. */
internal sealed interface WorkflowValue {
    data class Text(val text: String) : WorkflowValue
    data class Ref(val stepId: String, val output: String) : WorkflowValue
}

/** 0.7.9 · Tipo da etapa: skill (como na 0.7.8), ferramenta MCP (sempre externa, sempre com aprovação) ou junção local. */
internal enum class WorkflowStepKind(val key: String, val title: String) {
    SKILL("skill", "Skill"), TOOL("mcp", "Ferramenta MCP"), JOIN("juntar", "Juntar ramos");
    companion object { fun parse(v: String?) = entries.firstOrNull { it.key == v } ?: SKILL }
}

internal const val ToolStepSkillId = "mcp.ferramenta"
internal const val JoinStepSkillId = "lacreme.juntar_ramos"
internal val WorkflowBranches = listOf("A", "B")

/** 0.7.9 · Condição simples: compara o estado ou uma saída tipada de uma etapa anterior. Falsa: a etapa é pulada. */
internal enum class ConditionOp(val key: String, val title: String, val numeric: Boolean = false, val unary: Boolean = false) {
    EQ("=", "igual a"), NE("!=", "diferente de"), GT(">", "maior que", true), GE(">=", "maior ou igual a", true),
    LT("<", "menor que", true), LE("<=", "menor ou igual a", true), CONTAINS("contem", "contém"),
    EMPTY("vazio", "está vazio", unary = true), FILLED("preenchido", "está preenchido", unary = true);
    companion object { fun parse(v: String) = entries.firstOrNull { it.key == v } }
}

internal const val ConditionStateField = "estado"

internal data class WorkflowCondition(val stepId: String, val field: String, val op: ConditionOp, val value: String = "") {
    fun encode(): JSONObject = JSONObject().put("step", stepId).put("field", field).put("op", op.key).put("value", value)

    /** Avalia com o estado (concluida/pulada) e as saídas da etapa de origem. Número inválido: condição falsa. */
    fun holds(state: WorkflowStepState, outputs: Map<String, String>): Boolean {
        val actual = if (field == ConditionStateField) when (state) { WorkflowStepState.DONE -> "concluida"; WorkflowStepState.SKIPPED -> "pulada"; else -> state.name.lowercase() }
            else outputs[field]?.trim().orEmpty()
        val expected = value.trim()
        return when (op) {
            ConditionOp.EMPTY -> actual.isEmpty()
            ConditionOp.FILLED -> actual.isNotEmpty()
            ConditionOp.EQ -> normalizedLabel(actual) == normalizedLabel(expected)
            ConditionOp.NE -> normalizedLabel(actual) != normalizedLabel(expected)
            ConditionOp.CONTAINS -> expected.isNotEmpty() && normalizedLabel(expected) in normalizedLabel(actual)
            else -> {
                val a = actual.replace(',', '.').toDoubleOrNull() ?: return false
                val b = expected.replace(',', '.').toDoubleOrNull() ?: return false
                when (op) { ConditionOp.GT -> a > b; ConditionOp.GE -> a >= b; ConditionOp.LT -> a < b; else -> a <= b }
            }
        }
    }

    fun describe(stepNumber: Int) = "etapa $stepNumber · $field ${op.title}${if (op.unary) "" else " “$value”"}"

    companion object {
        fun decode(j: JSONObject) = WorkflowCondition(j.getString("step").also(::requireOfficeId), j.getString("field").take(32),
            ConditionOp.parse(j.getString("op")) ?: throw IllegalArgumentException("Operador inválido."), j.optString("value").take(200))
    }
}

internal data class WorkflowStep(
    val id: String,
    val skillId: String,
    val skillVersion: String,
    val executor: SkillExecutor,
    val inputs: Map<String, WorkflowValue> = emptyMap(),
    val kind: WorkflowStepKind = WorkflowStepKind.SKILL,
    val tool: WorkflowToolRef? = null,
    /** Ramo local (A ou B). Etapas de ramos diferentes não dependem uma da outra; a próxima etapa sem ramo junta os dois. */
    val branch: String? = null,
    val condition: WorkflowCondition? = null,
    /** 0.8.2 · Funcionário da equipe (executor TEAM), escolhido pelo plano da Helena. */
    val employeeId: String? = null,
    /** 0.8.2 · Título legível da etapa no plano da Helena (ex.: “Revisor · verificar o texto”). */
    val label: String? = null
) {
    /** Sai do aparelho? Ferramentas MCP sempre saem; a junção nunca. */
    val external: Boolean get() = when (kind) { WorkflowStepKind.SKILL -> executor.external; WorkflowStepKind.TOOL -> true; WorkflowStepKind.JOIN -> false }
    val mainOutput: String get() = if (kind == WorkflowStepKind.SKILL) mainWorkflowOutput(executor) else "resultado"

    fun encode(): JSONObject = JSONObject().put("id", id).put("skill", skillId).put("version", skillVersion).put("executor", executor.key)
        .put("inputs", JSONObject().apply {
            inputs.forEach { (k, v) -> put(k, when (v) {
                is WorkflowValue.Text -> JSONObject().put("text", v.text)
                is WorkflowValue.Ref -> JSONObject().put("step", v.stepId).put("output", v.output)
            }) }
        }).apply {
            if (kind != WorkflowStepKind.SKILL) put("kind", kind.key)
            tool?.let { put("tool", it.encode()) }
            branch?.let { put("branch", it) }
            condition?.let { put("condition", it.encode()) }
            employeeId?.let { put("employee", it) }
            label?.let { put("label", it) }
        }

    companion object {
        fun decode(j: JSONObject): WorkflowStep {
            val raw = j.optJSONObject("inputs") ?: JSONObject()
            val inputs = linkedMapOf<String, WorkflowValue>()
            raw.keys().forEach { key ->
                val v = raw.getJSONObject(key)
                inputs[key] = if (v.has("step")) WorkflowValue.Ref(v.getString("step"), v.getString("output")) else WorkflowValue.Text(v.getString("text"))
            }
            val kind = WorkflowStepKind.parse(if (j.has("kind")) j.getString("kind") else null)
            val tool = j.optJSONObject("tool")?.let(WorkflowToolRef::decode)
            require((kind == WorkflowStepKind.TOOL) == (tool != null)) { "Etapa de ferramenta sem referência." }
            val branch = if (j.has("branch") && !j.isNull("branch")) j.getString("branch").also { require(it in WorkflowBranches) { "Ramo inválido." } } else null
            return WorkflowStep(j.getString("id").also(::requireOfficeId), j.getString("skill"), j.getString("version"),
                SkillExecutor.parse(j.getString("executor")) ?: throw IllegalArgumentException("Executor inválido."), inputs,
                kind, tool, branch, j.optJSONObject("condition")?.let(WorkflowCondition::decode),
                if (j.has("employee") && !j.isNull("employee")) j.getString("employee").also(::requireOfficeId) else null,
                if (j.has("label") && !j.isNull("label")) j.getString("label").take(80).filterNot(Char::isISOControl) else null)
        }
    }
}

internal enum class WorkflowFinish(val key: String, val title: String) {
    CONSOLIDATED("consolidado", "Saída consolidada de todas as etapas"),
    LAST("ultima", "Resultado da última etapa, com acesso às anteriores");

    companion object { fun parse(v: String) = entries.firstOrNull { it.key == v } }
}

internal enum class WorkflowTrigger(val key: String, val title: String) {
    MANUAL("manual", "Início manual pelo Workspace, Terminal ou sugestão"),
    TASK_DONE("tarefa_concluida", "Sugerir quando uma tarefa deste projeto for concluída"),
    SCHEDULE("agendado", "Sugerir todo dia num horário (cria uma sugestão; nunca inicia sozinho)");

    companion object { fun parse(v: String) = entries.firstOrNull { it.key == v } }
}

/**
 * Definição versionada. [revision] cresce a cada gravação; uma execução guarda a cópia usada ([WorkflowRun.snapshot]),
 * então editar o fluxo nunca altera execuções iniciadas. [projectId] liga o fluxo a um Workspace.
 */
internal data class WorkflowDefinition(
    val id: String,
    val name: String,
    val projectId: String,
    val steps: List<WorkflowStep>,
    val revision: Int = 1,
    val finish: WorkflowFinish = WorkflowFinish.CONSOLIDATED,
    val enabled: Boolean = true,
    val trigger: WorkflowTrigger = WorkflowTrigger.MANUAL,
    /** Gatilho por evento ligado. Fica desligado depois de restaurar um backup, até você reativar. */
    val triggerActive: Boolean = false,
    val template: String? = null,
    val description: String = "",
    val created: Long = 0,
    val updated: Long = created,
    /** 0.7.9 · Horário (HH:mm, hora do aparelho) do gatilho agendado. */
    val schedule: String? = null
) {
    fun encode(): JSONObject = JSONObject().put("id", id).put("name", name).put("project", projectId).put("revision", revision)
        .put("finish", finish.key).put("enabled", enabled).put("trigger", trigger.key).put("triggerActive", triggerActive)
        .put("template", template).put("description", description).put("created", created).put("updated", updated)
        .put("steps", JSONArray(steps.map(WorkflowStep::encode))).apply { schedule?.let { put("schedule", it) } }

    companion object {
        fun decode(j: JSONObject): WorkflowDefinition {
            val steps = j.getJSONArray("steps")
            require(steps.length() in 1..MaxWorkflowSteps) { "Um fluxo tem de 1 a $MaxWorkflowSteps etapas." }
            val id = j.getString("id")
            require(WorkflowIdPattern.matches(id) && !id.startsWith(WorkflowTemplatePrefix)) { "ID de fluxo inválido." }
            val name = j.getString("name")
            require(name.isNotBlank() && name.length <= MaxWorkflowNameLength && name.none(Char::isISOControl) && !containsCredential(name)) { "Nome de fluxo inválido." }
            return WorkflowDefinition(id, name, j.getString("project").also(::requireOfficeId),
                List(steps.length()) { WorkflowStep.decode(steps.getJSONObject(it)) }, j.optInt("revision", 1).coerceAtLeast(1),
                WorkflowFinish.parse(j.optString("finish")) ?: WorkflowFinish.CONSOLIDATED, j.optBoolean("enabled", true),
                WorkflowTrigger.parse(j.optString("trigger")) ?: WorkflowTrigger.MANUAL, j.optBoolean("triggerActive", false),
                if (j.isNull("template")) null else j.optString("template").takeIf(String::isNotEmpty),
                j.optString("description").take(300), j.optLong("created"), j.optLong("updated", j.optLong("created")),
                j.optString("schedule").takeIf { parseSchedule(it) != null })
        }
    }
}

internal fun workflowSlug(name: String): String = "fluxo." + skillSlug(name).take(28)

/** ID único dentro do projeto, derivado do nome. */
internal fun uniqueWorkflowId(name: String, projectId: String, existing: List<WorkflowDefinition>): String {
    val base = workflowSlug(name)
    val taken = existing.filter { it.projectId == projectId }.map { it.id }.toSet()
    return if (base !in taken) base else (2..99).map { "${base}_$it" }.first { it !in taken }
}

internal fun newWorkflowStepId(): String = UUID.randomUUID().toString()

/** Etapa nova com a versão atual da skill, o executor padrão e as entradas obrigatórias vazias. */
internal fun workflowStepFor(skill: SkillDefinition, executor: SkillExecutor = defaultSkillExecutor(skill)): WorkflowStep =
    WorkflowStep(newWorkflowStepId(), skill.id, skill.version, executor)

// ---- Modelos da laCreme ---------------------------------------------------------------------------------------

internal data class WorkflowTemplate(val id: String, val name: String, val description: String, val build: (projectId: String, library: SkillLibraryState, now: Long) -> WorkflowDefinition)

private fun builtin(library: SkillLibraryState, id: String) = library.find(id) ?: BuiltinSkills.first { it.id == id }

/** Os dois modelos usam o mesmo mecanismo dos fluxos criados por você: viram definições comuns do projeto. */
internal val WorkflowTemplates: List<WorkflowTemplate> = listOf(
    WorkflowTemplate(UpdateWorkflowTemplateId, "Preparar atualização do projeto",
        "Resume o projeto no aparelho, revisa as pendências e monta um briefing editável para o zEric. O envio é manual e só depois da sua aprovação.") { projectId, library, now ->
        val summary = workflowStepFor(builtin(library, SummarySkillId), SkillExecutor.DEVICE)
        val pending = workflowStepFor(builtin(library, PendingSkillId), SkillExecutor.DEVICE)
        val briefing = workflowStepFor(builtin(library, BriefingSkillId), SkillExecutor.WEB_ASSISTED).copy(inputs = linkedMapOf(
            "pedido" to WorkflowValue.Text("Com base no resumo e nas pendências, escreva uma atualização curta do projeto, com próximos passos."),
            "resumo" to WorkflowValue.Ref(summary.id, "resumo"),
            "fontes" to WorkflowValue.Ref(summary.id, "fontes"),
            "registrado" to WorkflowValue.Ref(pending.id, "registrado"),
            "sugestoes" to WorkflowValue.Ref(pending.id, "sugestoes")))
        WorkflowDefinition("fluxo.preparar_atualizacao", "Preparar atualização do projeto", projectId, listOf(summary, pending, briefing),
            finish = WorkflowFinish.LAST, template = UpdateWorkflowTemplateId,
            description = "Resumo local → pendências locais → briefing aprovado e enviado manualmente ao zEric.", created = now)
    },
    WorkflowTemplate(OfflineWorkflowTemplateId, "Revisão offline do projeto",
        "Duas etapas inteiramente no aparelho: resumo e revisão de pendências, com saída consolidada. Nada sai do celular.") { projectId, library, now ->
        val summary = workflowStepFor(builtin(library, SummarySkillId), SkillExecutor.DEVICE)
        val pending = workflowStepFor(builtin(library, PendingSkillId), SkillExecutor.DEVICE)
        WorkflowDefinition("fluxo.revisao_offline", "Revisão offline do projeto", projectId, listOf(summary, pending),
            finish = WorkflowFinish.CONSOLIDATED, template = OfflineWorkflowTemplateId,
            description = "Resumo e pendências no aparelho, consolidados num único resultado.", created = now)
    },
    WorkflowTemplate(BranchWorkflowTemplateId, "Revisão em dois ramos",
        "Dois ramos independentes no aparelho (resumo e pendências) e uma junção local. Se um ramo falha, o outro segue; repetir refaz só o que falhou.") { projectId, library, now ->
        val summary = workflowStepFor(builtin(library, SummarySkillId), SkillExecutor.DEVICE).copy(branch = "A")
        val pending = workflowStepFor(builtin(library, PendingSkillId), SkillExecutor.DEVICE).copy(branch = "B")
        val join = workflowJoinStep().copy(inputs = linkedMapOf(
            "resumo" to WorkflowValue.Ref(summary.id, "resumo"),
            "registrado" to WorkflowValue.Ref(pending.id, "registrado"),
            "sugestoes" to WorkflowValue.Ref(pending.id, "sugestoes")))
        WorkflowDefinition("fluxo.revisao_ramos", "Revisão em dois ramos", projectId, listOf(summary, pending, join),
            finish = WorkflowFinish.LAST, template = BranchWorkflowTemplateId,
            description = "Ramo A: resumo · Ramo B: pendências · Junção local. Nada sai do celular.", created = now)
    }
)

internal fun workflowTemplate(id: String) = WorkflowTemplates.firstOrNull { it.id == id }

/** Instancia um modelo no projeto com ID único. Você ainda pode editar nome e ordem antes de salvar. */
internal fun instantiateTemplate(template: WorkflowTemplate, projectId: String, library: SkillLibraryState,
    existing: List<WorkflowDefinition>, now: Long): WorkflowDefinition {
    val def = template.build(projectId, library, now)
    val taken = existing.filter { it.projectId == projectId }.map { it.id }.toSet()
    val id = if (def.id !in taken) def.id else (2..99).map { "${def.id}_$it" }.first { it !in taken }
    return def.copy(id = id)
}

/** Duplicar cria outra definição no mesmo projeto, com etapas de IDs novos e referências remapeadas. */
internal fun duplicateWorkflow(def: WorkflowDefinition, existing: List<WorkflowDefinition>, now: Long): WorkflowDefinition {
    val ids = def.steps.associate { it.id to newWorkflowStepId() }
    val steps = def.steps.map { step ->
        step.copy(id = ids.getValue(step.id), inputs = step.inputs.mapValues { (_, v) ->
            if (v is WorkflowValue.Ref) v.copy(stepId = ids[v.stepId] ?: v.stepId) else v },
            condition = step.condition?.let { it.copy(stepId = ids[it.stepId] ?: it.stepId) })
    }
    val name = "${def.name.take(MaxWorkflowNameLength - 9)} (cópia)"
    return def.copy(id = uniqueWorkflowId(name, def.projectId, existing), name = name, steps = steps, revision = 1,
        triggerActive = false, template = null, created = now, updated = now)
}

/** Reordena etapas. Referências a etapas que ficariam depois são detectadas pela validação, nunca apagadas em silêncio. */
internal fun moveWorkflowStep(def: WorkflowDefinition, index: Int, delta: Int): WorkflowDefinition {
    val target = index + delta
    if (index !in def.steps.indices || target !in def.steps.indices) return def
    val steps = def.steps.toMutableList()
    val step = steps.removeAt(index)
    steps.add(target, step)
    return def.copy(steps = steps)
}

/** Remove uma etapa; entradas que apontavam para ela ficam sem valor e a validação pede revisão. */
internal fun removeWorkflowStep(def: WorkflowDefinition, index: Int): WorkflowDefinition {
    val removed = def.steps.getOrNull(index) ?: return def
    return def.copy(steps = def.steps.filterIndexed { i, _ -> i != index }.map { step ->
        step.copy(inputs = step.inputs.filterValues { !(it is WorkflowValue.Ref && it.stepId == removed.id) },
            condition = step.condition?.takeIf { it.stepId != removed.id })
    })
}

// ---- Validação --------------------------------------------------------------------------------------------------

internal data class WorkflowIssue(val step: Int?, val text: String, val blocking: Boolean = true, val activate: String? = null)

/**
 * Confere um fluxo antes de salvar, iniciar ou retomar: entradas obrigatórias, versões, disponibilidade, ativação no
 * projeto, executores, referências inválidas, circulares, futuras ou de outro projeto e compatibilidade de entradas.
 */
internal fun validateWorkflow(def: WorkflowDefinition, library: SkillLibraryState, projectId: String, otherProjects: List<String> = emptyList(),
    projectTitle: String = "", tools: ((WorkflowToolRef) -> McpToolCheck)? = null): List<WorkflowIssue> {
    val issues = mutableListOf<WorkflowIssue>()
    if (def.projectId != projectId) issues += WorkflowIssue(null, "Este fluxo pertence a outro projeto. Abra o Workspace dele para usar.")
    if (def.name.isBlank() || def.name.length > MaxWorkflowNameLength || def.name.any(Char::isISOControl))
        issues += WorkflowIssue(null, "Dê um nome de até $MaxWorkflowNameLength caracteres ao fluxo.")
    if (containsCredential(def.name)) issues += WorkflowIssue(null, "Remova senhas, códigos ou chaves do nome.")
    if (def.steps.isEmpty()) issues += WorkflowIssue(null, "Adicione pelo menos uma etapa.")
    if (def.steps.size > MaxWorkflowSteps) issues += WorkflowIssue(null, "Use até $MaxWorkflowSteps etapas.")
    if (def.steps.map { it.id }.distinct().size != def.steps.size) issues += WorkflowIssue(null, "Há etapas repetidas. Remova a cópia.")
    if (def.trigger == WorkflowTrigger.SCHEDULE && parseSchedule(def.schedule) == null)
        issues += WorkflowIssue(null, "Informe o horário do agendamento no formato HH:mm (ex.: 08:30).")
    val position = def.steps.withIndex().associate { it.value.id to it.index }
    val graph = workflowDependencies(def)
    // Dependências diretas para detectar ciclos (A usa B e B usa A).
    val deps = def.steps.associate { s -> s.id to (s.inputs.values.filterIsInstance<WorkflowValue.Ref>().map { it.stepId } + listOfNotNull(s.condition?.stepId)).toSet() }
    fun reaches(from: String, target: String, seen: MutableSet<String> = mutableSetOf()): Boolean {
        if (!seen.add(from)) return false
        return deps[from].orEmpty().any { it == target || reaches(it, target, seen) }
    }
    /** Origem de uma referência ou condição: existe, roda antes, no mesmo ramo (ou antes dos ramos). */
    fun source(index: Int, step: WorkflowStep, stepId: String, what: String): Int? {
        val n = index + 1
        val src = position[stepId]
        when {
            stepId == step.id -> issues += WorkflowIssue(index, "Etapa $n: $what usa a própria etapa. Dependência circular bloqueada.")
            src == null -> issues += WorkflowIssue(index, "Etapa $n: $what aponta para uma etapa que não existe mais. Escolha outra origem.")
            src > index -> issues += WorkflowIssue(index, if (reaches(stepId, step.id))
                "Etapa $n: $what depende da etapa ${src + 1}, que depende desta. Dependência circular bloqueada."
                else "Etapa $n: $what usa a etapa ${src + 1}, que ainda não terá rodado. Mova a etapa ${src + 1} para antes ou escolha outra origem.")
            src !in graph[index] -> issues += WorkflowIssue(index, "Etapa $n: $what usa a etapa ${src + 1}, do ramo ${def.steps[src].branch}. " +
                "Ramos não se enxergam: use a saída depois da junção (etapa sem ramo).")
            else -> return src
        }
        return null
    }
    for ((index, step) in def.steps.withIndex()) {
        val n = index + 1
        if (step.branch != null) {
            if (step.external) issues += WorkflowIssue(index, "Etapa $n: ramos paralelos só aceitam etapas no aparelho. Tire a etapa do ramo " +
                "(ela vira junção e espera os dois ramos) ou use um executor local.")
            if (step.kind == WorkflowStepKind.JOIN) issues += WorkflowIssue(index, "Etapa $n: a junção não pode ficar dentro de um ramo.")
        }
        step.condition?.let { c ->
            val src = source(index, step, c.stepId, "a condição")
            if (src != null) {
                val outs = stepOutputs(def.steps[src], library)?.map { it.name }.orEmpty()
                if (c.field != ConditionStateField && c.field !in outs) issues += WorkflowIssue(index,
                    "Etapa $n: a condição lê “${c.field}”, que a etapa ${src + 1} não produz. Use estado${if (outs.isEmpty()) "" else " ou: " + outs.joinToString()}.")
                if (c.op.numeric && c.value.replace(',', '.').toDoubleOrNull() == null) issues += WorkflowIssue(index, "Etapa $n: a condição “${c.op.title}” precisa de um número.")
                if (!c.op.unary && !c.op.numeric && c.value.isBlank()) issues += WorkflowIssue(index, "Etapa $n: informe o valor da condição.")
                if (containsCredential(c.value)) issues += WorkflowIssue(index, "Etapa $n: remova credenciais da condição.")
            }
        }
        fun checkRef(name: String, value: WorkflowValue.Ref, dataInput: Boolean, external: Boolean, ownerTitle: String, dataNames: List<String>) {
            val src = source(index, step, value.stepId, "“$name”") ?: return
            val origin = def.steps[src]
            val outs = stepOutputs(origin, library)
            val spec = outs?.firstOrNull { it.name == value.output }
            if (outs != null && spec == null) issues += WorkflowIssue(index,
                "Etapa $n: a etapa ${src + 1} (“${stepTitle(origin, library)}”) não produz “${value.output}”. Ela produz: ${outs.joinToString { it.name }}.")
            if (!dataInput) issues += WorkflowIssue(index,
                "Etapa $n: a entrada “$name” de “$ownerTitle” aceita só texto digitado. Saídas de etapas entram apenas em entradas de dados" +
                    (dataNames.takeIf { it.isNotEmpty() }?.let { d -> " (${d.joinToString()})" } ?: ": esta etapa não tem nenhuma") + ".")
            else if (spec?.fromMemory == true && external) issues += WorkflowIssue(index,
                "Etapa $n: “$name” contém memória aprovada. Só sai do aparelho se a conversa de origem autorizar o envio; " +
                    "sem isso, o trecho fica fora da prévia.", blocking = false)
        }
        fun checkText(name: String, value: WorkflowValue.Text, limit: Int) {
            if (value.text.length > limit) issues += WorkflowIssue(index, "Etapa $n: “$name” excede $limit caracteres.")
            if (containsCredential(value.text)) issues += WorkflowIssue(index, "Etapa $n: remova senhas, códigos ou chaves de “$name”.")
            val foreign = foreignProjects(value.text, projectTitle, otherProjects)
            if (foreign.isNotEmpty()) issues += WorkflowIssue(index,
                "Etapa $n: “$name” cita ${foreign.joinToString()}. Este fluxo só usa dados deste projeto; execute no outro espaço.")
        }
        when (step.kind) {
            WorkflowStepKind.JOIN -> {
                if (step.inputs.isEmpty()) issues += WorkflowIssue(index, "Etapa $n: escolha as saídas dos ramos que a junção vai reunir.")
                for ((name, value) in step.inputs) {
                    if (!WorkflowFieldPattern.matches(name)) issues += WorkflowIssue(index, "Etapa $n: nome de entrada inválido “${name.take(32)}”.")
                    when (value) {
                        is WorkflowValue.Ref -> checkRef(name, value, true, false, "Juntar ramos", step.inputs.keys.toList())
                        is WorkflowValue.Text -> checkText(name, value, MaxSkillDataLength)
                    }
                }
                continue
            }
            WorkflowStepKind.TOOL -> {
                val ref = step.tool!!
                val check = tools?.invoke(ref)
                if (check == null) issues += WorkflowIssue(index, "Etapa $n: a ferramenta “${ref.tool}” ainda não foi conferida neste aparelho. Abra Integrações e teste o servidor.")
                else check.reason?.let { issues += WorkflowIssue(index, "Etapa $n: $it") }
                val params = check?.tool?.takeIf { it.schemaHash == ref.schemaHash }?.support?.params
                for ((name, value) in step.inputs) {
                    val param = params?.firstOrNull { it.name == name }
                    if (params != null && param == null) { issues += WorkflowIssue(index, "Etapa $n: “${ref.tool}” não tem o parâmetro “$name”."); continue }
                    when (value) {
                        is WorkflowValue.Text -> checkText(name, value, param?.limit ?: McpMaxArgument)
                        is WorkflowValue.Ref -> checkRef(name, value, param == null || param.type == McpParamType.STRING, true, ref.tool,
                            params?.filter { it.type == McpParamType.STRING }?.map { it.name }.orEmpty())
                    }
                }
                params?.filter { it.required }?.forEach { p ->
                    val v = step.inputs[p.name]
                    if (v == null || (v is WorkflowValue.Text && v.text.isBlank())) issues += WorkflowIssue(index, "Etapa $n: preencha “${p.name}” (${p.type.title}).")
                }
                issues += WorkflowIssue(index, "Etapa $n chama ${ref.tool} em ${check?.destination ?: "servidor MCP"}. O fluxo para e mostra os argumentos exatos antes de qualquer chamada.", blocking = false)
                continue
            }
            WorkflowStepKind.SKILL -> Unit
        }
        val skill = library.find(step.skillId)
        if (skill == null) { issues += WorkflowIssue(index, "Etapa $n: a skill “${step.skillId.take(60)}” não existe mais na biblioteca."); continue }
        if (skill.version != step.skillVersion) issues += WorkflowIssue(index,
            "Etapa $n: “${skill.name}” mudou de v${step.skillVersion} para v${skill.version}. Revise a etapa e salve de novo para usar a versão atual.")
        val activation = library.activation(projectId, skill.id)
        when {
            activation == null || !activation.enabled -> issues += WorkflowIssue(index,
                "Etapa $n: “${skill.name}” não está ativa neste projeto. Ative por escolha explícita e revise o alcance.", activate = skill.id)
            !activation.covers(skill) -> issues += WorkflowIssue(index,
                "Etapa $n: a versão ${skill.version} de “${skill.name}” pede capacidades novas. Revise o alcance antes de usar.", activate = skill.id)
        }
        if (step.executor == SkillExecutor.TEAM && step.employeeId == null) issues += WorkflowIssue(index,
            "Etapa $n: escolha o funcionário da equipe que recebe esta tarefa.")
        if (step.executor !in allowedSkillExecutors(skill)) issues += WorkflowIssue(index,
            "Etapa $n: “${skill.name}” aceita ${allowedSkillExecutors(skill).joinToString { it.key }}, não ${step.executor.key}.")
        val known = skill.inputs.associateBy(SkillInput::name)
        for ((name, value) in step.inputs) {
            val input = known[name]
            if (input == null) {
                issues += WorkflowIssue(index, if (skill.inputs.isEmpty())
                    "Etapa $n: “${skill.name}” não recebe entradas; ela lê os dados do projeto diretamente. Remova “$name”."
                    else "Etapa $n: “${skill.name}” não tem a entrada “$name”. Entradas aceitas: ${skill.inputs.joinToString { it.name }}.")
                continue
            }
            when (value) {
                is WorkflowValue.Text -> checkText(name, value, input.limit)
                is WorkflowValue.Ref -> checkRef(name, value, input.data, step.executor.external, skill.name, skill.inputs.filter { it.data }.map { it.name })
            }
        }
        skill.inputs.filter { it.required }.forEach { input ->
            val v = step.inputs[input.name]
            if (v == null || (v is WorkflowValue.Text && v.text.isBlank()))
                issues += WorkflowIssue(index, "Etapa $n: preencha “${input.name}” (${input.description}).")
        }
        if (step.executor.external) issues += WorkflowIssue(index,
            "Etapa $n sai do aparelho (${step.executor.title}). O fluxo para e mostra exatamente o que será compartilhado antes de qualquer envio.", blocking = false)
    }
    return issues
}

internal fun blockingIssues(issues: List<WorkflowIssue>) = issues.filter { it.blocking }

// ---- Biblioteca de definições (backup) ----------------------------------------------------------------------------

/** Definições de fluxos, versionadas, para gravação e backup (formato 1). Execuções nunca entram no backup. */
internal data class WorkflowLibraryState(val definitions: List<WorkflowDefinition> = emptyList()) {
    fun forProject(projectId: String?) = definitions.filter { it.projectId == projectId }
    fun find(projectId: String, id: String) = definitions.firstOrNull { it.projectId == projectId && it.id == id }

    fun encode(): JSONObject = JSONObject().put("format", "lacreme-workflows").put("version", 1)
        .put("definitions", JSONArray(definitions.map(WorkflowDefinition::encode)))

    companion object {
        fun decode(json: JSONObject): Pair<WorkflowLibraryState, Int> {
            require(json.optString("format") == "lacreme-workflows" && json.optInt("version") == 1) { "Biblioteca de fluxos incompatível." }
            val array = json.getJSONArray("definitions")
            require(array.length() <= MaxWorkflowDefinitions) { "A biblioteca excede $MaxWorkflowDefinitions fluxos." }
            var dropped = 0
            val list = mutableListOf<WorkflowDefinition>()
            for (i in 0 until array.length()) {
                val def = runCatching { WorkflowDefinition.decode(array.getJSONObject(i)) }.getOrNull()
                if (def == null || list.any { it.projectId == def.projectId && it.id == def.id }) dropped++ else list += def
            }
            return WorkflowLibraryState(list) to dropped
        }
    }
}

internal data class WorkflowRestoreReport(val added: Int = 0, val keptLocal: Int = 0, val dropped: Int = 0, val triggersOff: Int = 0, val needsReview: Int = 0) {
    fun summary() = buildString {
        append("Fluxos: $added restaurado(s)")
        if (keptLocal > 0) append(", $keptLocal mantido(s) na versão do aparelho")
        if (dropped > 0) append(", $dropped sem projeto ignorado(s)")
        if (triggersOff > 0) append(", $triggersOff gatilho(s) desligado(s) até você reativar")
        if (needsReview > 0) append(", $needsReview com etapa a revisar")
        append(". Nenhuma execução foi iniciada.")
    }
}

/**
 * Restauração: remapeia projetos, nunca sobrescreve definições locais, desliga gatilhos por evento e nunca cria nem
 * retoma execuções. Referências inválidas continuam visíveis e são apontadas pela validação.
 */
internal fun mergeWorkflowLibrary(current: WorkflowLibraryState, incoming: WorkflowLibraryState, projectBindings: Map<String, String>,
    library: SkillLibraryState): Pair<WorkflowLibraryState, WorkflowRestoreReport> {
    var report = WorkflowRestoreReport()
    val result = current.definitions.toMutableList()
    for (def in incoming.definitions) {
        val project = projectBindings[def.projectId]
        if (project == null) { report = report.copy(dropped = report.dropped + 1); continue }
        if (result.any { it.projectId == project && it.id == def.id }) { report = report.copy(keptLocal = report.keptLocal + 1); continue }
        if (result.size >= MaxWorkflowDefinitions) { report = report.copy(dropped = report.dropped + 1); continue }
        val restored = def.copy(projectId = project, triggerActive = false)
        if (def.triggerActive) report = report.copy(triggersOff = report.triggersOff + 1)
        if (blockingIssues(validateWorkflow(restored, library, project)).any { it.step != null && it.activate == null })
            report = report.copy(needsReview = report.needsReview + 1)
        result += restored
        report = report.copy(added = report.added + 1)
    }
    return WorkflowLibraryState(result) to report
}

// ---- Sugestão no chat ----------------------------------------------------------------------------------------------

/** Helena sugere um fluxo do projeto quando o pedido combina; a sugestão só abre a prévia. */
internal fun suggestWorkflow(text: String, available: List<WorkflowDefinition>): WorkflowDefinition? {
    val t = normalizedLabel(text)
    if (t.length < 6) return null
    val usable = available.filter { it.enabled }
    usable.firstOrNull { def -> normalizedLabel(def.name).let { it.length >= 6 && it in t } }?.let { return it }
    val template = when {
        Regex("""\b(prepar\w*|mont\w*)\b.*\b(atualizacao|update)\b|\batualizacao do projeto\b""").containsMatchIn(t) -> UpdateWorkflowTemplateId
        Regex("""\brevisao offline\b|\b(resumo|resuma)\b.*\b(pendencias)\b.*\b(offline|sem internet|no aparelho)\b""").containsMatchIn(t) -> OfflineWorkflowTemplateId
        Regex("""\b(fluxo|workflow)\b""").containsMatchIn(t) -> return usable.singleOrNull()
        else -> return null
    }
    return usable.firstOrNull { it.template == template }
}
