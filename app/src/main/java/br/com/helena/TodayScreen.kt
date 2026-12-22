package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * 0.8.6 · Hoje como ponto de partida: um destaque roxo com o foco do dia (o que espera você primeiro, ou a próxima
 * ação do projeto), seguido de listas curtas por estado. Cada etiqueta diz o estado em palavras além da cor.
 * Cada item abre o registro real pelo ID; nada é aprovado ou enviado daqui.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TodayScreen(
    state: TodayState,
    openMenu: () -> Unit,
    openItem: (OsItem) -> Unit,
    chooseGeneral: (Boolean) -> Unit,
    openChat: () -> Unit,
    openTabs: () -> Unit,
    openProjects: () -> Unit,
    ask: (String) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val today = state.today
    val dateLine = remember(state.now) {
        java.text.SimpleDateFormat("EEEE, d 'de' MMMM", java.util.Locale("pt", "BR")).format(java.util.Date(state.now))
            .replaceFirstChar { it.uppercase() }
    }
    Column(Modifier.fillMaxSize()) {
        LaCremeTopBar(title = "Hoje", subtitle = dateLine, onMenu = openMenu)
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "scope") {
                // Escopo: projeto ativo ou todos. Trocar de espaço continua explícito.
                LaCremeSegments(listOf(if (state.hasProject) state.spaceTitle else "Sem projeto ativo", "Todos os espaços"),
                    if (state.general) 1 else 0, Modifier.padding(bottom = 8.dp)) { chooseGeneral(it == 1) }
            }
            item(key = "focus") { TodayFocus(state, openItem, openChat, openProjects) }
            state.notice?.let { notice -> item(key = "notice") { LaCremeNotice(notice, scheme.error, Modifier.padding(top = 12.dp)) } }
            if (today != null && !today.empty) {
                // O primeiro item que espera você já está no destaque; os demais seguem aqui.
                todaySection("Também espera você", null, today.needs.drop(1), TodayNeedsCap - 1, state, openItem)
                todaySection("Em andamento", "Seguem sozinhas; toque para acompanhar.", today.active, TodayNeedsCap, state, openItem)
                todaySection("Resultados recentes", null, today.results, null, state, openItem)
                todaySection(if (state.general) "Conversas" else "Conversas recentes", null, today.conversations, null, state, openItem)
            }
            item(key = "ask") {
                Visual086SectionTitle("Perguntar à Helena", caption = "Respondidas com os registros deste aparelho, sem enviar nada.")
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Onde parei?", "O que precisa de mim?", "Qual é o próximo passo?").forEach { q ->
                        SuggestionChip(onClick = { ask(q) }, label = { Text(q, style = MaterialTheme.typography.labelLarge) },
                            shape = RoundedCornerShape(50), modifier = Modifier.heightIn(min = 48.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                NextMessageLine(state, openChat, openProjects)
            }
        }
    }
}

/** Limite com que o PersonalOs entrega as listas de pendências e andamento (contagem mostra "8+" no limite). */
private const val TodayNeedsCap = 8

/** Destaque do dia: carregando, dia livre, algo esperando você ou a próxima ação. Um só cartão, sem aninhar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TodayFocus(state: TodayState, openItem: (OsItem) -> Unit, openChat: () -> Unit, openProjects: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val today = state.today
    val scope = if (state.general) "Todos os espaços" else state.spaceTitle
    Visual086Hero {
        Visual086Eyebrow("Foco · $scope")
        when {
            today == null -> LaCremeProgress("Reunindo o que aconteceu")
            today.empty -> {
                Text(if (state.general) "Dia livre" else "Dia livre em ${today.title}", style = MaterialTheme.typography.headlineSmall)
                Text("Quando algo precisar de você, aparece aqui primeiro. Comece com um pedido à Helena ou abra um projeto.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                TodayButtons("Conversar com a Helena", openChat, "Abrir projetos", openProjects)
            }
            today.needs.isNotEmpty() -> {
                val first = today.needs.first()
                val tone = visual086Tone(first.kind)
                Text(visual086NeedsHeadline(today.needs.size, TodayNeedsCap), style = MaterialTheme.typography.headlineSmall)
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Visual086StatusTag(tone, first.kind.title)
                        Text(osAgo(state.now, first.at), Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant, maxLines = 1)
                    }
                    Text(first.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(listOfNotNull(first.status, first.detail, first.origin.takeIf { state.general }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
                Button(onClick = { openItem(first) }, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(visual086OpenVerb(first.kind))
                }
                today.next?.let { next ->
                    HorizontalDivider(color = Lavender.copy(alpha = .18f))
                    TodayNextLine(next, openProjects)
                }
            }
            today.next != null -> {
                Text("Próxima ação", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                Text(today.next, style = MaterialTheme.typography.headlineSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                Text(if (today.active.isEmpty()) "Nada esperando você agora."
                    else "Nada esperando você. ${visual086Count(today.active.size, TodayNeedsCap)} em andamento sozinhas.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                TodayButtons("Abrir o projeto", openProjects, "Conversar com a Helena", openChat)
            }
            else -> {
                Text("Nada esperando você", style = MaterialTheme.typography.headlineSmall)
                Text("Registre a próxima ação no resumo do projeto para ela aparecer aqui.",
                    style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                TodayButtons("Definir próxima ação", openProjects, "Conversar com a Helena", openChat)
            }
        }
        today?.summary?.let { summary ->
            Text(summary, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun TodayNextLine(next: String, openProjects: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClick = openProjects)
        .heightIn(min = 48.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Depois: próxima ação do projeto", style = MaterialTheme.typography.labelMedium, color = Lavender)
            Text(next, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, "Abrir o projeto", tint = Lavender, modifier = Modifier.size(18.dp))
    }
}

/** Ação principal cheia e secundária em contorno; empilham para caber em 360 dp com fonte grande. */
@Composable
private fun TodayButtons(primary: String, onPrimary: () -> Unit, secondary: String, onSecondary: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onPrimary, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(primary) }
        OutlinedButton(onClick = onSecondary, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            border = BorderStroke(1.dp, Lavender.copy(alpha = .45f))) { Text(secondary, color = Lavender) }
    }
}

/** Destino da próxima mensagem, perto das perguntas que vão para o chat. */
@Composable
private fun NextMessageLine(state: TodayState, openChat: () -> Unit, openProjects: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = openChat, shape = RoundedCornerShape(20.dp), color = scheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Próxima mensagem: ${state.spaceTitle}, conversa ${state.threadTitle}, ${state.executor}. Toque para abrir." }) {
        Row(Modifier.padding(start = 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (state.blocked != null) scheme.error else ActivityMint))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text("Sua próxima mensagem vai para", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                Text("${state.spaceTitle} · ${state.threadTitle}", style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(state.blocked ?: state.executor, style = MaterialTheme.typography.labelSmall,
                    color = if (state.blocked != null) scheme.error else scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            TextButton(onClick = openProjects, modifier = Modifier.heightIn(min = 48.dp)) { Text("Trocar") }
        }
    }
}

/** Estado pronto para a tela (montado pelo MainActivity a partir do PersonalOsRunner e do chat). */
internal data class TodayState(
    val today: OsToday?,
    val general: Boolean,
    val hasProject: Boolean,
    val spaceTitle: String,
    val threadTitle: String,
    val executor: String,
    val blocked: String?,
    val notice: String?,
    val now: Long
)

private fun androidx.compose.foundation.lazy.LazyListScope.todaySection(title: String, caption: String?, items: List<OsItem>, cap: Int?,
    state: TodayState, open: (OsItem) -> Unit) {
    if (items.isEmpty()) return
    item(key = "h-$title") { Visual086SectionTitle(title, visual086Count(items.size, cap), caption) }
    item(key = "l-$title") {
        LaCremeGroup {
            items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 14.dp), color = scheme086Line())
                TodayRow(item, state, open)
            }
        }
    }
}

@Composable
private fun scheme086Line() = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .5f)

@Composable
private fun TodayRow(item: OsItem, state: TodayState, open: (OsItem) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tone = visual086Tone(item.kind)
    val description = "${item.kind.title}: ${item.title}, ${item.status}" + (item.detail?.let { ", $it" } ?: "") +
        ", ${osAgo(state.now, item.at)}" + if (state.general) ", origem ${item.origin}" else ""
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(16.dp))
        .clickable(role = Role.Button) { open(item) }.semantics(mergeDescendants = true) { contentDescription = description }
        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Visual086ToneIcon(tone)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Visual086StatusTag(tone, item.kind.title, Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text(osAgo(state.now, item.at), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
            }
            Text(listOfNotNull(item.status.takeUnless { normalizedLabel(it) == normalizedLabel(item.kind.title) }, item.detail,
                item.origin.takeIf { state.general }).joinToString(" · ").ifEmpty { item.kind.title },
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
