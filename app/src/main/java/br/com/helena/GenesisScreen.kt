package br.com.helena

import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Restore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun GenesisScreen(store:GenesisStore, close:()->Unit) {
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    val colors=MaterialTheme.colorScheme
    var slots by remember { mutableStateOf(genesisSpecs.associateWith(store::slot)) }
    var selected by remember { mutableStateOf<GenesisSpec?>(null) }
    var version by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<Pair<GenesisSlot,Boolean>?>(null) }
    var export by remember { mutableStateOf<ByteArray?>(null) }
    fun operate(block:()->String) {
        if(busy) return
        busy=true
        scope.launch {
            try {
                message=withContext(Dispatchers.IO) { block() }
                slots=withContext(Dispatchers.IO) { genesisSpecs.associateWith(store::slot) }
            } catch (e:CancellationException) { throw e }
            catch (_:Exception) { message="Não foi possível concluir. Confira o formato Genesis, os hashes, o tamanho e a ausência de credenciais." }
            finally { busy=false }
        }
    }
    fun receive(read:()->ByteArray) {
        selected=null
        operate {
            val texts=GenesisArchive.read(read())
            val added=store.stage(texts)
            "Novas revisões para conferir: $added · Já existentes: ${texts.size-added}. Nenhuma ativação automática."
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) receive { checkNotNull(ctx.contentResolver.openInputStream(uri)).use { readBrainBytes(it,400000) } }
    }
    val output=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val data=export
        export=null
        if(uri!=null && data!=null) operate {
            checkNotNull(ctx.contentResolver.openOutputStream(uri,"wt")).use { it.write(data) }
            "Arquivo exportado. Guarde esta cópia em local privado."
        }
    }
    fun back() {
        if(!busy) {
            if(selected==null) close() else { selected=null; message="" }
        }
    }
    WorkspaceOverlay(::back) {
        val s=selected
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=::back) { Text("‹ Voltar") }
                Text("Helena Genesis",style=MaterialTheme.typography.titleMedium)
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            key(s,version) {
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
                    verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    if(message.isNotEmpty()) Text(message,color=colors.primary)
                    if(s==null) {
                        // 0.8.1 · Título humano, resumo curto; Importar e Restaurar o pacote incluído separados.
                        LaCremePageTitle("Identidade e trabalho", "${slots.values.count { it.active }} de 12 módulos ativos" +
                            slots.values.count { it.revisions.lastIndex>it.approved }.let { if (it > 0) " · " + plural(it, "com versão nova para revisar", "com versões novas para revisar") else "" })
                        Text("Escolha o que a Helena pode usar. As permissões do aplicativo continuam valendo.",style=MaterialTheme.typography.bodyMedium,
                            color=colors.onSurfaceVariant)
                        LaCremeGroup {
                            LaCremeRow("Importar módulos", "ZIP ou Markdown deste aparelho; cada módulo pede aprovação",
                                androidx.compose.material.icons.Icons.Outlined.FileOpen, enabled=!busy, onClick={ picker.launch(arrayOf("*/*")) })
                            LaCremeDivider()
                            LaCremeRow("Restaurar Genesis 1.0", "Carrega o pacote que vem com o aplicativo, para revisar",
                                androidx.compose.material.icons.Icons.Outlined.Restore, enabled=!busy,
                                onClick={ receive { ctx.assets.open("Helena_Genesis_v1.0.zip").use { it.readBytes() } } })
                        }
                        TextButton(onClick={ preview=!preview }) { Text(if (preview) "Ocultar prévia do contexto" else "Ver o que a Helena recebe") }
                        if(preview) {
                            var task by remember { mutableStateOf("chat") }
                            var local by remember { mutableStateOf(true) }
                            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                listOf("chat","memory","planning","delegation","execution").zip(listOf("Chat","Memória","Plano","Equipe","Execução")).forEach { (value,label) ->
                                    FilterChip(task==value,{ task=value },{ Text(label) })
                                }
                            }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Switch(local,{local=it}); Text(if(local) "  Local" else "  API")
                            }
                            Text("Prévia sem envio · Última montagem real: ${store.last.ifBlank { "nenhuma nesta sessão" }}")
                            Text(runCatching { store.context(task,"",local,true) }.getOrElse { it.message.orEmpty() }.ifBlank { "Sem módulos para este contexto." },
                                style=MaterialTheme.typography.bodySmall)
                        }
                        LaCremeGroupHeader("Módulos")
                        LaCremeGroup {
                            genesisSpecs.forEachIndexed { i,spec ->
                                val state=slots.getValue(spec)
                                if (i > 0) LaCremeDivider(inset = false)
                                LaCremeRow(spec.name, when {
                                        state.revisions.isEmpty() -> "Não importado"
                                        state.approved<0 -> "Aguardando sua aprovação"
                                        state.active -> "Ativo" + if(state.remote) " · no aparelho e nas APIs" else " · só no aparelho"
                                        else -> "Desativado"
                                    } + if(state.approved>=0 && state.revisions.lastIndex>state.approved) " · versão nova para revisar" else "",
                                    trailing = if (state.active) "r${state.approved+1}" else null,
                                    trailingColor = colors.primary, enabled=!busy, onClick={
                                        if(state.revisions.isNotEmpty()) {version=state.revisions.lastIndex; selected=spec;message=""}
                                        else picker.launch(arrayOf("*/*"))
                                    })
                            }
                        }
                        Text("O ZIP inclui o último texto aprovado de cada módulo ou, se ainda não houver aprovação, a última proposta. A importação sempre exige nova aprovação.",style=MaterialTheme.typography.bodySmall)
                        OutlinedButton(enabled=!busy && slots.values.all { it.revisions.isNotEmpty() },onClick={
                            export=GenesisArchive.export(slots.values.map { it.revisions.getOrNull(it.approved) ?: it.revisions.last() })
                            output.launch("Helena_Genesis_personalizado.zip")
                        }) { Text("Exportar os 12 módulos") }
                    } else {
                        val state=slots.getValue(s)
                        val rev=state.revisions[version]
                        var body by remember(rev) { mutableStateOf(rev.body) }
                        var brief by remember(rev) { mutableStateOf(rev.compact) }
                        var cloud by remember(rev) { mutableStateOf(state.remote && state.approved==version) }
                        val dirty=body!=rev.body || brief!=rev.compact
                        Text(s.name,fontFamily=FontFamily.Serif,style=MaterialTheme.typography.headlineMedium)
                        Text("Formato ${rev.version} · Histórico de revisões",color=colors.primary)
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            state.revisions.indices.reversed().forEach { i ->
                                FilterChip(i==version,{version=i},{Text("r${i+1}"+if(i==state.approved) " · aprovada" else "")},enabled=!dirty && !busy)
                            }
                        }
                        if(state.approved>=0 && state.approved!=version) {
                            var show by remember { mutableStateOf(false) }
                            TextButton(onClick={show=!show}) { Text("Comparar com r${state.approved+1}") }
                            if(show) Text(state.revisions[state.approved].body,style=MaterialTheme.typography.bodySmall)
                        }
                        OutlinedTextField(body,{body=it},label={Text("Markdown · APIs autorizadas")},minLines=5,maxLines=13,modifier=Modifier.fillMaxWidth())
                        OutlinedTextField(brief,{brief=it.take(180).replace('\n',' ')},label={Text("Instrução local · ${brief.length}/180")},minLines=2,modifier=Modifier.fillMaxWidth())
                        Text("O modelo local recebe somente a instrução curta. Ao editar o Markdown, ajuste também esse campo.",style=MaterialTheme.typography.bodySmall)
                        if(dirty) Button(enabled=!busy && brief.isNotBlank() && body.isNotBlank(),onClick={
                            val updated=runCatching { rev.edited(body,brief) }.getOrNull()
                            if(updated==null) message="Revise tamanho e credenciais."
                            else {
                                val next=state.stage(updated)
                                if(next==state) message="Esse texto já existe no histórico."
                                else {
                                    selected=null
                                    operate { store.save(mapOf(s to next)); "${s.name} · Nova revisão r${next.revisions.size} pendente de aprovação." }
                                }
                            }
                        }) { Text("Guardar nova revisão") }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Checkbox(cloud,{cloud=it});Text("Permitir envio deste módulo às APIs usadas pela Helena")
                        }
                        Button(enabled=!busy && !dirty && brief.isNotBlank(),onClick={confirm=state to cloud},modifier=Modifier.fillMaxWidth()) {
                            Text(if(version<state.revisions.lastIndex) "Restaurar e ativar esta revisão" else "Aprovar e ativar")
                        }
                        if(state.active) OutlinedButton(enabled=!busy,onClick={
                            operate { store.save(mapOf(s to state.copy(active=false))); "Módulo desativado." }
                        }) { Text("Desativar módulo") }
                        TextButton(enabled=!busy && !dirty,onClick={export=rev.raw.toByteArray();output.launch(s.path.substringAfter('/'))}) { Text("Exportar esta revisão") }
                    }
                }
            }
        }
        confirm?.let { (slot,cloud) ->
            if(s!=null) AlertDialog(onDismissRequest={confirm=null},title={Text("Ativar ${s.name} · r${version+1}?")},
                text={Text(if(cloud) "O texto completo poderá seguir para APIs da Helena. A instrução curta será usada localmente." else "Somente a instrução curta será usada no modelo local. O histórico anterior será preservado.")},
                confirmButton={TextButton(onClick={
                    val next=slot.activate(version,cloud)
                    confirm=null
                    operate { store.save(mapOf(s to next)); "Revisão ativada." }
                }) { Text("Confirmar") }},dismissButton={TextButton(onClick={confirm=null}) { Text("Cancelar") }})
        }
    }
}
