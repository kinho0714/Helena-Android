package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * 0.8.5 · Linguagem visual compartilhada (frente Claude). Só apresentação: nenhum componente decide, aprova ou envia.
 * Cartão de execução = quem executa · conta · projeto · estado, conteúdo legível e ações; detalhes técnicos recolhidos.
 */

@Composable
internal fun Visual085RunCard(
    executor: String, account: String?, project: String?, tone: Color, status: String, live: Boolean = true,
    modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit
) {
    Surface(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(22.dp),
        color = Panel, border = BorderStroke(1.dp, tone.copy(alpha = .38f))) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Visual085Monogram(executor, tone)
                Column(Modifier.weight(1f)) {
                    Text(executor, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.semantics { heading() })
                    val where = listOfNotNull(account?.let { "conta $it" }, project).joinToString(" · ")
                    if (where.isNotBlank()) Text(where, style = MaterialTheme.typography.bodySmall, color = Muted,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Visual085Status(status, tone, Modifier.semantics { if (live) liveRegion = LiveRegionMode.Polite })
            content()
        }
    }
}

/** Inicial do executor num círculo tonal: identifica sem ícone genérico de terminal. */
@Composable
internal fun Visual085Monogram(name: String, tone: Color) {
    Box(Modifier.size(36.dp).clip(CircleShape).background(tone.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
        Text(name.trim().take(1).uppercase(), style = MaterialTheme.typography.titleSmall, color = tone, fontWeight = FontWeight.Bold)
    }
}

/** Estado em uma frase, com ponto de cor (cor nunca é a única informação: o texto diz o estado). */
@Composable
internal fun Visual085Status(text: String, tone: Color, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Ink)
    }
}

/** Texto do pedido como citação legível (não monoespaçado). */
@Composable
internal fun Visual085Quote(text: String, maxLines: Int = 8) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Raised).height(IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(Lavender.copy(alpha = .7f)))
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = MaterialTheme.typography.bodyMedium,
            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

/** Observação de custo/alcance: uma linha discreta com ícone, em vez de texto de aviso colorido. */
@Composable
internal fun Visual085Note(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.Info, null, tint = Muted, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

/** Problema que bloqueia ou exige atenção: sempre visível, nunca escondido em detalhes. */
@Composable
internal fun Visual085Problem(text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Outlined.ErrorOutline, null, tint = Danger, modifier = Modifier.size(16.dp).padding(top = 2.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, color = Danger)
    }
}

/** Estado do pedido ao Codex em linguagem simples (o detalhe técnico fica em codexRunLine). */
internal fun visual085RunStatus(r: WorkflowRun): String {
    val f = r.follow
    return when {
        r.needsCodexReview085 -> "Esperando sua revisão"
        f == null -> r.state.title
        r.state == WorkflowRunState.REPLY -> if (f.last == "executando") "Trabalhando no pedido" else "Enviado · aguardando o Codex"
        r.state == WorkflowRunState.DONE -> "Resposta entregue na conversa"
        r.state == WorkflowRunState.CANCELLED -> "Cancelado aqui · um envio já feito não é desfeito"
        r.state == WorkflowRunState.PAUSED && f.last == "limite" -> "Limite da conta atingido · nada foi trocado"
        r.state == WorkflowRunState.CHECK -> "Precisa de conferência"
        else -> r.state.title
    }
}

@Composable
internal fun Visual085StepNumber(n: Int) {
    Box(Modifier.size(24.dp).clip(CircleShape).background(Selected), contentAlignment = Alignment.Center) {
        Text("$n", style = MaterialTheme.typography.labelMedium, color = Lavender)
    }
}

/** “Verificado agora / há 5 min / há 3 h / em 12/12”. Zero ou ausente = nunca verificado (não inventa data). */
internal fun visual085LastCheck(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0L) return "Ainda não verificado"
    val min = ((now - at).coerceAtLeast(0L)) / 60_000
    return "Última verificação " + when {
        min < 1 -> "agora"
        min < 60 -> "há $min min"
        min < 24 * 60 -> "há ${min / 60} h"
        else -> "em " + java.text.SimpleDateFormat("dd/MM", java.util.Locale("pt", "BR")).format(java.util.Date(at))
    }
}

/** Executores agrupados por natureza (título, dica de uma linha, itens). Grupos vazios não aparecem. */
internal fun visual085ExecutorGroups(entries: List<IntegrationEntry>): List<Triple<String, String, List<IntegrationEntry>>> = listOf(
    Triple("No aparelho", "Modelos locais: nada sai do celular.", entries.filter { it.kind == IntegrationKind.LOCAL }),
    Triple("Contas de API", "Respondem com a sua chave e podem usar cota do provedor.", entries.filter { it.kind == IntegrationKind.API }),
    Triple("Abas assistidas", "Sites que você opera; a Helena prepara e acompanha.", entries.filter { it.kind == IntegrationKind.TAB }),
    Triple("Outros", "Executores sem grupo próprio.", entries.filter { it.kind !in setOf(IntegrationKind.LOCAL, IntegrationKind.API, IntegrationKind.TAB) })
).filter { it.third.isNotEmpty() }
