package br.com.helena

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
    openNode: (String) -> Unit, analysis: BrainAnalysisState?, batch:(Set<String>,Boolean)->Unit, revise:(BrainProposal)->Unit,
    status: R4ReviewStatus = r4ReviewStatus(proposals.size, analysis, running = false),
    statusCard: (@Composable (R4ReviewStatus) -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    var section by rememberSaveable { mutableIntStateOf(0) }
    val conflicts = proposals.count(BrainProposal::conflict)
    var filter by remember {mutableStateOf("")}
    var folded by remember {mutableStateOf(emptySet<String>())}
    val batches=proposals.map { it.analyzer.substringBefore(" · ").takeIf{a->a.matches(Regex("[a-f0-9]{10}-[A-Z_]+"))} ?: "Outros" }.distinct()
    var batchName by rememberSaveable {mutableStateOf("")}
    val visible = proposals.filter { p ->
        val batchKey=p.analyzer.substringBefore(" · ").takeIf{a->a in batches} ?: "Outros"
        (batchName=="" || batchName==batchKey) && (section!=1 || p.conflict) && (filter.isBlank() ||
        brainSearchText(filter) in brainSearchText(listOf(p.title,p.topic,p.quote,p.analyzer,p.to?.kind?.title.orEmpty(),p.source,
            graph.nodes.find{it.id==p.targetId}?.title.orEmpty()).joinToString(" "))) }
    var picked by remember(proposals,section,filter,batchName){mutableStateOf(emptySet<String>())}
    var decision by remember(proposals,section){mutableStateOf<Boolean?>(null)}
    var editing by remember(proposals){mutableStateOf<BrainProposal?>(null)}
    editing?.let { p -> EditSuggestion(p,graph,{editing=null}) { revise(it); editing=null } }
    decision?.let { yes ->
        AlertDialog(onDismissRequest={decision=null},title={Text(if(yes) "Aprovar seleção?" else "Rejeitar seleção?")},
            text={Text("${picked.size} propostas, incluindo ${visible.count{it.id in picked && it.conflict}} divergências. "+
                if(yes) "Os vínculos indicados também serão aplicados. ${visible.count { it.id in picked && it.removes }} exclusão(ões) irão para a lixeira." else "O documento original permanece na biblioteca.")},
            confirmButton={TextButton(enabled=!busy,onClick={ batch(picked,yes); decision=null }){Text("Confirmar")}},
            dismissButton={TextButton(onClick={decision=null}){Text("Voltar")}})
    }
    val active = revisions.count { it.reversedAt == null }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
        // 0.8.6 PRE R4 · "Tudo revisado" só quando o estado único diz isso (sem análise em curso, falha ou parte pendente).
        // Andamento, falha, interrupção e parcial aparecem num só cartão, coerente com as contagens.
        val allReviewed = status.phase == R4ReviewPhase.ALL_REVIEWED && proposals.isEmpty()
        if (allReviewed && section != 2) item {
            LaCremeEmpty(status.title, status.detail,
                action = if (revisions.isNotEmpty()) "Ver versões aplicadas · ${revisions.size}" else null, onAction = { section = 2 })
        } else {
            if (status.phase != R4ReviewPhase.WAITING_DECISION && status.phase != R4ReviewPhase.ALL_REVIEWED && section != 2) item {
                statusCard?.invoke(status) ?: R4ReviewStatusCard(status, analysis, null, null, null, null)
            }
            if (proposals.isNotEmpty()) item { BrainReviewHeader(proposals) }
            else if (section != 2) item {
                Text("Nenhuma proposta esperando decisão por enquanto.", style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
        if (proposals.isNotEmpty() || section == 2 || (!allReviewed && revisions.isNotEmpty())) item {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(section == 0, { section = 0 }, label = { Text(if (proposals.isEmpty()) "Propostas" else "Propostas · ${proposals.size}") })
                if (conflicts > 0) FilterChip(section == 1, { section = 1 }, label = { Text("Divergências · $conflicts") })
                if (revisions.isNotEmpty()) FilterChip(section == 2, { section = 2 }, label = { Text("Versões · ${revisions.size}") })
            }
        }
        if (section != 2 && batches.size > 1) item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("") + batches).forEach { b -> FilterChip(batchName == b, { batchName = b }, { Text(b.ifEmpty { "Todos os lotes" }) }) }
            }
        }
        // Progresso e partes da análise agora ficam no cartão de estado acima (sem segundo contador de "pendências").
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
                            if (revision.reversedAt == null) {
                                val blocked = !revision.proposal.removes && graph.referencesDiscarded(revision.proposal, graph.discardedIds())
                                if (blocked) Text("Fonte na lixeira ou descartada", style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant)
                                else TextButton(enabled = !busy, onClick = { revert(revision.proposal.id) }) { Text("Desfazer") }
                            }
                            else Text("Alteração desfeita", style = MaterialTheme.typography.labelMedium, color = scheme.secondary)
                        }
                    }
                }
            }
        } else {
            
            if (proposals.size > 3) item { LaCremeSearchField(filter, { filter = it.take(100) }, "Filtrar por projeto, tipo ou texto") }
            if (visible.isEmpty() && proposals.isNotEmpty()) item {
                BrainEmptyState(
                    if (filter.isNotBlank()) "Nenhum resultado" else if (section == 1) "Nenhuma divergência" else "Nada neste lote",
                    if (filter.isNotBlank()) "Nenhuma proposta corresponde a “${filter.trim()}”. A fila continua com ${proposals.size}."
                    else if (section == 1) "Quando a Helena encontrar informações que contradizem a memória, elas aparecem aqui."
                    else "Escolha outro lote ou limpe o filtro."
                )
            }
            if(visible.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
                    TextButton(onClick={picked=if(picked.size==visible.size) emptySet() else visible.map{it.id}.toSet()}){
                        Text(if(picked.size==visible.size) "Desmarcar" else "Selecionar todas")
                    }
                    if(picked.isNotEmpty()) {
                        Button(enabled=!busy,onClick={decision=true}){Text("Aprovar · ${picked.size}")}
                        TextButton(enabled=!busy,onClick={decision=false}){Text("Rejeitar")}
                    }
                }
            }
            visible.groupBy { p ->
                p.analyzer.substringBefore(" · ").ifBlank{"Manual"}+" · "+(graph.nodes.find { it.id==p.targetId }?.title ?: p.topic.ifBlank{"Geral"})+" · "+
                    (p.to?.kind?.title ?: p.from?.kind?.title ?: "Relação")
            }.forEach { (label,group) ->
                val ids=group.map{it.id}.toSet()
                item {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(picked.containsAll(ids),{picked=if(it) picked+ids else picked-ids})
                        TextButton(onClick={folded=if(label in folded)folded-label else folded+label},modifier=Modifier.weight(1f)) {
                            Text((if(label in folded)"▸ " else "▾ ")+label+" · ${ids.size}",color=ActivityLavender)
                        }
                    }
                }
                if(label !in folded)
                items(group, key = BrainProposal::id) { proposal ->
                    ReviewCard(proposal, graph, openNode) {
                        Checkbox(proposal.id in picked,{picked=if(it) picked+proposal.id else picked-proposal.id})
                        Button(enabled = !busy, onClick = { approve(proposal.id) }) { Text("Aprovar") }
                        if(proposal.to!=null || proposal.relation!=null) TextButton(enabled=!busy,onClick={editing=proposal}){Text("Editar")}
                        TextButton(enabled = !busy, onClick = { discard(proposal.id) }) { Text("Rejeitar") }
                    }
                }
            }
        }
        if (active > 0 && section == 2) item {
            Text("$active revisões não desfeitas.", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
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
            if(proposal.topic.isNotBlank() || proposal.analyzer.isNotBlank())
                Text(listOf(proposal.analyzer,proposal.topic).filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.labelSmall)
            proposal.targetId?.let { Text("Vincular a "+(names[it]?.title ?: "destino ausente"),color=ActivityLavender) }
            Text(proposal.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (proposal.reason.isNotBlank()) Text(proposal.reason, style = MaterialTheme.typography.labelMedium,
                color = if (proposal.conflict) scheme.error else scheme.onSurfaceVariant)
            BrainComparison(proposal, change, names)
            SourceQuote(proposal, change, doc, openNode)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment=Alignment.CenterVertically,content=actions)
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
                ChatMarkdown(proposal.quote)
            }
            if (doc != null) TextButton(onClick = { openNode(doc.nodeId) }) { Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            else Text(proposal.source, style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun <T> ChoiceField(label:String,value:T,options:List<T>,name:(T)->String,pick:(T)->Unit) {
    var show by remember {mutableStateOf(false)}
    OutlinedButton(modifier=Modifier.fillMaxWidth(),onClick={show=true},shape=RoundedCornerShape(16.dp)){
        Column(Modifier.fillMaxWidth()) {
            Text(label,style=MaterialTheme.typography.labelSmall)
            Text(name(value),color=MaterialTheme.colorScheme.onSurface)
        }
    }
    if(show) {
        var search by remember {mutableStateOf("")}
        AlertDialog(onDismissRequest={show=false},title={Text(label)},text={
            Column {
                if(options.size>8) OutlinedTextField(search,{search=it},label={Text("Pesquisar")},singleLine=true)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max=340.dp)){
                    items(options.filter{search.isBlank() || normalizedLabel(name(it)).contains(normalizedLabel(search))}) { item ->
                        TextButton(modifier=Modifier.fillMaxWidth(),onClick={pick(item);show=false}) {
                            Text((if(value==item)"✓  " else "")+name(item),Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },confirmButton={TextButton(onClick={show=false}){Text("Voltar")}})
    }
}

@Composable
private fun EditSuggestion(p:BrainProposal,graph:BrainGraph,close:()->Unit,save:(BrainProposal)->Unit) {
    var title by remember {mutableStateOf(p.to?.title ?: p.relation?.label.orEmpty())}
    var body by remember {mutableStateOf(p.to?.body.orEmpty())}
    var kind by remember {mutableStateOf(p.to?.kind ?: BrainKind.KNOWLEDGE)}
    var target by remember {mutableStateOf(p.targetId)}
    var error by remember {mutableStateOf(false)}
    val names=remember(graph){graph.nodes.associateBy{it.id}}
    AlertDialog(onDismissRequest=close,title={Text("Editar sugestão")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Fonte · "+p.quote,style=MaterialTheme.typography.bodySmall)
            OutlinedTextField(title,{title=it.take(140)},label={Text(if(p.to==null)"Relação" else "Título")},singleLine=true)
            if(p.to!=null) {
                OutlinedTextField(body,{body=it.take(BrainBodyLimit)},label={Text("Conteúdo")},maxLines=6)
                ChoiceField("Categoria",kind,BrainKind.entries.filter{it!=BrainKind.DOCUMENT},{it.title}){kind=it}
                ChoiceField<String?>("Vincular a",target,listOf(null)+names.keys.filter{it!=p.to.id},{names[it]?.title ?: "Sem vínculo"}){target=it}
            }
            if(error) Text("Confira o tamanho, o conteúdo e o destino da sugestão.",color=MaterialTheme.colorScheme.error)
        }
    },confirmButton={TextButton(enabled=title.isNotBlank(),onClick={
        runCatching {
            if(p.to!=null) reviseSuggestion(p,title,body,kind,target) else {
                require(!containsCredential(title))
                p.copy(relation=requireNotNull(p.relation).copy(label=title.trim())).checked()
            }
        }.onSuccess(save).onFailure{error=true}
    }){Text("Salvar para revisão")}},dismissButton={TextButton(onClick=close){Text("Cancelar")}})
}
