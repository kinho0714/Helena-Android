package br.com.helena

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import java.text.DateFormat
import java.util.Date

@Composable
internal fun BrainMore(label: String, enabled: Boolean = true, action: () -> Unit) {
    IconButton(enabled = enabled, onClick = action) { Icon(Icons.Outlined.MoreVert, label) }
}

@Composable
internal fun BrainNodeActions(graph: BrainGraph, node: BrainNode, spaceProtected: Set<String>, busy: Boolean, close: () -> Unit,
    hide: () -> Unit, trash: () -> Unit, origin: (() -> Unit)?, select: (() -> Unit)?, activate: (() -> Unit)? = null) {
    val reason = graph.removalReason(node, spaceProtected)
    AlertDialog(onDismissRequest = close, title = { Text(node.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            TextButton(enabled = !busy, onClick = { close(); hide() }) {
                Text(if (node.id in graph.hiddenNodes) "Mostrar no grafo" else "Ocultar do grafo")
            }
            Text("Só altera a visualização. O conteúdo permanece na memória e na busca.",
                style = MaterialTheme.typography.bodySmall)
            // 0.8.4.1 · Exclusão lógica: vale também para itens de projeto (origem protegida), sem apagar nada.
            if (activate != null) {
                val inactive = node.id in graph.inactiveNodes
                TextButton(enabled = !busy, onClick = { close(); activate() }) {
                    Text(if (inactive) "Voltar à memória ativa" else "Tirar da memória ativa")
                }
                Text(if (inactive) "Volta a valer para a Helena: busca, memória e contexto."
                    else "A Helena deixa de usar o item em buscas, memória e contexto. Fica na Biblioteca e a origem não é apagada.",
                    style = MaterialTheme.typography.bodySmall)
            }
            TextButton(enabled = !busy && reason == null, onClick = { close(); trash() }) { Text("Enviar à lixeira") }
            if (reason != null) Text(reason, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text("Recuperável até a exclusão definitiva; relações e seções acompanham o item.",
                style = MaterialTheme.typography.bodySmall)
            if (origin != null) TextButton(onClick = { close(); origin() }) { Text("Abrir origem") }
            else Text("Origem: ${readableSource(graph, node)}", style = MaterialTheme.typography.bodySmall)
            if (select != null) TextButton(onClick = { close(); select() }) { Text("Selecionar na biblioteca") }
        } }, confirmButton = { TextButton(onClick = close) { Text("Fechar") } })
}

@Composable
internal fun BrainTrashConfirmation(graph: BrainGraph, ids: Set<String>, spaceProtected: Set<String>, busy: Boolean, close: () -> Unit,
    deactivate: ((Set<String>) -> Unit)? = null, manageProjects: (() -> Unit)? = null, confirm: (Set<String>) -> Unit) {
    val impact = graph.removalImpact(ids, spaceProtected)
    // 0.8.5 · Três situações claras: tudo elegível, nada elegível (uma frase + ação reversível) e seleção mista
    // (contagens e duas ações separadas). Nada aqui apaga original; a lixeira e a inativação são reversíveis.
    val protectedActive = impact.blocked.keys.filterNot { it in graph.inactiveNodes }.toSet()
    val alreadyInactive = impact.blocked.size - protectedActive.size
    val title = when {
        impact.eligible.isEmpty() -> "Nada aqui vai à lixeira"
        impact.blocked.isEmpty() -> "Enviar à lixeira?"
        else -> "Seleção mista"
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) },
        text = { Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (impact.eligible.isEmpty()) Text("Estes itens pertencem a projetos ou arquivos originais, que ficam protegidos.")
            else Text(removalSummary(impact.eligible.size, impact.dependents, impact.relations))
            if (impact.eligible.isNotEmpty() && impact.blocked.isNotEmpty()) FlowRow085(
                plural(impact.eligible.size, "vai à lixeira", "vão à lixeira"), plural(impact.blocked.size, "protegido", "protegidos"))
            if (impact.eligible.isNotEmpty()) {
                Text("Lixeira", style = MaterialTheme.typography.labelLarge, color = Lavender)
                Text(visual085Titles(graph, impact.eligible), style = MaterialTheme.typography.bodySmall)
                Text("Saem da busca e da memória. Restaure quando quiser pela Lixeira.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (impact.blocked.isNotEmpty()) {
                Text("Protegidos", style = MaterialTheme.typography.labelLarge, color = Creme)
                impact.blocked.entries.groupBy({ it.value }, { it.key }).forEach { (reason, blockedIds) ->
                    Text(plural(blockedIds.size, "item", "itens") + " · $reason", style = MaterialTheme.typography.bodySmall)
                    Text(visual085Titles(graph, blockedIds.toSet()), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (alreadyInactive > 0) Text(plural(alreadyInactive, "já está", "já estão") + " fora da memória ativa.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (deactivate != null && protectedActive.isNotEmpty()) {
                    OutlinedButton(enabled = !busy, onClick = { deactivate(protectedActive) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text("Tirar " + plural(protectedActive.size, "protegido", "protegidos") + " da memória ativa") }
                    Text("A Helena deixa de usá-los em buscas e respostas; continuam na Biblioteca. Desfaça pelo menu do item.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // 0.8.6 PRE R4 · No teste físico, tirar 12 protegidos da memória ativa não removia os projetos da lista.
                if (manageProjects != null && r4BlockedHasProjects(graph, impact.blocked.keys)) {
                    Text("Tirar da memória ativa não remove projetos da lista de projetos.", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = manageProjects, modifier = Modifier.heightIn(min = 48.dp)) { Text("Gerenciar projetos") }
                }
            }
        } }, confirmButton = {
            if (impact.eligible.isNotEmpty()) Button(enabled = !busy, onClick = { confirm(impact.eligible) }) {
                Text("Mover " + plural(impact.eligible.size, "item", "itens") + " à lixeira") }
        }, dismissButton = { TextButton(onClick = close) { Text(if (impact.eligible.isEmpty()) "Fechar" else "Cancelar") } })
}

/** Até 6 títulos e “e mais N”. */
internal fun visual085Titles(graph: BrainGraph, ids: Set<String>): String {
    val names = ids.map { id -> graph.nodes.find { it.id == id }?.title ?: "Item" }
    return names.take(6).joinToString(" · ") + if (names.size > 6) " · e mais ${names.size - 6}" else ""
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRow085(vararg labels: String) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, l -> LaCremePill(l, if (i == 0) Lavender else Creme) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrainTrashPage(graph: BrainGraph, busy: Boolean, restore: (Set<String>) -> Unit,
    purge: (Set<String>) -> Unit, modifier: Modifier = Modifier) {
    var marked by remember { mutableStateOf(emptySet<String>()) }
    val available = graph.trash.map { it.id }.toSet()
    val chosen = marked intersect available
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Lixeira · ${graph.trash.size}", style = MaterialTheme.typography.titleLarge)
        Text("Itens fora da memória ativa. Não há limpeza automática.", style = MaterialTheme.typography.bodySmall)
        if (available.isEmpty()) {
            BrainEmptyState("Lixeira vazia", "Conhecimentos enviados à lixeira aparecerão aqui.")
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { marked = if (chosen == available) emptySet() else available }) {
                    Text(if (chosen == available) "Limpar seleção" else "Selecionar todos")
                }
                Spacer(Modifier.weight(1f))
                Text(if (chosen.isEmpty()) "Nenhum selecionado" else plural(chosen.size, "selecionado", "selecionados"), style = MaterialTheme.typography.labelMedium)
            }
            // 0.8.5 · Restaurar é a ação principal; excluir definitivamente fica separado e pede confirmação própria.
            if (chosen.isNotEmpty()) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(enabled = !busy, onClick = { restore(chosen) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Restaurar " + plural(chosen.size, "item", "itens")) }
                Spacer(Modifier.weight(1f))
                TextButton(enabled = !busy, onClick = { purge(chosen) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Excluir de vez", color = MaterialTheme.colorScheme.error) }
            }
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(graph.trash.sortedByDescending { it.deletedAt }, key = { it.id }) { entry ->
                    var menu by remember(entry.id) { mutableStateOf(false) }
                    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(entry.id in chosen, { checked -> marked = if (checked) marked + entry.id else marked - entry.id })
                                Column(Modifier.weight(1f).combinedClickable(onClick = { menu = true }, onLongClick = { menu = true })) {
                                    Text(entry.root.title, style = MaterialTheme.typography.titleSmall)
                                    Text("${entry.root.kind.title} · ${entry.root.origin.title}", style = MaterialTheme.typography.bodySmall)
                                    Text("Na lixeira desde " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(entry.deletedAt)) + " · " +
                                        listOfNotNull(plural(entry.nodes.size - 1, "seção", "seções"), plural(entry.edges.size, "vínculo", "vínculos"),
                                            entry.lostLinks.takeIf { it > 0 }?.let { plural(it, "vínculo perdido", "vínculos perdidos") }).joinToString(" · "),
                                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text("Origem: ${entry.documents.firstOrNull()?.name ?: entry.root.source}",
                                        style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Box {
                                    BrainMore("Ações de ${entry.root.title}", !busy) { menu = true }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        DropdownMenuItem(text = { Text("Restaurar") }, onClick = { menu = false; restore(setOf(entry.id)) }, enabled = !busy)
                                        DropdownMenuItem(text = { Text("Excluir definitivamente") }, onClick = { menu = false; purge(setOf(entry.id)) }, enabled = !busy)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Algum protegido é um projeto ou vem do ProjectStore: a ação certa para tirá-lo da lista é Gerenciar projetos. */
internal fun r4BlockedHasProjects(graph: BrainGraph, blocked: Set<String>): Boolean =
    graph.nodes.any { it.id in blocked && (it.kind == BrainKind.PROJECT || it.origin == BrainOrigin.PROJECT_STORE) }
