package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

@Composable
internal fun BrainReviewPage(proposals: List<BrainProposal>, revisions: List<BrainRevision>, graph: BrainGraph,
    busy: Boolean, approve: (String) -> Unit, discard: (String) -> Unit, revert: (String) -> Unit,
    openNode: (String) -> Unit, analysis: BrainAnalysisState?) {
    val scheme = MaterialTheme.colorScheme
    var section by rememberSaveable { mutableIntStateOf(0) }
    val conflicts = proposals.count(BrainProposal::conflict)
    val active = revisions.count { it.reversedAt == null }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
        item { BrainReviewHeader(proposals) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(section == 0, { section = 0 }, label = { Text("Propostas · ${proposals.size}") })
                FilterChip(section == 1, { section = 1 }, label = { Text("Divergências · $conflicts") })
                FilterChip(section == 2, { section = 2 }, label = { Text("Versões · ${revisions.size}") })
            }
        }
        analysis?.let { state -> item { BrainAnalysisProgress(state) } }
        if (section == 2) {
            if (revisions.isEmpty()) item {
                BrainEmptyState("Nenhuma versão ainda", "As propostas aprovadas aparecem aqui, com a possibilidade de desfazer.")
            }
            items(revisions.asReversed(), key = { it.proposal.id }) { revision ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.width(18.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.padding(top = 22.dp).size(10.dp).clip(CircleShape)
                            .background(if (revision.reversedAt == null) ActivityMint else scheme.outline))
                        Box(Modifier.width(1.dp).weight(1f).background(scheme.outlineVariant))
                    }
                    Box(Modifier.weight(1f).padding(bottom = 6.dp)) {
                        ReviewCard(revision.proposal, graph, openNode) {
                            Text(DateFormat.getDateTimeInstance().format(Date(revision.appliedAt)),
                                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                            if (revision.reversedAt == null) TextButton(enabled = !busy, onClick = { revert(revision.proposal.id) }) {
                                Text("Desfazer")
                            }
                            else Text("Alteração desfeita", style = MaterialTheme.typography.labelMedium, color = scheme.secondary)
                        }
                    }
                }
            }
        } else {
            val visible = if (section == 1) proposals.filter(BrainProposal::conflict) else proposals
            if (visible.isEmpty()) item {
                BrainEmptyState(
                    if (section == 1) "Nenhuma divergência" else "Nada aguardando revisão",
                    if (section == 1) "Quando a Helena encontrar informações que contradizem a memória, elas aparecem aqui."
                    else "Importe um Markdown, analise um original ou peça para a Helena memorizar no chat."
                )
            }
            items(visible, key = BrainProposal::id) { proposal ->
                ReviewCard(proposal, graph, openNode) {
                    Button(enabled = !busy, onClick = { approve(proposal.id) }) { Text("Aprovar") }
                    TextButton(enabled = !busy, onClick = { discard(proposal.id) }) { Text("Descartar") }
                }
            }
        }
        if (active > 0 && section == 2) item {
            Text("$active alterações ativas no grafo.", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BrainReviewHeader(proposals: List<BrainProposal>) {
    val scheme = MaterialTheme.colorScheme
    val counts = proposals.groupingBy(::brainChangeOf).eachCount()
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Revisão da memória", style = MaterialTheme.typography.titleLarge.copy(fontFamily = BrainSerif))
            Text("Nada entra no grafo até você aprovar cada proposta. Cada aprovação fica registrada e pode ser desfeita.",
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (counts.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BrainChange.entries.forEach { change ->
                    val count = counts[change] ?: 0
                    if (count > 0) Text("${change.title} $count", style = MaterialTheme.typography.labelSmall,
                        color = change.color, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun ReviewCard(proposal: BrainProposal, graph: BrainGraph, openNode: (String) -> Unit, actions: @Composable RowScope.() -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val names = remember(graph) { graph.nodes.associateBy(BrainNode::id) }
    val doc = graph.documents.find { "Markdown ${it.nodeId}" == proposal.source }
    val change = brainChangeOf(proposal)
    Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainer,
        border = BorderStroke(1.dp, change.color.copy(alpha = .4f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BrainChangeTag(change)
            Text(proposal.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (proposal.reason.isNotBlank()) Text(proposal.reason, style = MaterialTheme.typography.labelMedium,
                color = if (proposal.conflict) scheme.error else scheme.onSurfaceVariant)
            BrainComparison(proposal, change, names)
            SourceQuote(proposal, change, doc, openNode)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

@Composable
private fun BrainComparison(proposal: BrainProposal, change: BrainChange, names: Map<String, BrainNode>) {
    val scheme = MaterialTheme.colorScheme
    var expanded by rememberSaveable(proposal.id) { mutableStateOf(false) }
    when (change) {
        BrainChange.CONFLICT -> {
            val before = proposal.from
            val after = proposal.to
            if (before != null && after != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BrainVersionBox("Registrado", before.body, scheme.surfaceVariant.copy(alpha = .6f), scheme.onSurfaceVariant,
                        expanded, Modifier.weight(1f))
                    BrainVersionBox("Proposto", after.body, change.color.copy(alpha = .14f), change.color,
                        expanded, Modifier.weight(1f))
                }
                if (after.body.length > 140) TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Recolher" else "Comparar tudo")
                }
            }
        }
        BrainChange.REMOVAL -> proposal.from?.let { before ->
            BrainVersionBox("Será removido", before.body, change.color.copy(alpha = .12f), change.color, expanded, Modifier.fillMaxWidth())
        }
        BrainChange.LINK -> proposal.relation?.let { relation ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val from = names[relation.from]
                val to = names[relation.to]
                BrainNodeChip(from?.title ?: "Origem removida", from?.kind, Modifier.weight(1f))
                Text("→ ${relation.label} →", style = MaterialTheme.typography.labelSmall, color = change.color, maxLines = 1)
                BrainNodeChip(to?.title ?: "Destino removido", to?.kind, Modifier.weight(1f))
            }
        }
        BrainChange.CHANGE, BrainChange.ADDITION -> proposal.to?.let { added ->
            val body = added.body.ifBlank { "Sem texto complementar." }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BrainKindPill(added.kind)
                Text(body, style = MaterialTheme.typography.bodySmall, maxLines = if (expanded) Int.MAX_VALUE else 4,
                    overflow = TextOverflow.Ellipsis)
                if (body.length > 220) TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) "Recolher" else "Ver tudo") }
            }
        }
    }
}

@Composable
private fun BrainVersionBox(label: String, text: String, background: androidx.compose.ui.graphics.Color,
    tone: androidx.compose.ui.graphics.Color, expanded: Boolean, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(background).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = tone)
        SelectionContainer {
            Text(text.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall,
                maxLines = if (expanded) Int.MAX_VALUE else 4, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BrainNodeChip(title: String, kind: BrainKind?, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(14.dp), color = scheme.surfaceVariant.copy(alpha = .6f), modifier = modifier) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (kind != null) BrainKindPill(kind)
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SourceQuote(proposal: BrainProposal, change: BrainChange, doc: BrainDocument?, openNode: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(change.color))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Fonte", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            SelectionContainer {
                Text("“${proposal.quote}”", style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
            if (doc != null) TextButton(onClick = { openNode(doc.nodeId) }) { Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            else Text(proposal.source, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}
