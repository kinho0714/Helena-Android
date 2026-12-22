package br.com.helena

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Today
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class WorkspaceSection(val title: String) {
    HELENA("Helena"), TODAY("Hoje"), TABS("Abas"), PROJECTS("Projetos"), MEMORY("Memória")
}

@Composable
internal fun WorkspaceDock(
    selected: WorkspaceSection,
    tabsEnabled: Boolean,
    projectsEnabled: Boolean,
    select: (WorkspaceSection) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
        color = scheme.surface, shape = RoundedCornerShape(30.dp),
        border = BorderStroke(1.dp, scheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            WorkspaceSection.entries.forEach { section ->
                val active = selected == section
                val enabled = when (section) {
                    WorkspaceSection.TABS -> tabsEnabled
                    WorkspaceSection.PROJECTS -> projectsEnabled
                    WorkspaceSection.HELENA, WorkspaceSection.TODAY, WorkspaceSection.MEMORY -> true
                }
                val tint by animateColorAsState(
                    when {
                        !enabled -> scheme.onSurfaceVariant.copy(alpha = .5f)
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
                    Modifier.weight(1f).clip(RoundedCornerShape(25.dp)).background(fill)
                        .selectable(active, enabled = enabled, role = Role.Tab, onClick = { select(section) })
                        .heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 5.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        when (section) {
                            WorkspaceSection.HELENA -> Icons.Outlined.ChatBubbleOutline
                            WorkspaceSection.TODAY -> Icons.Outlined.Today
                            WorkspaceSection.TABS -> Icons.Outlined.Layers
                            WorkspaceSection.PROJECTS -> Icons.Outlined.FolderOpen
                            WorkspaceSection.MEMORY -> Icons.Outlined.AccountTree
                        },
                        contentDescription = null,
                        modifier = Modifier.size(19.dp), tint = tint
                    )
                    Text(section.title, color = tint, style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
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
internal fun LaCremeWordmark(modifier: Modifier = Modifier, size: Int = 24) {
    val scheme = MaterialTheme.colorScheme
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontWeight = FontWeight.Normal, color = scheme.primary)) {
                append("la")
            }
            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = scheme.onBackground)) {
                append("Creme")
            }
        },
        modifier = modifier, fontFamily = FontFamily.Serif, fontSize = size.sp,
        letterSpacing = (-.4).sp, maxLines = 1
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
    openBackup: () -> Unit,
    backupEnabled: Boolean,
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
                        "Projetos", style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Medium, letterSpacing = (-.8).sp
                    )
                    Button(onClick = pickProject, enabled = !chat.importing && !chat.busy) {
                        Icon(Icons.AutoMirrored.Outlined.NoteAdd, contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (chat.importing) "Importando…" else "Importar .md")
                    }
                    androidx.compose.material3.TextButton(onClick = openBackup, enabled = backupEnabled) {
                        Text("Backup e restauração")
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
    Surface(
        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
        color = if (current) scheme.primaryContainer else scheme.surface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, if (current) scheme.primary.copy(alpha = .55f) else scheme.outlineVariant)
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
                .heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape, color = if (current) scheme.primary else scheme.primaryContainer
            ) {
                Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.FolderOpen, contentDescription = null,
                        modifier = Modifier.size(19.dp), tint = if (current) scheme.onPrimary else scheme.primary
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (current) {
                    Text("Conversa ativa", color = scheme.primary, style = MaterialTheme.typography.labelSmall)
                }
            }
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp))
        }
    }
}
