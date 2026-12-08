package br.com.helena

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class WorkspaceSection(val title: String) {
    HELENA("Helena"), TABS("Abas"), PROJECTS("Projetos")
}

@Composable
internal fun WorkspaceDock(
    selected: WorkspaceSection,
    tabsEnabled: Boolean,
    projectsEnabled: Boolean,
    select: (WorkspaceSection) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        WorkspaceSection.entries.forEach { section ->
            val active = selected == section
            val enabled = when (section) {
                WorkspaceSection.TABS -> tabsEnabled
                WorkspaceSection.PROJECTS -> projectsEnabled
                WorkspaceSection.HELENA -> true
            }
            val tint by animateColorAsState(
                when {
                    !enabled -> scheme.onSurfaceVariant.copy(alpha = .55f)
                    active -> scheme.primary
                    else -> scheme.onSurfaceVariant
                },
                tween(180), label = "cor da navegação"
            )
            val fill by animateColorAsState(
                if (active) scheme.primaryContainer else Color.Transparent,
                tween(180), label = "fundo da navegação"
            )
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(fill)
                    .selectable(active, enabled = enabled, role = Role.Tab, onClick = { select(section) })
                    .heightIn(min = 50.dp).padding(horizontal = 5.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    when (section) {
                        WorkspaceSection.HELENA -> Icons.Outlined.ChatBubbleOutline
                        WorkspaceSection.TABS -> Icons.Outlined.Layers
                        WorkspaceSection.PROJECTS -> Icons.Outlined.FolderOpen
                    },
                    contentDescription = null, modifier = Modifier.size(19.dp), tint = tint
                )
                Text(
                    section.title, color = tint, style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1
                )
            }
        }
    }
}

@Composable
internal fun LaCremeMark(modifier: Modifier = Modifier) {
    Image(
        painterResource(R.drawable.lacreme_mark), contentDescription = null,
        modifier = modifier
    )
}

@Composable
internal fun Appear(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val progress by animateFloatAsState(
        if (entered) 1f else 0f, tween(230), label = "entrada da tela"
    )
    val shift = with(LocalDensity.current) { 9.dp.toPx() }
    Box(modifier.graphicsLayer {
        alpha = progress
        translationY = shift * (1f - progress)
    }) { content() }
}

@Composable
internal fun ProjectWorkspace(
    chat: HelenaChat,
    pickProject: () -> Unit,
    selectProject: (ProjectDocument?) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 22.dp, end = 22.dp, top = 22.dp, bottom = 18.dp)
    ) {
        item {
            Appear {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Projetos", style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.SemiBold, letterSpacing = (-1.1).sp
                    )
                    Button(onClick = pickProject, enabled = !chat.importing && !chat.busy) {
                        Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (chat.importing) "Importando…" else "Importar .md")
                    }
                    if (chat.projects.isEmpty()) {
                        Text(
                            "Importe um arquivo Markdown para conversar com a Helena sobre um projeto.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
        }
        item {
            ProjectRow(
                "Conversa geral", chat.project == null,
                enabled = !chat.importing && !chat.busy,
                onClick = { selectProject(null) }
            )
        }
        items(chat.projects, key = { it.id }) { project ->
            ProjectRow(
                project.title, chat.project == project,
                enabled = !chat.importing && !chat.busy,
                onClick = { selectProject(project) }
            )
        }
    }
}

@Composable
private fun ProjectRow(title: String, current: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    HorizontalDivider(color = scheme.outlineVariant)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .heightIn(min = 61.dp).padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            shape = CircleShape, color = if (current) scheme.primaryContainer else scheme.surface
        ) {
            Box(Modifier.size(39.dp), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Outlined.FolderOpen, contentDescription = null,
                    modifier = Modifier.size(18.dp), tint = if (current) scheme.primary else scheme.onSurfaceVariant
                )
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (current) {
                Text("Conversa ativa", color = scheme.secondary, style = MaterialTheme.typography.labelSmall)
            }
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = scheme.onSurfaceVariant,
            modifier = Modifier.size(17.dp))
    }
}
