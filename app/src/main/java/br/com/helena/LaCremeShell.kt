package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Estrutura de navegação da 0.7.3: três destinos fixos (Helena, Abas, Mais), gaveta de conversas,
// central "Mais" com todas as áreas e configurações agrupadas. Só apresentação: cada ação chama
// os mesmos callbacks que já existiam na MainActivity.

internal enum class LaCremeDestination(val title: String) { HELENA("Helena"), TODAY("Hoje"), TABS("Abas"), MORE("Mais") }

/** Barra inferior compacta. Respeita a barra do Android porque fica dentro da área segura da tela. */
@Composable
internal fun LaCremeNavBar(
    selected: LaCremeDestination,
    tabsEnabled: Boolean,
    activityRunning: Boolean,
    todayNeeds: Int = 0,
    select: (LaCremeDestination) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).selectableGroup(),
        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically
    ) {
        LaCremeDestination.entries.forEach { destination ->
            val active = destination == selected
            val enabled = destination != LaCremeDestination.TABS || tabsEnabled
            val fill by animateColorAsState(if (active) scheme.primary.copy(alpha = .18f) else Color.Transparent,
                tween(180), label = "fundo do destino")
            val tint by animateColorAsState(
                when { !enabled -> scheme.onSurfaceVariant.copy(alpha = .4f); active -> scheme.primary; else -> scheme.onSurfaceVariant },
                tween(180), label = "cor do destino")
            Column(
                Modifier.clip(RoundedCornerShape(22.dp))
                    .selectable(active, enabled = enabled, role = Role.Tab, onClick = { select(destination) })
                    .heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.width(56.dp).height(32.dp).clip(RoundedCornerShape(16.dp)).background(fill),
                    contentAlignment = Alignment.Center) {
                    Icon(
                        when (destination) {
                            LaCremeDestination.HELENA -> Icons.Outlined.ChatBubbleOutline
                            LaCremeDestination.TODAY -> Icons.Outlined.Today
                            LaCremeDestination.TABS -> Icons.Outlined.Layers
                            LaCremeDestination.MORE -> Icons.Outlined.Apps
                        },
                        contentDescription = when {
                            destination == LaCremeDestination.HELENA -> "Abrir nova conversa"
                            destination == LaCremeDestination.TODAY && todayNeeds > 0 -> "$todayNeeds esperando você"
                            else -> null
                        },
                        tint = tint, modifier = Modifier.size(21.dp)
                    )
                    if (destination == LaCremeDestination.TODAY && todayNeeds > 0) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 13.dp).size(7.dp)
                            .clip(CircleShape).background(ActivityPeach))
                    }
                    if (destination == LaCremeDestination.MORE && activityRunning) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 5.dp, end = 13.dp).size(7.dp)
                            .clip(CircleShape).background(ActivityLavender))
                    }
                }
                Text(destination.title, color = tint, style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/** Botão redondo da barra superior, no padrão da referência (ícone sobre superfície escura). */
@Composable
internal fun LaCremeRoundButton(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = scheme.surfaceContainerHigh, modifier = Modifier.size(44.dp)) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(icon, contentDescription = description, tint = if (enabled) scheme.onSurface else scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp))
        }
    }
}

/** Cabeçalho único: gaveta à esquerda, título ao centro e ações contextuais à direita. */
@Composable
internal fun LaCremeTopBar(
    title: String,
    subtitle: String?,
    onMenu: () -> Unit,
    onSubtitle: (() -> Unit)? = null,
    menuEnabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LaCremeRoundButton(Icons.Outlined.Menu, "Abrir conversas e navegação", menuEnabled, onMenu)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) {
                Text(subtitle, color = scheme.primary, style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = onSubtitle != null) { onSubtitle?.invoke() }
                        .padding(horizontal = 8.dp, vertical = 2.dp))
            }
        }
        actions()
    }
}

/** Indicador de atividades reais (download, benchmark, tarefa, análise) com contagem. */
@Composable
internal fun LaCremeActivityButton(running: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Box {
        LaCremeRoundButton(Icons.Outlined.Bolt,
            if (running == 0) "Atividade" else "Atividade, $running em andamento", onClick = onClick)
        if (running > 0) {
            Surface(shape = CircleShape, color = ActivityLavender, modifier = Modifier.align(Alignment.TopEnd).size(18.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Text(if (running > 9) "9+" else running.toString(), color = scheme.onPrimary,
                        style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Campo de busca em pílula, usado em Mais, Configurações e na gaveta. */
@Composable
internal fun LaCremeSearchPill(query: String, placeholder: String, onQuery: (String) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 50.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.Search, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            BasicTextField(
                value = query, onValueChange = { onQuery(it.take(80)) }, singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                modifier = Modifier.weight(1f).semantics { contentDescription = placeholder }
            ) { inner ->
                Box {
                    if (query.isEmpty()) Text(placeholder, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    inner()
                }
            }
            if (query.isNotEmpty()) {
                IconButton(onClick = { onQuery("") }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Limpar busca", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

// ---- Central "Mais" -------------------------------------------------------------------------------

internal data class HubItem(
    val title: String,
    val detail: String,
    val icon: ImageVector,
    val accent: Color,
    val enabled: Boolean = true,
    val action: () -> Unit,
    val group: String = "",
    val badge: String? = null
)

/**
 * 0.8.6 · Mais organizado por finalidade. "Seu trabalho" vira uma grade de atalhos grandes (com o que espera você
 * em destaque), os demais grupos ficam em listas curtas com uma linha explicando a finalidade, e Configurações
 * tem um botão fixo no topo além da linha no grupo de preferências. Todos os destinos de [items] continuam aqui.
 */
@Composable
internal fun MoreHub(items: List<HubItem>, close: () -> Unit, openSettings: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = close)
    val settings = HubItem("Configurações", "Inteligência, notificações, backup e sobre", Icons.Outlined.Settings, Lavender,
        action = openSettings, group = "Preferências")
    val all = items + settings
    val searching = query.isNotBlank()
    val visible = all.filter { !searching || normalizedLabel("${it.title} ${it.detail} ${it.group} ${moreGroupTitle(it.group)}").contains(normalizedLabel(query.trim())) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item(key = "top") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                LaCremePageTitle("Mais", modifier = Modifier.weight(1f))
                LaCremeRoundButton(Icons.Outlined.Settings, "Abrir configurações", onClick = openSettings)
            }
        }
        item(key = "search") { LaCremeSearchField(query, { query = it.take(60) }, "Buscar áreas e ajustes", Modifier.padding(bottom = 4.dp)) }
        if (searching) {
            if (visible.isNotEmpty()) item(key = "results") {
                Visual086SectionTitle("Resultados", visible.size.toString())
                LaCremeGroup {
                    visible.forEachIndexed { i, row ->
                        if (i > 0) LaCremeDivider()
                        MoreListRow(row, "${moreGroupTitle(row.group)} · ${row.detail}")
                    }
                }
            }
        } else {
            // A ordem dos grupos segue a primeira aparição em items (Trabalho, Conhecimento, Inteligência, Preferências).
            visible.groupBy { it.group }.forEach { (group, rows) ->
                item(key = "g-$group") { Visual086SectionTitle(moreGroupTitle(group), caption = moreGroupCaption(group)) }
                if (group == "Trabalho") {
                    rows.chunked(2).forEachIndexed { index, pair ->
                        item(key = "t-$group-$index") {
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(bottom = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                pair.forEach { MoreTile(it, Modifier.weight(1f).fillMaxHeight()) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                } else item(key = "l-$group") {
                    // Configurações sobe para o topo do grupo de preferências: é o destino mais procurado ali.
                    val ordered = if (group == settings.group) rows.sortedBy { it !== settings } else rows
                    LaCremeGroup {
                        ordered.forEachIndexed { i, row ->
                            if (i > 0) LaCremeDivider()
                            MoreListRow(row, row.detail)
                        }
                    }
                }
            }
        }
        if (visible.isEmpty()) item(key = "none") {
            LaCremeEmpty("Nada com esse nome", "Tente outra palavra, como “backup”, “equipe” ou “modelos”.",
                action = "Limpar busca", onAction = { query = "" })
        }
        item(key = "end") { Spacer(Modifier.height(24.dp)) }
    }
}

/** Nome do grupo na tela (o agrupamento em si vem de [HubItem.group]). */
internal fun moreGroupTitle(group: String): String = when (group) {
    "Trabalho" -> "Seu trabalho"
    "Preferências" -> "Aparelho e preferências"
    else -> group
}

internal fun moreGroupCaption(group: String): String? = when (group) {
    "Trabalho" -> "Projetos, equipe e o que está rodando agora."
    "Conhecimento" -> "O que a Helena sabe, guarda e revisa."
    "Inteligência" -> "Quem responde e como cada modelo se comporta."
    "Preferências" -> "Ajustes, cópias de segurança e dados do aparelho."
    else -> null
}

private const val MoreBusyNote = "Disponível quando a Helena terminar o trabalho atual"

@Composable
private fun MoreTile(item: HubItem, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val highlight = item.badge != null && item.enabled
    Surface(onClick = item.action, enabled = item.enabled, shape = RoundedCornerShape(22.dp),
        color = if (highlight) item.accent.copy(alpha = .12f) else scheme.surfaceContainer,
        border = if (highlight) androidx.compose.foundation.BorderStroke(1.dp, item.accent.copy(alpha = .45f)) else null,
        modifier = modifier.heightIn(min = 120.dp).semantics(mergeDescendants = true) {
            contentDescription = listOfNotNull(item.title, item.detail, MoreBusyNote.takeIf { !item.enabled }).joinToString(", ")
        }) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(item.accent.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
                    Icon(item.icon, null, tint = if (item.enabled) item.accent else item.accent.copy(alpha = .4f), modifier = Modifier.size(22.dp))
                }
                Spacer(Modifier.weight(1f))
                item.badge?.let { MoreBadge(it, item.accent) }
            }
            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                color = if (item.enabled) scheme.onSurface else scheme.onSurface.copy(alpha = .45f))
            Text(if (item.enabled) item.detail else MoreBusyNote, style = MaterialTheme.typography.bodySmall,
                color = if (highlight) item.accent else scheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun MoreListRow(row: HubItem, supporting: String) {
    val scheme = MaterialTheme.colorScheme
    LaCremeRow(row.title, if (row.enabled) supporting else "$supporting · $MoreBusyNote", row.icon, row.accent, enabled = row.enabled, onClick = row.action,
        end = {
            if (row.badge != null) MoreBadge(row.badge, scheme.primary)
            else Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        })
}

@Composable
private fun MoreBadge(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 9.dp, vertical = 2.dp)) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = Night, fontWeight = FontWeight.Bold)
    }
}

internal data class SettingsEntry(
    val group: String,
    val title: String,
    val detail: String?,
    val icon: ImageVector,
    val action: () -> Unit
)

/** Configurações: lista agrupada no padrão do Android, com busca e voltar para Mais. */
@Composable
internal fun SettingsHub(entries: List<SettingsEntry>, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = close)
    val scheme = MaterialTheme.colorScheme
    val visible = entries.filter { query.isBlank() ||
        normalizedLabel("${it.group} ${it.title} ${it.detail.orEmpty()}").contains(normalizedLabel(query.trim())) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar para Mais") }
                LaCremePageTitle("Configurações", modifier = Modifier.weight(1f))
            }
        }
        item { LaCremeSearchField(query, { query = it.take(60) }, "Buscar configurações", Modifier.padding(bottom = 4.dp)) }
        visible.groupBy(SettingsEntry::group).forEach { (group, rows) ->
            item(key = "group-$group") { LaCremeGroupHeader(group) }
            item(key = "rows-$group") {
                LaCremeGroup {
                    rows.forEachIndexed { index, row ->
                        if (index > 0) LaCremeDivider()
                        LaCremeRow(row.title, row.detail, row.icon, scheme.primary, onClick = row.action.takeIf { group != "Sobre" })
                    }
                }
            }
        }
        if (visible.isEmpty()) item { LaCremeEmpty("Nenhuma configuração encontrada", "Tente outra palavra.") }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

/** Saudação pelo horário local do aparelho. */
internal fun greetingFor(hour: Int): String = when (hour) {
    in 5..11 -> "Bom dia"
    in 12..17 -> "Boa tarde"
    else -> "Boa noite"
}
