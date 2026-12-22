package br.com.helena

import java.util.UUID

internal enum class Deliverable(val title: String) {
    TEXT("Texto"), IMAGE("Imagem"), VIDEO("Vídeo")
}

internal enum class DelegationState(val title: String) {
    PLANNING("Planejando"), QUEUED("Aguardando"), RUNNING("Em execução"),
    DEPENDENCY("Aguardando dependência"), MANUAL("Aguardando intervenção"),
    PAUSED("Pausada"), DONE("Concluída"), FAILED("Falhou"), CANCELLED("Cancelada")
}

internal enum class Attempt { READY, DISPATCHED, MANUAL, RETRY, UNCERTAIN, FAILED, DONE }

internal const val MaxDelegationRequest = 12_000
internal const val MaxDelegationText = 20_000

internal fun delegationId() = UUID.randomUUID().toString()

internal data class WorkerRoute(
    val employeeId: String, val name: String, val link: OfficeLink, val model: String?,
    val assisted: Boolean, val possiblyPaid: Boolean, val reason: String
) {
    fun sameTarget(other: WorkerRoute): Boolean = employeeId == other.employeeId &&
        link == other.link && model == other.model && assisted == other.assisted &&
        possiblyPaid == other.possiblyPaid
}

internal data class WorkerCandidate(
    val employee: Employee,
    val source: OfficeSource,
    val status: OfficeStatus,
    val model: String? = null,
    val allowsApi: Boolean = false,
    val possiblyPaid: Boolean = false,
    val availableAt: Long = 0L,
    val recentSuccesses: Int = 0,
    val typicalMs: Long? = null
)

internal data class DelegationArtifact(
    val id: String, val producerId: String, val mime: String, val bytes: Long, val digest: String
)

internal data class DelegationStage(
    val id: String,
    val kind: Deliverable,
    val instruction: String,
    val dependsOn: List<String> = emptyList(),
    val route: WorkerRoute? = null,
    val attempt: Attempt = Attempt.READY,
    val submissionId: String? = null,
    val text: String? = null,
    val artifact: DelegationArtifact? = null,
    val issue: String? = null,
    val retryAt: Long? = null,
    val elapsedMs: Long? = null,
    val executed: Boolean = false
)

internal data class DelegationEvent(val at: Long, val description: String, val stageId: String? = null)

internal data class DelegationTask(
    val id: String,
    val request: String,
    val projectId: String?,
    val created: Long,
    val stages: List<DelegationStage>,
    val approved: Boolean = false,
    val allowPaid: Boolean = false,
    val paused: Boolean = false,
    val cancelled: Boolean = false,
    val history: List<DelegationEvent> = emptyList()
) {
    val current: DelegationStage? get() = stages.firstOrNull { it.attempt != Attempt.DONE }
    val state: DelegationState get() = when {
        cancelled -> DelegationState.CANCELLED
        current == null -> DelegationState.DONE
        paused -> DelegationState.PAUSED
        !approved -> DelegationState.PLANNING
        else -> stageState(checkNotNull(current))
    }

    fun stageState(stage: DelegationStage): DelegationState = when {
        stage.attempt == Attempt.DONE -> DelegationState.DONE
        cancelled -> DelegationState.CANCELLED
        stage.dependsOn.any { dependency -> stages.none { it.id == dependency && it.attempt == Attempt.DONE } } ->
            DelegationState.DEPENDENCY
        else -> when (stage.attempt) {
            Attempt.DISPATCHED -> DelegationState.RUNNING
            Attempt.MANUAL, Attempt.UNCERTAIN -> DelegationState.MANUAL
            Attempt.FAILED -> DelegationState.FAILED
            else -> DelegationState.QUEUED
        }
    }

    fun event(description: String, stageId: String? = null, at: Long = System.currentTimeMillis()): DelegationTask =
        copy(history = (history + DelegationEvent(at, description, stageId)).takeLast(48))

    fun change(stage: DelegationStage) = copy(stages = stages.map { if (it.id == stage.id) stage else it })

    fun ready(now: Long): DelegationStage? = current?.takeIf {
        approved && !paused && !cancelled && it.route != null &&
            it.dependsOn.all { dependency -> stages.any { stage -> stage.id == dependency && stage.attempt == Attempt.DONE } } &&
            (it.attempt == Attempt.READY || (it.attempt == Attempt.RETRY && now >= checkNotNull(it.retryAt)))
    }

    fun afterRestart(): DelegationTask = stages.filter { it.attempt == Attempt.DISPATCHED }.fold(this) { task, stage ->
        task.change(uncertainStage(stage)).event("Envio sem confirmação após a interrupção.", stage.id)
    }
}

internal fun prepareDelegationDispatch(task: DelegationTask, now: Long): DelegationTask {
    val stage = requireNotNull(task.ready(now))
    require(stage.route?.assisted == false && stage.kind == Deliverable.TEXT && stage.dependsOn.isEmpty())
    val attempt = stage.copy(attempt = Attempt.DISPATCHED, submissionId = delegationId(), issue = null, retryAt = null)
    return task.change(attempt).event("Tentativa registrada antes de consultar a integração.", stage.id, now)
}

internal fun uncertainStage(stage: DelegationStage): DelegationStage = stage.copy(
    attempt = Attempt.UNCERTAIN,
    issue = "O resultado da tentativa não foi confirmado. Confira a origem e registre o resultado ou cancele a tarefa."
)

internal fun failedStage(stage: DelegationStage, failure: ApiFailure, now: Long): DelegationStage =
    when (failure.issue) {
        ApiIssue.RATE -> stage.copy(attempt = Attempt.RETRY, retryAt = maxOf(now + 1_000, failure.retryAfter ?: now + 60_000),
            issue = failure.message)
        ApiIssue.AUTH, ApiIssue.BILLING, ApiIssue.MODEL, ApiIssue.CONFIGURATION, ApiIssue.LOCAL_LIMIT ->
            stage.copy(attempt = Attempt.FAILED, issue = failure.message)
        else -> uncertainStage(stage).copy(issue = failure.message.orEmpty() + " " + uncertainStage(stage).issue)
    }

private val mediaWords = mapOf(
    Deliverable.IMAGE to Regex("""\b(imagem|foto|arte|ilustracao|cartaz)\b"""),
    Deliverable.VIDEO to Regex("""\b(video|animacao|clipe)\b"""),
    Deliverable.TEXT to Regex("""\b(legenda|roteiro|texto|copy|descricao|slogan|resumo|escreva|redija)\b""")
)
private val stageLabel = Regex("""(?i)^\s*(?:[-•]\s*)?(imagem|vídeo|video|texto|legenda|roteiro)\s*:\s*(\S.*)$""")
private val mediaAction = Regex("""\b(ger\w*|cri\w*|faz\w*|fac[ao]|produz\w*|anim\w*|transform\w*)\b""")
private val clauses = Regex("""(?i)\s*(?:;|\n|(?<=[.!?])\s+|\be\s+(?=(?:depois\s+)?(?:escreva|redija|gere|crie|faça|produza|transforme|anime)\b)|\bdepois\b)\s*""")

internal fun draftDelegation(request: String, projectId: String?, now: Long = System.currentTimeMillis()): DelegationTask {
    val original = request.trim()
    require(original.length in 1..MaxDelegationRequest && !containsCredential(original)) {
        "Escreva um pedido de até 12 mil caracteres sem senhas, OTP ou chaves."
    }
    val labeled = original.lines().mapNotNull(stageLabel::matchEntire)
    val requested = if (labeled.isNotEmpty() && labeled.size == original.lines().count { it.isNotBlank() }) {
        labeled.map {
            val kind = when (normalizedLabel(it.groupValues[1])) {
                "imagem" -> Deliverable.IMAGE
                "video" -> Deliverable.VIDEO
                else -> Deliverable.TEXT
            }
            kind to it.groupValues[2]
        }
    } else {
        original.split(clauses).filter(String::isNotBlank).map { clause ->
            val words = normalizedLabel(clause)
            val action = mediaAction.containsMatchIn(words)
            val kind = when {
                action && mediaWords.getValue(Deliverable.VIDEO).containsMatchIn(words) -> Deliverable.VIDEO
                action && mediaWords.getValue(Deliverable.IMAGE).containsMatchIn(words) -> Deliverable.IMAGE
                else -> Deliverable.TEXT
            }
            kind to clause
        }.let { parts ->
            if (parts.all { it.first == Deliverable.TEXT }) listOf(Deliverable.TEXT to original) else parts
        }
    }
    require(requested.size in 1..8) { "Divida o pedido em até oito etapas explícitas." }
    var latestImage: String? = null
    val stages = requested.map { (kind, instruction) ->
        val stage = DelegationStage(delegationId(), kind, instruction,
            if (kind == Deliverable.VIDEO) listOfNotNull(latestImage) else emptyList())
        if (kind == Deliverable.IMAGE) latestImage = stage.id
        stage
    }
    return DelegationTask(delegationId(), original, projectId, now, stages)
        .event("Helena criou o plano local.", at = now)
}

/** 0.8.2 · Marca da tarefa criada por um pedido orquestrado: o resultado volta pelo pedido, não como mensagem solta. */
internal const val OrchestratedTaskEvent = "Etapa de pedido orquestrado pela Helena."

/** 0.8.2 · Uma única etapa de texto, sem divisão por palavras (o texto pode citar imagem ou vídeo como assunto). */
internal fun orchestratedTask(request: String, projectId: String?, now: Long = System.currentTimeMillis()): DelegationTask {
    val text = request.trim()
    require(text.length in 1..MaxDelegationRequest && !containsCredential(text)) { "A etapa excede o limite ou contém uma possível credencial." }
    return DelegationTask(delegationId(), text, projectId, now, listOf(DelegationStage(delegationId(), Deliverable.TEXT, text)))
        .event("Helena criou a etapa do pedido.", at = now)
}

internal fun routesFor(stage: DelegationStage, team: List<WorkerCandidate>, now: Long): List<WorkerRoute> {
    val words = normalizedLabel(stage.instruction + " " + stage.kind.title)
    data class Match(val route: WorkerRoute, val overlap: Int, val ready: Boolean, val availability: Int,
                     val preference: Int, val successes: Int, val speed: Long)
    return team.mapNotNull { candidate ->
        val member = candidate.employee
        val web = member.link.kind == OfficeKind.WEB
        val permission = if (stage.kind == Deliverable.TEXT) OfficePermission.OFFICE_TEXT else OfficePermission.OFFICE_FILES
        if (!member.enabled || permission !in member.permissions) return@mapNotNull null
        val mediaSpecialist = member.specialties.any { mediaWords.getValue(stage.kind).containsMatchIn(normalizedLabel(it)) }
        val capabilities = candidate.source.capabilities
        val supported = when (stage.kind) {
            Deliverable.TEXT -> if (web) OfficeCapability.WEB_CONVERSATION in capabilities
                else OfficeCapability.TEXT in capabilities && candidate.allowsApi
            else -> web && (OfficeCapability.MEDIA_WORKFLOW in capabilities || mediaSpecialist)
        }
        if (!supported || (!web && candidate.status.availability == OfficeAvailability.UNAVAILABLE && candidate.availableAt <= now))
            return@mapNotNull null
        val specialties = member.specialties.filter {
            Regex("""\b${Regex.escape(normalizedLabel(it))}\b""").containsMatchIn(words)
        }
        val reason = buildList {
            if (web) add("Aba vinculada com operação manual") else add("Integração de texto autorizada")
            if (specialties.isNotEmpty()) add("especialidade " + specialties.joinToString())
            if (candidate.status.availability == OfficeAvailability.AVAILABLE) add("disponibilidade observada")
            if (candidate.availableAt > now) add("limite temporário")
            if (candidate.recentSuccesses > 0) add("${candidate.recentSuccesses} conclusão(ões) registradas")
            candidate.typicalMs?.let { add("tempo mediano observado de ${(it + 500) / 1000} s") }
        }.joinToString(" · ")
        Match(WorkerRoute(member.id, member.name, member.link, candidate.model, web, candidate.possiblyPaid, reason),
            specialties.size, candidate.availableAt <= now,
            if (candidate.status.availability == OfficeAvailability.AVAILABLE) 1 else 0,
            when (member.preference) { OfficePreference.PREFERRED -> 2; OfficePreference.NORMAL -> 1; OfficePreference.RESERVE -> 0 },
            candidate.recentSuccesses, candidate.typicalMs ?: Long.MAX_VALUE)
    }.sortedWith(compareByDescending<Match> { it.ready }
        .thenBy { it.route.assisted }.thenByDescending { it.overlap }
        .thenByDescending { it.availability }.thenBy { it.route.possiblyPaid }
        .thenByDescending { it.preference }.thenByDescending { it.successes }.thenBy { it.speed }
        .thenBy { it.route.name }.thenBy { it.route.employeeId }).map { it.route }
}
