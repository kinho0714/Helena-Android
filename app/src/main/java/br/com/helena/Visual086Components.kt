package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.RateReview
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// 0.8.6 · Peças visuais compartilhadas por Hoje, Mais, Workspace, Equipe, Tarefas e Atividade.
// Só apresentação: nenhuma peça chama lógica, grava dados ou aprova algo ao ser desenhada.

/**
 * Tom de estado com texto, ícone e cor. A cor nunca é o único sinal: toda etiqueta carrega a palavra
 * ("Revisão", "Falhou", "Em andamento", "Concluída"…) e um ícone diferente.
 */
internal enum class Visual086Tone(val label: String, val color: Color, val icon: ImageVector) {
    ATTENTION("Sua vez", ActivityPeach, Icons.Outlined.TouchApp),
    REVIEW("Revisão", Lavender, Icons.Outlined.RateReview),
    FAILED("Falhou", ActivityRose, Icons.Outlined.ErrorOutline),
    PAUSED("Interrompida", ActivityAmber, Icons.Outlined.PauseCircle),
    ACTIVE("Em andamento", Periwinkle, Icons.Outlined.Sync),
    WAITING("Aguardando", ActivityAmber, Icons.Outlined.HourglassEmpty),
    DONE("Concluída", ActivityMint, Icons.Outlined.CheckCircle),
    IDEA("Sugestão", Lavender, Icons.Outlined.AutoAwesome),
    CHAT("Conversa", Muted, Icons.Outlined.ChatBubbleOutline),
    CANCELLED("Cancelada", Muted, Icons.Outlined.Block)
}

/** Tom de cada tipo de item de Hoje. Mantém a ordem e o significado de [OsItemKind]. */
internal fun visual086Tone(kind: OsItemKind): Visual086Tone = when (kind) {
    OsItemKind.CHECK, OsItemKind.APPROVAL, OsItemKind.PROPOSAL -> Visual086Tone.REVIEW
    OsItemKind.MANUAL -> Visual086Tone.ATTENTION
    OsItemKind.FAILED -> Visual086Tone.FAILED
    OsItemKind.INTERRUPTED -> Visual086Tone.PAUSED
    OsItemKind.SUGGESTION -> Visual086Tone.IDEA
    OsItemKind.WAITING -> Visual086Tone.WAITING
    OsItemKind.RUNNING -> Visual086Tone.ACTIVE
    OsItemKind.RESULT -> Visual086Tone.DONE
    OsItemKind.CONVERSATION -> Visual086Tone.CHAT
}

/** Verbo da ação principal de um item que espera você. Só rótulo: o toque abre o registro, nada é aprovado aqui. */
internal fun visual086OpenVerb(kind: OsItemKind): String = when (kind) {
    OsItemKind.CHECK -> "Conferir"
    OsItemKind.APPROVAL -> "Revisar e decidir"
    OsItemKind.PROPOSAL -> "Ver proposta"
    OsItemKind.MANUAL -> "Abrir etapa"
    OsItemKind.FAILED -> "Ver o que falhou"
    OsItemKind.INTERRUPTED -> "Ver onde parou"
    OsItemKind.SUGGESTION -> "Ver sugestão"
    else -> "Abrir"
}

/**
 * Contagem fiel de uma lista que pode ter sido cortada antes de chegar à tela.
 * Quando a lista chegou no limite, mostra "8+" em vez de fingir que são exatamente 8.
 */
internal fun visual086Count(shown: Int, cap: Int?): String =
    if (cap != null && shown >= cap) "$cap+" else shown.toString()

/** Frase de abertura do destaque de Hoje, com plural correto e sem contagem inventada. */
internal fun visual086NeedsHeadline(shown: Int, cap: Int?): String = when {
    shown <= 0 -> "Nada esperando você"
    shown == 1 -> "1 coisa precisa de você"
    else -> "${visual086Count(shown, cap)} coisas precisam de você"
}

/** Etiqueta de estado: ícone + palavra sobre um fundo do tom. Lida pelo leitor de tela como texto. */
@Composable
internal fun Visual086StatusTag(tone: Visual086Tone, label: String, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(50)).background(tone.color.copy(alpha = .14f))
        .padding(start = 7.dp, end = 10.dp, top = 3.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(tone.icon, null, tint = tone.color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = tone.color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pastilha de ícone no tom, usada à esquerda das linhas. */
@Composable
internal fun Visual086ToneIcon(tone: Visual086Tone, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(tone.color.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
        Icon(tone.icon, null, tint = tone.color, modifier = Modifier.size(20.dp))
    }
}

/** Destaque roxo do topo da tela (um por tela). Fundo em degradê suave, sem cartões dentro. */
@Composable
internal fun Visual086Hero(modifier: Modifier = Modifier, accent: Color = Violet, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = Color.Transparent,
        border = BorderStroke(1.dp, accent.copy(alpha = .35f))) {
        Column(Modifier.background(Brush.linearGradient(listOf(accent.copy(alpha = .34f), Raised.copy(alpha = .92f), Panel)))
            .padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** Sobrelinha curta do destaque ("FOCO · Aurora"). */
@Composable
internal fun Visual086Eyebrow(text: String, color: Color = Lavender, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Título de seção com contagem opcional à direita e marcação de cabeçalho para leitores de tela. */
@Composable
internal fun Visual086SectionTitle(title: String, count: String? = null, caption: String? = null) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
            count?.let {
                Text(it, Modifier.clip(RoundedCornerShape(50)).background(scheme.primary.copy(alpha = .16f))
                    .padding(horizontal = 10.dp, vertical = 2.dp), style = MaterialTheme.typography.labelMedium, color = scheme.primary)
            }
        }
        caption?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
    }
}

// ---- Tons por tipo de registro (Atividade, Tarefas, Fluxos, Equipe) ---------------------------------------------

/** Atividade em segundo plano: falha e espera por você são estados diferentes, cada um com sua palavra. */
internal fun visual086Tone(status: WorkStatus): Visual086Tone = when (status) {
    WorkStatus.RUNNING -> Visual086Tone.ACTIVE
    WorkStatus.MANUAL -> Visual086Tone.ATTENTION
    WorkStatus.PAUSED -> Visual086Tone.PAUSED
    WorkStatus.FAILED -> Visual086Tone.FAILED
    WorkStatus.DONE -> Visual086Tone.DONE
    WorkStatus.CANCELLED -> Visual086Tone.CANCELLED
}

/** Tarefa delegada. Planejando pede a sua revisão do plano; fila e dependência são espera, não execução. */
internal fun visual086Tone(state: DelegationState): Visual086Tone = when (state) {
    DelegationState.PLANNING -> Visual086Tone.REVIEW
    DelegationState.QUEUED, DelegationState.DEPENDENCY -> Visual086Tone.WAITING
    DelegationState.RUNNING -> Visual086Tone.ACTIVE
    DelegationState.MANUAL -> Visual086Tone.ATTENTION
    DelegationState.PAUSED -> Visual086Tone.PAUSED
    DelegationState.FAILED -> Visual086Tone.FAILED
    DelegationState.DONE -> Visual086Tone.DONE
    DelegationState.CANCELLED -> Visual086Tone.CANCELLED
}

/** Execução de fluxo. */
internal fun visual086Tone(state: WorkflowRunState): Visual086Tone = when (state) {
    WorkflowRunState.RUNNING -> Visual086Tone.ACTIVE
    WorkflowRunState.APPROVAL, WorkflowRunState.CHECK -> Visual086Tone.REVIEW
    WorkflowRunState.REPLY -> Visual086Tone.WAITING
    WorkflowRunState.PAUSED -> Visual086Tone.PAUSED
    WorkflowRunState.FAILED -> Visual086Tone.FAILED
    WorkflowRunState.DONE -> Visual086Tone.DONE
    WorkflowRunState.CANCELLED -> Visual086Tone.CANCELLED
}

/** Fluxo aberto que depende de você (revisar, conferir, retomar ou ver erro), separado do que só está rodando. */
internal fun visual086RunNeedsYou(state: WorkflowRunState): Boolean =
    state in setOf(WorkflowRunState.APPROVAL, WorkflowRunState.CHECK, WorkflowRunState.PAUSED, WorkflowRunState.FAILED)

/** Ordem dentro de cada grupo da Atividade: o que depende de você e falhas primeiro, depois execução, depois histórico. */
internal fun visual086WorkRank(status: WorkStatus): Int = when (status) {
    WorkStatus.MANUAL -> 0
    WorkStatus.FAILED -> 1
    WorkStatus.PAUSED -> 2
    WorkStatus.RUNNING -> 3
    WorkStatus.DONE -> 4
    WorkStatus.CANCELLED -> 5
}

internal fun visual086TaskRank(state: DelegationState): Int = when (state) {
    DelegationState.MANUAL, DelegationState.PLANNING -> 0
    DelegationState.FAILED -> 1
    DelegationState.PAUSED -> 2
    DelegationState.RUNNING -> 3
    DelegationState.QUEUED, DelegationState.DEPENDENCY -> 4
    DelegationState.DONE -> 5
    DelegationState.CANCELLED -> 6
}

/** Grupos da Equipe na tela, na ordem de prioridade. */
internal enum class Visual086TeamGroup(val title: String, val caption: String) {
    WORKING("Trabalhando agora", "Toque para ver a tarefa em curso."),
    WAITING("Aguardando você", "Há uma etapa parada esperando a sua decisão."),
    ATTENTION("Precisam de atenção", "Conexão indisponível ou ainda não verificada. Abra para verificar."),
    READY("Prontos", "Disponíveis para a próxima tarefa.")
}

internal fun visual086TeamGroup(status: OfficeStatus): Visual086TeamGroup = when {
    status.activity == OfficeActivity.WORKING -> Visual086TeamGroup.WORKING
    status.activity == OfficeActivity.WAITING -> Visual086TeamGroup.WAITING
    status.availability == OfficeAvailability.UNAVAILABLE || status.availability == OfficeAvailability.UNKNOWN -> Visual086TeamGroup.ATTENTION
    else -> Visual086TeamGroup.READY
}

/** Estado de uma pessoa da equipe em palavras e tom. "Desconhecido" vira "Não verificado", sem sugerir falha. */
internal fun visual086TeamTag(status: OfficeStatus): Pair<Visual086Tone, String> = when {
    status.activity == OfficeActivity.WORKING -> Visual086Tone.ACTIVE to "Trabalhando"
    status.activity == OfficeActivity.WAITING -> Visual086Tone.ATTENTION to "Aguardando você"
    status.availability == OfficeAvailability.UNAVAILABLE -> Visual086Tone.FAILED to "Indisponível"
    status.availability == OfficeAvailability.UNKNOWN -> Visual086Tone.WAITING to "Não verificado"
    status.availability == OfficeAvailability.AVAILABLE -> Visual086Tone.DONE to "Disponível"
    else -> Visual086Tone.DONE to "Configurado"
}

/** Execução de skill. Prévia preparada pede a sua confirmação; retorno manual é espera. */
internal fun visual086Tone(state: SkillRunState): Visual086Tone = when (state) {
    SkillRunState.PREPARED -> Visual086Tone.REVIEW
    SkillRunState.RUNNING -> Visual086Tone.ACTIVE
    SkillRunState.WAITING -> Visual086Tone.WAITING
    SkillRunState.FAILED -> Visual086Tone.FAILED
    SkillRunState.INTERRUPTED -> Visual086Tone.PAUSED
    SkillRunState.DONE -> Visual086Tone.DONE
    SkillRunState.CANCELLED -> Visual086Tone.CANCELLED
}
