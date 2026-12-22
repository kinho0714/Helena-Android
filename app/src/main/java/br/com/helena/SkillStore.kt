package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// 0.7.6 · Biblioteca de skills, ativações por projeto e registro de execuções em arquivos privados.
// Usa só java.io e org.json para ser testável na JVM. Escritas atômicas por writeBrainFile.

/** Configuração versionada que entra no backup: skills próprias (como SKILL.md) e ativações por projeto. */
internal data class SkillLibraryState(
    val custom: List<SkillDefinition> = emptyList(),
    val activations: Map<String, List<SkillActivation>> = emptyMap()
) {
    val all: List<SkillDefinition> get() = BuiltinSkills + custom
    fun find(id: String) = all.firstOrNull { it.id == id }
    fun activation(projectId: String, skillId: String) = activations[projectId].orEmpty().firstOrNull { it.skillId == skillId }

    fun encode(): JSONObject = JSONObject().put("format", "lacreme-skills").put("version", 1)
        .put("custom", JSONArray(custom.map(::renderSkillMarkdown)))
        .put("activations", JSONObject().apply {
            activations.toSortedMap().forEach { (project, list) -> put(project, JSONArray(list.map(SkillActivation::encode))) }
        })

    companion object {
        /** Lê e revalida cada skill. Itens inválidos são descartados e informados em [dropped]. */
        fun decode(json: JSONObject): Pair<SkillLibraryState, Int> {
            require(json.optString("format") == "lacreme-skills" && json.optInt("version") == 1) { "Biblioteca de skills incompatível." }
            val texts = json.getJSONArray("custom")
            require(texts.length() <= MaxCustomSkills) { "A biblioteca excede $MaxCustomSkills skills." }
            var dropped = 0
            val custom = mutableListOf<SkillDefinition>()
            for (i in 0 until texts.length()) {
                when (val parsed = parseSkillMarkdown(texts.getString(i))) {
                    is SkillParse.Valid -> if (parsed.skill.id.startsWith(BuiltinSkillPrefix) || custom.any { it.id == parsed.skill.id }) dropped++
                        else custom += parsed.skill
                    is SkillParse.Invalid -> dropped++
                }
            }
            val raw = json.optJSONObject("activations") ?: JSONObject()
            val activations = raw.keys().asSequence().mapNotNull { project ->
                if (runCatching { requireOfficeId(project) }.isFailure) { dropped++; return@mapNotNull null }
                val array = raw.getJSONArray(project)
                project to List(array.length()) { array.getJSONObject(it) }.mapNotNull { runCatching { SkillActivation.decode(it) }.getOrNull() }
                    .distinctBy(SkillActivation::skillId)
            }.toMap()
            return SkillLibraryState(custom, activations) to dropped
        }
    }
}

internal data class SkillRestoreReport(val added: Int = 0, val identical: Int = 0, val keptLocal: Int = 0, val activations: Int = 0,
    val needsReview: Int = 0, val dropped: Int = 0) {
    fun summary() = buildString {
        append("Skills: $added nova(s)")
        if (identical > 0) append(", $identical idêntica(s)")
        if (keptLocal > 0) append(", $keptLocal mantida(s) na versão do aparelho")
        append(", $activations ativação(ões)")
        if (needsReview > 0) append(" ($needsReview aguardam revisão do envio externo)")
        if (dropped > 0) append(", $dropped referência(s) inválida(s) ignorada(s)")
        append(".")
    }
}

/**
 * Mescla a configuração de skills de um backup. Não sobrescreve skills nem ativações existentes.
 * Autorizações de envio externo nunca voltam sozinhas: a capacidade envio.externo sai do alcance aprovado.
 */
internal fun mergeSkillLibrary(current: SkillLibraryState, incoming: SkillLibraryState, projectBindings: Map<String, String>): Pair<SkillLibraryState, SkillRestoreReport> {
    var report = SkillRestoreReport()
    val custom = current.custom.toMutableList()
    for (skill in incoming.custom) {
        val library = BuiltinSkills + custom
        when (planSkillImport(library, SkillParse.Valid(skill, emptyList()))) {
            is SkillImportPlan.New -> { custom += skill; report = report.copy(added = report.added + 1) }
            is SkillImportPlan.Identical -> report = report.copy(identical = report.identical + 1)
            else -> report = report.copy(keptLocal = report.keptLocal + 1)
        }
    }
    val known = (BuiltinSkills + custom).map(SkillDefinition::id).toSet()
    val activations = current.activations.mapValues { it.value.toMutableList() }.toMutableMap()
    for ((oldProject, list) in incoming.activations) {
        val project = projectBindings[oldProject]
        if (project == null) { report = report.copy(dropped = report.dropped + list.size); continue }
        val target = activations.getOrPut(project) { mutableListOf() }
        for (activation in list) {
            if (activation.skillId !in known) { report = report.copy(dropped = report.dropped + 1); continue }
            if (target.any { it.skillId == activation.skillId }) continue
            val stripped = activation.copy(approved = activation.approved - SkillCapability.EXTERNAL_SEND)
            target += stripped
            report = report.copy(activations = report.activations + 1,
                needsReview = report.needsReview + if (stripped.approved != activation.approved) 1 else 0)
        }
    }
    return SkillLibraryState(custom, activations.filterValues { it.isNotEmpty() }) to report
}

/** Restauração de resumo, próxima ação e vínculos com IDs remapeados e referências conferidas. */
internal data class SpaceRestoreReport(val spaces: Int = 0, val keptLocal: Int = 0, val droppedLinks: Int = 0, val skipped: Int = 0)

internal fun mergeSpaceLinks(
    current: Map<String, SpaceLinks>, incoming: Map<String, SpaceLinks>, projectBindings: Map<String, String>, nodes: Set<String>
): Pair<Map<String, SpaceLinks>, SpaceRestoreReport> {
    var report = SpaceRestoreReport()
    val roots = projectBindings.map { (old, new) -> brainProjectId(old) to brainProjectId(new) }.toMap()
    val result = current.toMutableMap()
    for ((oldId, links) in incoming) {
        val target = projectBindings[oldId]
        if (target == null) { report = report.copy(skipped = report.skipped + 1); continue }
        fun mapIds(ids: Set<String>): Set<String> {
            val mapped = ids.map { roots[it] ?: it }
            val valid = mapped.filter { it in nodes }.toSet()
            report = report.copy(droppedLinks = report.droppedLinks + (mapped.size - valid.size))
            return valid
        }
        val linked = mapIds(links.linked)
        val excluded = mapIds(links.excluded)
        val local = current[target]
        result[target] = if (local == null) {
            report = report.copy(spaces = report.spaces + 1)
            SpaceLinks(links.summary, links.next, linked, excluded - linked)
        } else {
            if (local.summary.isNotBlank() || local.next.isNotBlank()) report = report.copy(keptLocal = report.keptLocal + 1)
            else report = report.copy(spaces = report.spaces + 1)
            SpaceLinks(local.summary.ifBlank { links.summary }, local.next.ifBlank { links.next },
                local.linked + (linked - local.excluded), local.excluded + (excluded - local.linked))
        }
    }
    return result to report
}

internal fun validSpaceLinks(links: SpaceLinks): Boolean =
    links.summary.length <= 900 && links.next.length <= 320 && links.linked.size <= 500 && links.excluded.size <= 500 &&
        (links.linked + links.excluded).all { runCatching { requireOfficeId(it) }.isSuccess } &&
        !containsCredential(links.summary + " " + links.next) && '\u0000' !in links.summary + links.next

internal class SkillStore(private val directory: File) {
    private val libraryFile = File(directory, "library-v1.json")
    private val runsFile = File(directory, "runs-v1.json")

    @Synchronized fun library(): SkillLibraryState =
        if (!libraryFile.isFile) SkillLibraryState()
        else SkillLibraryState.decode(JSONObject(readBrainBytes(libraryFile, 2 * 1024 * 1024).toString(Charsets.UTF_8))).first

    @Synchronized fun saveLibrary(state: SkillLibraryState) {
        require(state.custom.size <= MaxCustomSkills) { "A biblioteca comporta até $MaxCustomSkills skills próprias." }
        writeBrainFile(libraryFile, state.encode().toString().toByteArray())
    }

    @Synchronized fun update(change: (SkillLibraryState) -> SkillLibraryState): SkillLibraryState {
        val next = change(library())
        saveLibrary(next)
        return next
    }

    @Synchronized fun runs(): List<SkillRun> =
        if (!runsFile.isFile) emptyList() else decodeSkillRuns(readBrainBytes(runsFile, 4 * 1024 * 1024).toString(Charsets.UTF_8))

    @Synchronized fun saveRun(run: SkillRun): SkillRun = synchronized(ProjectFence086) {
        if (run.state.open) ProjectFence086.admit(directory, run.projectId)
        val existing = runs()
        // Admissao: abertas nao sao descartadas; no teto, nova aberta e recusada com aviso.
        require(!run.state.open || existing.any { it.id == run.id } ||
            existing.count { it.state.open } < MaxSkillRuns) {
            "Limite de execuções abertas atingido. Conclua ou cancele uma antes de iniciar outra."
        }
        val all = existing.filterNot { it.id == run.id } + run
        writeBrainFile(runsFile, encodeSkillRuns(all.sortedBy(SkillRun::created)).toByteArray())
        run
    }

    /** Transição atômica com o estado gravado: um segundo toque encontra o estado novo e não faz nada. */
    @Synchronized fun transition(id: String, change: (SkillRun) -> SkillRun?): SkillRun? {
        val run = runs().firstOrNull { it.id == id } ?: return null
        val next = change(run) ?: return null
        return saveRun(next)
    }

    /** Ao abrir o app: execuções em andamento viram interrompidas; nada é reenviado. */
    @Synchronized fun recover(now: Long): List<SkillRun> {
        val all = runs()
        val recovered = all.map { SkillLedger.afterRestart(it, now) }
        if (recovered != all) writeBrainFile(runsFile, encodeSkillRuns(recovered).toByteArray())
        return recovered
    }

    @Synchronized fun eraseRun(id: String) {
        val all = runs()
        val run = all.firstOrNull { it.id == id } ?: return
        require(!run.state.open || run.state == SkillRunState.PREPARED) { "Cancele a execução antes de apagar." }
        writeBrainFile(runsFile, encodeSkillRuns(all.filterNot { it.id == id }).toByteArray())
    }
}
