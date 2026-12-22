package br.com.helena

import android.content.Context

// 0.8.7 PRE R1 · Fase 1 da orquestração: durabilidade comum dos efeitos (SKILL, TEAM, TOOL).
// Regra: reserva gravada (chave + hash do conteúdo efetivo) → marca de envio gravada → efeito → resultado gravado.
// O registro continua sendo WorkflowRun/WorkflowStepRun (runs-v1.json). Nada de banco, serviço ou diário novo.
// A recuperação lê os campos gravados, não a chave liga/desliga: registros novos ficam protegidos mesmo que ela seja
// desligada depois da interrupção.

/** Chave interna, desligada por padrão. Ligar: preferência privada `orq-087` → `durable-effects = true`. */
internal object Orq087Flag {
    const val Prefs = "orq-087"
    const val Key = "durable-effects"
    fun read(context: Context): Boolean =
        runCatching { context.getSharedPreferences(Prefs, Context.MODE_PRIVATE).getBoolean(Key, false) }.getOrDefault(false)
}

/**
 * Identidade estável de um efeito: missão (execução), etapa, tentativa lógica, projeto, perfil, destino e hash do
 * conteúdo efetivo. Mesmo conteúdo na mesma tentativa lógica → mesma chave; qualquer mudança → outra chave.
 * Só hashes e IDs entram; nenhum texto enviado é gravado.
 */
internal fun orqEffectKey(runId: String, stepId: String, attempt: Int, projectId: String, profile: String,
    destination: String, payloadHash: String): String {
    require(attempt >= 1) { "Tentativa lógica começa em 1." }
    require(payloadHash.length == 64) { "Hash do conteúdo inválido." }
    val parts = listOf("v1", runId, stepId, attempt.toString(), projectId, profile, destination, payloadHash)
    return "hx-" + sha256Hex(parts.joinToString("\u0000") { it.replace("\u0000", "") }).take(40)
}

internal fun orqPayloadHash(content: String): String = sha256Hex(content)

/** Onde a queda pode ter acontecido, lido só do que foi gravado na etapa. */
internal enum class OrqWindow {
    /** Sem chave: registro antigo (0.8.6 ou chave desligada no momento do envio). Regra anterior do motor. */
    LEGACY,
    /** Chave reservada, sem marca de envio: o efeito comprovadamente não começou. */
    RESERVED,
    /** Marca de envio gravada, sem resultado: o efeito pode ter começado. */
    SENT,
}

internal fun orqWindow(step: WorkflowStepRun): OrqWindow = when {
    step.sentAt != null -> OrqWindow.SENT
    step.key != null || step.earlyReservation -> OrqWindow.RESERVED
    else -> OrqWindow.LEGACY
}

/** Como o efeito pode ser recuperado depois de uma queda. */
internal enum class OrqEffectKind {
    /** Skill no aparelho ou Helena Local: refazer não tem efeito fora do celular. */
    LOCAL,
    /** API, equipe (TEAM): sem recibo consultável no provedor. */
    EXTERNAL,
    /** Aba assistida: você envia; a tarefa do escritório é a evidência. */
    ASSISTED,
    /** Ferramenta MCP sem idempotência declarada. */
    TOOL,
}

internal fun orqEffectKind(kind: WorkflowStepKind, executor: SkillExecutor): OrqEffectKind = when {
    kind == WorkflowStepKind.TOOL -> OrqEffectKind.TOOL
    executor == SkillExecutor.WEB_ASSISTED -> OrqEffectKind.ASSISTED
    executor.external -> OrqEffectKind.EXTERNAL
    else -> OrqEffectKind.LOCAL
}

internal enum class OrqRecovery {
    /** Nada foi enviado: pode voltar à fila ou à aprovação, mantendo a tentativa lógica. */
    NOT_SENT,
    /** Seguro refazer no aparelho. */
    REDO_LOCAL,
    /** Envio incerto: você confere. Nada é reenviado sozinho. */
    CHECK,
    /** Seguir a regra anterior do motor (registro sem chave, ou há recibo do Skills Engine que decide). */
    LEGACY,
}

/** O que o Skills Engine sabe da execução reservada (para TOOL não há recibo local: [NONE]). */
internal enum class OrqReceipt { NONE, MISSING, PREPARED, OTHER }

/**
 * Política de recuperação para uma etapa ocupada sem processo vivo. Nunca devolve reenvio automático de efeito externo:
 * o pior caso é [OrqRecovery.CHECK].
 */
internal fun orqRecovery(window: OrqWindow, kind: OrqEffectKind, receipt: OrqReceipt): OrqRecovery = when {
    window == OrqWindow.RESERVED -> OrqRecovery.NOT_SENT
    // O Skills Engine é o recibo: preparada e não confirmada = nada rodou, mesmo com a marca gravada.
    receipt == OrqReceipt.PREPARED -> OrqRecovery.NOT_SENT
    receipt == OrqReceipt.OTHER -> OrqRecovery.LEGACY
    window == OrqWindow.LEGACY -> OrqRecovery.LEGACY
    kind == OrqEffectKind.LOCAL && receipt == OrqReceipt.MISSING -> OrqRecovery.REDO_LOCAL
    else -> OrqRecovery.CHECK
}

/**
 * Tentativa lógica da próxima execução: uma reserva que comprovadamente não foi enviada não consome tentativa
 * (nem o limite de [MaxOrchestrationAttempts]). Qualquer envio marcado, ou registro antigo, conta como nova tentativa.
 */
internal fun orqNextAttempt(step: WorkflowStepRun): Int =
    if (orqWindow(step) == OrqWindow.RESERVED && step.attempt >= 1) step.attempt else step.attempt + 1

/**
 * Proteção contra disparo repetido: a mesma chave não pode ser enviada de novo se já tem marca de envio gravada nesta
 * etapa, ou se outra chamada com ela está em andamento neste processo.
 */
internal fun orqDuplicate(step: WorkflowStepRun, key: String, inflight: Set<String>): Boolean =
    key in inflight || (step.key == key && step.sentAt != null)

internal const val OrqWriteFailed = "Não foi possível gravar o registro antes do envio. Nada foi enviado."

internal val OrqKeyPattern = Regex("hx-[0-9a-f]{40}")
