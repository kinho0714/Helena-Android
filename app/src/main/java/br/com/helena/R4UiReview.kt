package br.com.helena

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// 0.8.6 PRE R4 · Estado da Revisão coerente com a análise.
// Teste físico 085: Gemini 503 na parte 1/9 com seis partes pendentes mostrava "Tudo revisado".
// Agora "Tudo revisado" só aparece sem propostas, sem análise em curso e sem nenhuma parte pendente ou falha.

internal enum class R4ReviewPhase { ALL_REVIEWED, WAITING_DECISION, RUNNING, PAUSED, FAILED, PARTIAL, SAVED_INCOMPLETE, DONE }

internal data class R4ReviewStatus(
    val phase: R4ReviewPhase, val title: String, val detail: String, val tone: Visual086Tone?,
    /** Há algo real para retomar (partes pendentes) e nada em execução. A tela só mostra o botão se houver documento. */
    val resumable: Boolean,
)

/** Parte interrompida, lida do registro de partes da própria análise (sem inventar estado). */
internal data class R4PartIssue(val part: Int, val reason: String, val failure: Boolean)

/** Análise salva com partes pendentes, encontrada fora da execução atual (por exemplo, depois de reabrir o app). */
internal data class R4SavedAnalysis(val documentId: String, val documentName: String, val engine: MemoryEngine, val pendingParts: Int)

private val R4FailureLabels = listOf("Serviço indisponível", "Limite de uso", "Confira a autenticação", "Tempo esgotado")
private val R4PauseLabels = listOf("Interrompida", "Pausada", "Em análise")

/** Primeira parte com falha ou interrupção no registro `N. rótulo · motor · seção`. */
internal fun r4PartIssue(state: BrainAnalysisState?, running: Boolean): R4PartIssue? {
    state ?: return null
    var paused: R4PartIssue? = null
    for (line in state.partStatus) {
        val number = line.substringBefore('.').trim().toIntOrNull() ?: continue
        val label = line.substringAfter(". ", "").trim()
        val reason = label.substringBefore(" · ").trim()
        if (R4FailureLabels.any { label.startsWith(it) }) {
            val detail = if (reason == "Serviço indisponível") label.split(" · ").take(2).joinToString(" · ") else reason
            return R4PartIssue(number, detail, failure = true)
        }
        // "Em análise" parado só conta como interrupção quando nada está rodando.
        if (!running && paused == null && R4PauseLabels.any { label.startsWith(it) }) {
            paused = R4PartIssue(number, reason, failure = false)
        }
    }
    return paused
}

/**
 * Estado único da Revisão, de cima para baixo: em execução › falha › interrompida › parcial › concluída ›
 * análise salva incompleta › com propostas › tudo revisado.
 */
internal fun r4ReviewStatus(proposals: Int, analysis: BrainAnalysisState?, running: Boolean,
    saved: List<R4SavedAnalysis> = emptyList()): R4ReviewStatus {
    val waiting = if (proposals > 0) " " + plural(proposals, "proposta aguarda", "propostas aguardam") + " sua decisão." else ""
    if (running) {
        val progress = analysis?.takeIf { it.parts > 0 }?.let { "${it.completed} de ${it.parts} partes concluídas · " +
            plural(it.added, "proposta nova", "propostas novas") + "." } ?: "Preparando as partes do original."
        return R4ReviewStatus(R4ReviewPhase.RUNNING, "Análise em andamento", progress + waiting, Visual086Tone.ACTIVE, resumable = false)
    }
    if (analysis != null && analysis.parts > 0) {
        val remaining = (analysis.parts - analysis.completed).coerceAtLeast(0)
        val issue = r4PartIssue(analysis, running = false)
        val base = "${analysis.completed} de ${analysis.parts} partes concluídas"
        val rest = if (remaining > 0) " · " + plural(remaining, "parte por analisar", "partes por analisar") else ""
        val saved0 = if (analysis.completed > 0) " O que já foi analisado está salvo." else ""
        when {
            issue != null && issue.failure -> return R4ReviewStatus(R4ReviewPhase.FAILED,
                "A análise parou na parte ${issue.part} de ${analysis.parts}",
                "Motivo: ${issue.reason}. $base$rest.$saved0 Retomar envia só as partes que faltam.$waiting",
                Visual086Tone.FAILED, resumable = remaining > 0 || analysis.pending > 0)
            issue != null -> return R4ReviewStatus(R4ReviewPhase.PAUSED, "Análise interrompida na parte ${issue.part} de ${analysis.parts}",
                "$base$rest.$saved0 Retomar continua das partes que faltam.$waiting", Visual086Tone.PAUSED,
                resumable = remaining > 0 || analysis.pending > 0)
            remaining > 0 || analysis.pending > 0 -> return R4ReviewStatus(R4ReviewPhase.PARTIAL, "Análise parcial",
                "$base$rest" + (if (analysis.pending > 0) " · " + plural(analysis.pending, "parte com trechos para refazer", "partes com trechos para refazer") else "") +
                    ".$waiting", Visual086Tone.WAITING, resumable = true)
            proposals > 0 -> return R4ReviewStatus(R4ReviewPhase.DONE, "Análise concluída",
                "$base.$waiting", Visual086Tone.REVIEW, resumable = false)
            else -> return R4ReviewStatus(R4ReviewPhase.ALL_REVIEWED, "Tudo revisado",
                "A análise terminou ($base) e nada espera sua aprovação.", Visual086Tone.DONE, resumable = false)
        }
    }
    val incomplete = saved.filter { it.pendingParts > 0 }
    if (incomplete.isNotEmpty()) {
        val parts = incomplete.sumOf { it.pendingParts }
        return R4ReviewStatus(R4ReviewPhase.SAVED_INCOMPLETE, "Análise incompleta",
            plural(parts, "parte pendente", "partes pendentes") + " em " + plural(incomplete.size, "documento", "documentos") +
                " (" + incomplete.take(2).joinToString(", ") { it.documentName } + (if (incomplete.size > 2) " e mais ${incomplete.size - 2}" else "") +
                ")." + waiting, Visual086Tone.WAITING, resumable = true)
    }
    if (proposals > 0) return R4ReviewStatus(R4ReviewPhase.WAITING_DECISION, "Revisão da memória",
        waiting.trim(), null, resumable = false)
    return R4ReviewStatus(R4ReviewPhase.ALL_REVIEWED, "Tudo revisado",
        "Nada esperando sua aprovação. Novas propostas aparecem aqui depois de importar ou analisar um original.", null, resumable = false)
}

/** Documento da análise em memória, pelo lote `hash10-MOTOR` gravado no estado. */
internal fun r4AnalysisTarget(state: BrainAnalysisState?, graph: BrainGraph): Pair<BrainDocument, MemoryEngine>? {
    val batch = state?.batch?.takeIf { it.contains('-') } ?: return null
    val hash = batch.substringBefore('-')
    val engine = MemoryEngine.entries.firstOrNull { it.name == batch.substringAfter('-') } ?: return null
    val doc = graph.documents.firstOrNull { hash.length == 10 && it.contentHash.startsWith(hash) } ?: return null
    return doc to engine
}

/** Aviso da execução anterior só vale na Revisão e enquanto não houver outra análise; fora disso é contexto velho. */
internal fun r4ShowRunnerNotice(onReview: Boolean, running: Boolean, notice: String?, dismissed: String?): Boolean =
    onReview && !running && !notice.isNullOrBlank() && notice != dismissed

@Composable
internal fun R4ReviewStatusCard(status: R4ReviewStatus, analysis: BrainAnalysisState?, notice: String?,
    resume: (() -> Unit)?, resumeBlocked: String?, dismissNotice: (() -> Unit)?) {
    val scheme = MaterialTheme.colorScheme
    var parts by rememberSaveable { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(22.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            status.tone?.let { Visual086StatusTag(it, it.label) }
            Text(status.title, style = MaterialTheme.typography.titleMedium)
            if (status.detail.isNotBlank()) Text(status.detail, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            analysis?.takeIf { it.parts > 0 && status.phase != R4ReviewPhase.SAVED_INCOMPLETE }?.let { state ->
                LinearProgressIndicator(progress = { state.completed.toFloat() / state.parts }, modifier = Modifier.fillMaxWidth())
            }
            notice?.let { text ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        color = if (status.phase == R4ReviewPhase.FAILED) scheme.error else scheme.onSurfaceVariant)
                    if (dismissNotice != null) TextButton(onClick = dismissNotice, modifier = Modifier.heightIn(min = 48.dp)) { Text("Dispensar") }
                }
            }
            if (status.resumable) {
                if (resume != null) FilledTonalButton(onClick = resume, modifier = Modifier.heightIn(min = 48.dp)) { Text("Retomar partes pendentes") }
                else resumeBlocked?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant) }
            }
            if (analysis != null && analysis.partStatus.isNotEmpty() && status.phase != R4ReviewPhase.SAVED_INCOMPLETE) {
                TextButton(onClick = { parts = !parts }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(if (parts) "Ocultar partes" else "Ver partes · ${analysis.partStatus.size}")
                }
                if (parts) analysis.partStatus.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}
