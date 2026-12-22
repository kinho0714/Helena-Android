package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.NoteAdd
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 0.8.4 · Workspace do projeto (tela real da aba Projetos; ProjectWorkspace em LaCremeScreens.kt não é chamado).
// Início do projeto: retomar, próxima ação, o que aguarda você e arquivos recentes. As seções abrem em tela própria
// com Voltar (gesto ou botão) para o início. Ações secundárias ficam no menu de três pontos, uma vez só.

private val DeskSections = listOf("Visão geral", "Conversas", "Arquivos", "Memórias", "Tarefas", "Resultados", "Vínculos", "Skills")

@Composable
private fun DeskLine(title:String,detail:String,enabled:Boolean=true,action:()->Unit) {
    LaCremeRow(title, detail.ifBlank { null }, enabled = enabled, onClick = action)
}

@Composable
internal fun ProjectDesk(chat:HelenaChat,pickProject:()->Unit,openBackup:()->Unit,backupEnabled:Boolean,
    openNode:(String)->Unit,openTask:(String?)->Unit,showChat:()->Unit,
    pickSkill:()->Unit={},exportSkill:(SkillDefinition)->Unit={}) {
    val scope=rememberCoroutineScope()
    val current=chat.project
    val store=chat.brainStore
    val free=!chat.importing && !chat.busy && !chat.routing
    var action by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable {mutableStateOf(false)}
    var graph by remember(current){ mutableStateOf<BrainGraph?>(null) }
    var links by remember(current){mutableStateOf(SpaceLinks())}
    var error by remember(current){mutableStateOf<String?>(null)}
    var saving by remember{mutableStateOf(false)}
    var reload by remember{mutableIntStateOf(0)}
    val ok=free && !saving
    var filter by rememberSaveable(current?.id){mutableStateOf("")}
    val c=MaterialTheme.colorScheme
    LaunchedEffect(current,reload){
        if(current!=null)try {
            error=null
            val data=withContext(Dispatchers.IO){store.load() to store.links(current.id)}
            links=data.second
            graph=data.first
        }catch(e:Exception){error=e.message ?: "Falha ao abrir o espaço"}
    }
    fun save(next:SpaceLinks) {
        if(current==null || saving)return
        saving=true
        scope.launch {
            try {
                withContext(Dispatchers.IO){store.updateSpace(current.id,next)}
                links=next; error=null
            }catch(e:Exception){error=e.message ?: "Falha ao salvar"}
            finally{saving=false}
        }
    }
    fun edit(existing:Boolean){editing=existing; action=if(existing)"Editar visão geral" else "Criar projeto"}
    if(action.isNotEmpty()) {
        var name by rememberSaveable{mutableStateOf("")}
        var summary by rememberSaveable{mutableStateOf(if(editing)links.summary else "")}
        var next by rememberSaveable{mutableStateOf(if(editing)links.next else "")}
        var issue by remember{mutableStateOf<String?>(null)}
        AlertDialog(onDismissRequest={if(!saving)action=""},title={Text(action)},text={
            Column(Modifier.verticalScroll(rememberScrollState()).imePadding(),verticalArrangement=Arrangement.spacedBy(8.dp)){
                if(!editing)OutlinedTextField(name,{name=it.take(96)},singleLine=true,label={Text("Nome único")})
                OutlinedTextField(summary,{summary=it.take(900)},label={Text("Resumo local")},maxLines=5)
                OutlinedTextField(next,{next=it.take(320)},label={Text("Próxima ação")},maxLines=3)
                issue?.let{Text(it,color=c.error)}
            }
        },confirmButton={TextButton(enabled=ok && (editing || name.isNotBlank()),onClick={
            if(containsCredential(summary+" "+next)){issue="Remova credenciais.";return@TextButton}
            if(editing){save(links.copy(summary=summary,next=next));action=""}
            else {
                saving=true
                scope.launch {
                    try{chat.createSpace(name,summary,next);action=""}
                    catch(e:Exception){issue=e.message ?: "Não foi possível criar"}
                    finally{saving=false}
                }
            }
        }){Text("Salvar")}},dismissButton={TextButton(enabled=!saving,onClick={action=""}){Text("Voltar")}})
    }
    val listState=rememberLazyListState()
    val scoped=remember(graph,links,current){graph?.forSpace(current?.id,links)}
    val linked=scoped?.nodes.orEmpty().filter{it.id!=current?.id?.let(::brainProjectId)}
    val tasks=tasksInSpace(chat.orchestrator.tasks,current?.id)
    var tab by rememberSaveable(current?.id){mutableIntStateOf(0)}
    // 0.7.6 · Skills: biblioteca, alcance por projeto e execuções. Diálogos ficam aqui; o estado vive no ViewModel.
    val skills=chat.skills
    LaunchedEffect(Unit){skills.load()}
    // 0.8.0 · A sincronização com as tarefas fica só no coletor do SkillRunner (antes rodava aqui também, em dobro).
    var skillEditing by remember{mutableStateOf<String?>(null)}
    var reviewing by remember{mutableStateOf<SkillDefinition?>(null)}
    var running by remember{mutableStateOf<Pair<SkillDefinition,SkillRun?>?>(null)}
    var detail by remember{mutableStateOf<SkillDefinition?>(null)}
    skills.pendingImport?.let{(file,text)->SkillImportDialog(text,file,skills){skills.pendingImport=null}}
    skillEditing?.let{text->SkillEditorDialog(text,{skillEditing=null}){edited->skillEditing=null;skills.pendingImport="SKILL.md" to edited}}
    if(current!=null)reviewing?.let{skill->SkillActivationDialog(skill,current.title,{reviewing=null}){skills.setActive(current.id,skill,true);reviewing=null}}
    if(current!=null)running?.let{(skill,run)->SkillRunDialog(skills,skill,current,SkillOrigin.WORKSPACE,run){running=null}}
    if(current!=null)detail?.let{skill->SkillDetailDialog(skill,skills,current,ok,close={detail=null},run={running=skill to null},
        review={reviewing=skill},edit={skillEditing=renderSkillMarkdown(skill)},export={exportSkill(skill)})}
    fun openRun(item:SkillRun){val found=skills.library.find(item.skillId); if(found!=null)running=found to item else skills.message="A skill ${item.skillName} não está mais na biblioteca."}
    // 0.8.0 · Retomada pelo ID vinda de Hoje ou de uma fonte do chat.
    LaunchedEffect(skills.focus,skills.loaded,current?.id){
        val id=skills.focus ?: return@LaunchedEffect
        if(!skills.loaded)return@LaunchedEffect
        skills.focus=null
        val item=skills.runs.firstOrNull{it.id==id}
        if(item==null || item.projectId!=current?.id)skills.message="Essa execução de skill não existe mais neste espaço."
        else { tab=7; openRun(item) }
    }
    // 0.7.7 · Terminal do espaço ativo. Ocupa a área do Workspace; voltar (gesto ou botão) retorna à lista.
    val terminal=chat.terminal
    if(terminal.visible){
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
            TerminalScreen(chat,close={terminal.visible=false},openNode=openNode,openTask={openTask(it)})
        }
        return
    }
    // 0.7.8 · Fluxos do espaço ativo. Mesmo padrão do Terminal: ocupa a área do Workspace e volta por gesto ou botão.
    val workflows=chat.workflows
    LaunchedEffect(Unit){workflows.openTask={openTask(it)}; workflows.load()}
    if(workflows.visible){
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
            WorkflowsScreen(chat,close={workflows.close()},openTask={openTask(it)},showChat=showChat)
        }
        return
    }
    // 0.7.9 · Central de integrações do espaço ativo (mesmo padrão de Terminal e Fluxos).
    val integrations=chat.integrations
    if(integrations.visible){
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()){
            IntegrationsScreen(chat,close={integrations.visible=false})
        }
        return
    }
    LaunchedEffect(current,tab){listState.scrollToItem(0)}
    // Seção aberta: Voltar retorna ao início do projeto (antes de sair do Workspace).
    BackHandler(enabled=current!=null && tab!=0){tab=0;filter=""}
    val manageMenu=buildList{
        add(V84MenuItem("Novo projeto",ok){edit(false)})
        add(V84MenuItem("Importar .md",ok,run=pickProject))
        if(current!=null)add(V84MenuItem("Editar visão geral",ok){edit(true)})
        add(V84MenuItem("Backup e restauração",backupEnabled,run=openBackup))
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        if(current!=null && tab!=0) V84TopBar(DeskSections[tab],current.title,back={tab=0;filter=""},backLabel="Voltar ao projeto")
        else DeskHeader(chat,current,ok,manageMenu,showChat)
        if(saving || (current!=null && graph==null && error==null))LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal=18.dp))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal=16.dp),
            state=listState,contentPadding=PaddingValues(top=4.dp,bottom=20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            error?.let{ item{ LaCremeNotice(it, tone=c.error, action="Recarregar", onAction={reload++}) } }
            if(current==null){
                projectListItems(chat,ok,showChat,newProject={edit(false)},pickProject=pickProject)
            }else if(graph!=null)when(tab){
                0->overviewItems(chat,current,links,linked,tasks,ok,showChat=showChat,openNode=openNode,openTask=openTask,
                    editOverview={edit(true)},go={tab=it})
                1->{
                    item{LaCremePrimaryAction("Nova conversa",{chat.newThread();showChat()},enabled=ok)}
                    item{LaCremeGroup{
                        chat.threads.forEachIndexed{i,t->
                            if(i>0)LaCremeDivider()
                            LaCremeRow(t.title,if(t.archived)"Arquivada" else if(t.id==chat.activeThread)"Conversa atual" else null,
                                icon=Icons.AutoMirrored.Outlined.Chat,enabled=ok,onClick={chat.selectThread(t.id);showChat()})
                        }
                    }}
                }
                2,3,6->{
                    val choices=if(tab==6)graph!!.nodes.filter{it.id!=brainProjectId(current.id) && it.origin!=BrainOrigin.SECTION} else linked.filter{(it.kind==BrainKind.DOCUMENT)==(tab==2)}
                    item{LaCremeSearchField(filter,{filter=it},"Pesquisar título ou origem")}
                    if(tab==6)item{Text("Vincule ou desvincule registros deste projeto. Os originais nunca são apagados.",
                        style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant,modifier=Modifier.padding(horizontal=4.dp))}
                    val rows=choices.filter{normalizedLabel(filter) in normalizedLabel(it.title+" "+it.source)}
                    if(rows.isEmpty())item{LaCremeEmpty(if(tab==2)"Nenhum arquivo" else if(tab==3)"Nenhuma memória" else "Nada encontrado",
                        if(filter.isNotBlank())"Nada corresponde à busca." else "Use Vínculos para relacionar fontes a este projeto.",
                        action=if(tab!=6 && filter.isBlank())"Abrir Vínculos" else null,onAction={tab=6})}
                    items(rows,key={it.id}){n->
                        val bound=n in linked
                        Surface(shape=RoundedCornerShape(16.dp),color=c.surfaceContainer,modifier=Modifier.fillMaxWidth()){
                            LaCremeRow(n.title,n.kind.title+" · "+readableSource(graph!!,n),
                                icon=if(n.kind==BrainKind.DOCUMENT)Icons.Outlined.Description else Icons.Outlined.Lightbulb,
                                enabled=ok,onClick={openNode(n.id)},
                                end=if(tab==6)({TextButton(enabled=ok,onClick={save(links.change(n.id,!bound))}){Text(if(bound)"Desvincular" else "Vincular")}}) else null)
                        }
                    }
                }
                7->skillItems(skills,current,ok,chat.orchestrator.tasks,query=filter,onQuery={filter=it},create={skillEditing=SkillTemplate},import=pickSkill,
                    open={detail=it},review={reviewing=it},run={running=it to null},
                    openRun=::openRun,openTask={openTask(it)})
                else->{
                    item{LaCremePrimaryAction("Delegar tarefa",{openTask(null)},enabled=ok)}
                    val rows=tasks.filter{t->tab==4 || t.stages.any{it.text!=null || it.artifact!=null}}
                    if(rows.isEmpty())item{LaCremeEmpty(if(tab==4)"Nenhuma tarefa neste projeto" else "Nenhum resultado registrado",
                        if(tab==4)"Delegue um pedido à equipe; você aprova cada etapa antes de qualquer envio." else "Resultados aparecem aqui quando uma etapa é concluída.")}
                    else item{V84Section(if(tab==4)"Tarefas" else "Resultados das tarefas",rows.size)}
                    items(rows,key={it.id}){t->
                        Surface(shape=RoundedCornerShape(16.dp),color=c.surfaceContainer,modifier=Modifier.fillMaxWidth()){
                            LaCremeRow(t.request.replace(Regex("\\s+")," ").take(140),
                                (if(tab==5)taskResult(t) else null) ?: taskLine(t),
                                trailing=t.state.title,trailingColor=delegationStateColor(t.state,c),enabled=ok,onClick={openTask(t.id)})
                        }
                    }
                    // Execuções de skills: o mesmo registro aparece aqui, no chat e em Skills (sem cópia divergente).
                    val skillRows=skills.runsFor(current.id).filter{r->r.taskId==null && (tab==4 || skillRunResult(r,chat.orchestrator.tasks)!=null)}
                    if(skillRows.isNotEmpty())item{V84Section("Skills",skillRows.size)}
                    items(skillRows,key={"skill-run-"+it.id}){r->
                        Surface(shape=RoundedCornerShape(16.dp),color=c.surfaceContainer,modifier=Modifier.fillMaxWidth()){
                            LaCremeRow(r.skillName,r.executor.title+(if(tab==5)" · "+skillRunResult(r,chat.orchestrator.tasks).orEmpty().take(150) else ""),
                                trailing=r.state.title,trailingColor=skillRunColor(r.state),onClick={openRun(r)})
                        }
                    }
                    // 0.7.8 · Execuções de fluxos: resultado final e acesso às etapas intermediárias (mesmo registro de Fluxos).
                    val flowRows=workflows.runsFor(current.id).filter{tab==4 || it.result!=null}
                    if(flowRows.isNotEmpty())item{V84Section("Fluxos",flowRows.size)}
                    items(flowRows,key={"flow-run-"+it.id}){r->
                        Surface(shape=RoundedCornerShape(16.dp),color=c.surfaceContainer,modifier=Modifier.fillMaxWidth()){
                            LaCremeRow(r.name,r.progress+" etapas"+(if(tab==5)" · "+r.result.orEmpty().take(150) else ""),
                                trailing=r.state.title,onClick={workflows.open(WorkflowScreen.Run(r.id))})
                        }
                    }
                }
            }
        }
    }
}

/** Cabeçalho do início: projeto ativo com troca rápida, Continuar conversa e o menu de gestão. */
@Composable
private fun DeskHeader(chat:HelenaChat,current:ProjectDocument?,ok:Boolean,menu:List<V84MenuItem>,showChat:()->Unit) {
    val c=MaterialTheme.colorScheme
    var switching by remember{mutableStateOf(false)}
    Column(Modifier.fillMaxWidth().padding(start=20.dp,end=12.dp,top=10.dp,bottom=4.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if(current==null)"Workspace" else "Projeto ativo",style=MaterialTheme.typography.labelLarge,color=c.primary)
                Text(current?.title ?: "Seus projetos",style=MaterialTheme.typography.headlineSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
            }
            if(current!=null) Box {
                LaCremeRoundButton(Icons.Outlined.SwapHoriz,"Trocar projeto",enabled=ok){switching=true}
                DropdownMenu(switching,{switching=false}){
                    DropdownMenuItem(text={Text("Conversa geral")},onClick={switching=false;chat.selectProject(null);showChat()})
                    chat.projects.filter{it.id!=current.id}.forEach{p->DropdownMenuItem(text={Text(p.title,maxLines=1,overflow=TextOverflow.Ellipsis)},
                        onClick={switching=false;chat.selectProject(p)})}
                }
            }
            Spacer(Modifier.width(8.dp))
            V84Menu(menu,"Gerenciar projetos")
        }
    }
}

/** Sem projeto: lista dos espaços e a conversa geral; vazio com as duas formas de começar. */
private fun LazyListScope.projectListItems(chat:HelenaChat,ok:Boolean,showChat:()->Unit,newProject:()->Unit,pickProject:()->Unit) {
    if(chat.projects.isEmpty()){
        item{LaCremeEmpty("Nenhum projeto ainda","Crie um projeto ou importe um Markdown. Cada projeto tem conversas, arquivos, tarefas e integrações próprias.",
            icon=Icons.Outlined.FolderOpen,action="Criar projeto",onAction=newProject)}
        item{TextButton(enabled=ok,onClick=pickProject,modifier=Modifier.fillMaxWidth()){Text("Importar .md")}}
    }
    item{
        LaCremeGroup{
            LaCremeRow("Conversa geral","Sem projeto: a Helena não usa dados de nenhum espaço",icon=Icons.AutoMirrored.Outlined.Chat,onClick=showChat)
            chat.projects.forEach{p->
                LaCremeDivider()
                LaCremeRow(p.title,"Abrir projeto",icon=Icons.Outlined.FolderOpen,accent=brainIdentityColor(p.id),enabled=ok,onClick={chat.selectProject(p)})
            }
        }
    }
}

/** Início do projeto: retomar, próxima ação, o que aguarda você, arquivos recentes e as seções. Sem painel de contadores. */
private fun LazyListScope.overviewItems(chat:HelenaChat,current:ProjectDocument,links:SpaceLinks,linked:List<BrainNode>,
    tasks:List<DelegationTask>,ok:Boolean,showChat:()->Unit,openNode:(String)->Unit,openTask:(String?)->Unit,editOverview:()->Unit,go:(Int)->Unit) {
    val skills=chat.skills
    val workflows=chat.workflows
    val integrations=chat.integrations
    item{
        if(links.summary.isNotBlank())Text(links.summary,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines=4,overflow=TextOverflow.Ellipsis,modifier=Modifier.padding(horizontal=4.dp,vertical=4.dp))
        ResumeCard(chat.threadTitle.ifBlank{"Conversa nova"},workspaceNextAction(links,tasks),ok,showChat,editOverview)
    }
    // O que aguarda você, de todas as origens do projeto, numa lista só.
    val waitingTasks=tasks.filter{taskBucket(it)==V84TaskBucket.ACTION}
    val waitingRuns=workflows.runsFor(current.id).filter{it.state in setOf(WorkflowRunState.APPROVAL,WorkflowRunState.CHECK)}
    val waitingSkills=skills.runsFor(current.id).filter{it.state==SkillRunState.PREPARED || it.state==SkillRunState.WAITING || it.state==SkillRunState.FAILED}
    val proposals=integrations.bridge.pending(current.id).size
    if(waitingTasks.isNotEmpty() || waitingRuns.isNotEmpty() || waitingSkills.isNotEmpty() || proposals>0){
        item{V84Section("Aguardando você",waitingTasks.size+waitingRuns.size+waitingSkills.size+proposals,ActivityAmber)}
        // 0.8.6 · Cada linha diz o estado em palavras (revisão, falha, aguardando) além da cor e do ícone do tom.
        item{LaCremeGroup{
            var first=true
            waitingTasks.take(3).forEach{t-> if(!first)LaCremeDivider(); first=false
                val tone=visual086Tone(t.state)
                LaCremeRow(t.request.replace(Regex("\\s+")," ").take(100),"${t.state.title} · ${taskLine(t)}",icon=tone.icon,accent=tone.color,onClick={openTask(t.id)})}
            if(waitingTasks.size>3){ LaCremeDivider()
                LaCremeRow("Ver todas as tarefas",plural(waitingTasks.size-3,"outra espera você","outras esperam você"),icon=Icons.Outlined.TaskAlt,onClick={go(4)})}
            waitingRuns.take(3).forEach{r-> if(!first)LaCremeDivider(); first=false
                val tone=visual086Tone(r.state)
                LaCremeRow(r.name,"Fluxo · "+r.state.title+" · "+r.progress+" etapas",icon=tone.icon,accent=tone.color,
                    onClick={workflows.open(WorkflowScreen.Run(r.id))})}
            waitingSkills.take(3).forEach{r-> if(!first)LaCremeDivider(); first=false
                val failed=r.state==SkillRunState.FAILED
                val tone=if(failed)Visual086Tone.FAILED else Visual086Tone.REVIEW
                LaCremeRow("Skill · ${r.skillName}",r.state.title,icon=tone.icon,accent=tone.color,onClick={go(7)})}
            if(proposals>0){ if(!first)LaCremeDivider(); first=false
                LaCremeRow(if(proposals==1)"1 proposta da CLI" else "$proposals propostas da CLI","Revise em Integrações",icon=Icons.Outlined.Hub,
                    accent=ActivityAmber,onClick={integrations.visible=true})}
        }}
    }
    val recent=recentDocuments(linked)
    item{V84Section("Arquivos recentes")}
    item{
        if(recent.isEmpty())LaCremeGroup{LaCremeRow("Nenhum arquivo neste projeto","Relacione documentos em Vínculos",icon=Icons.Outlined.Description,onClick={go(6)})}
        else LaCremeGroup{
            recent.forEachIndexed{i,n-> if(i>0)LaCremeDivider()
                LaCremeRow(n.title,n.source.takeIf{it.isNotBlank()}?.take(80),icon=Icons.Outlined.Description,onClick={openNode(n.id)})}
            LaCremeDivider()
            LaCremeRow("Todos os arquivos",null,icon=Icons.Outlined.FolderOpen,trailing="${linked.count{it.kind==BrainKind.DOCUMENT}}",onClick={go(2)})
        }
    }
    item{V84Section("Neste projeto")}
    item{LaCremeGroup{
        LaCremeRow("Conversas",chat.threadTitle.ifBlank{null},icon=Icons.AutoMirrored.Outlined.Chat,trailing="${chat.threads.size}",onClick={go(1)})
        LaCremeDivider()
        LaCremeRow("Memórias","Registros do grafo ligados ao projeto",icon=Icons.Outlined.Lightbulb,trailing="${linked.count{it.kind!=BrainKind.DOCUMENT}}",onClick={go(3)})
        LaCremeDivider()
        LaCremeRow("Tarefas","Planos, etapas e intervenções",icon=Icons.Outlined.TaskAlt,trailing="${tasks.size}",onClick={go(4)})
        LaCremeDivider()
        LaCremeRow("Resultados","Entregas registradas",icon=Icons.Outlined.Inventory2,onClick={go(5)})
        LaCremeDivider()
        val open=skills.runsFor(current.id).count{it.state.open}
        LaCremeRow("Skills",if(open>0)(if(open==1)"1 execução em aberto" else "$open execuções em aberto") else "Procedimentos com prévia",
            icon=Icons.Outlined.AutoAwesome,trailing="${skills.active(current.id).size} ativas",onClick={go(7)})
        LaCremeDivider()
        val waiting=workflows.runsFor(current.id).firstOrNull{it.state.open}
        LaCremeRow("Fluxos",waiting?.let{"${it.name} · ${it.state.title}"} ?: "Sequências de skills com aprovação",icon=Icons.Outlined.AccountTree,
            onClick={ if(waiting!=null)workflows.open(WorkflowScreen.Run(waiting.id)) else workflows.open() })
        LaCremeDivider()
        LaCremeRow("Vínculos","Relacionar ou ocultar registros sem apagar originais",icon=Icons.Outlined.Link,onClick={go(6)})
    }}
    item{V84Section("Ferramentas")}
    item{LaCremeGroup{
        val profile=chat.codex.state.chosenProfile(current.id)
        val ch=chat.codex.channel(current.id,profile)
        val codexServers=chat.codex.state.channels.mapNotNull{it.serverId}.toSet()
        val servers=integrations.state.servers.count{it.activeIn(current.id)&&it.id !in codexServers}
        val nick=chat.codex.state.profile(profile)?.nickname?:"Conta principal"
        val codexLine=codexSummary(chat.codex.link(profile),ch,chat.codex.authorized(current.id,profile),nick).title
        LaCremeRow("Integrações","Codex: ${codexLine.replaceFirstChar{it.lowercase()}}"+(if(servers>0) " · "+plural(servers,"servidor MCP","servidores MCP") else ""),
            icon=Icons.Outlined.Hub,onClick={integrations.visible=true})
        LaCremeDivider()
        LaCremeRow("Terminal","Comandos internos deste projeto, com autorização e prévia",icon=Icons.Outlined.Terminal,onClick={chat.terminal.visible=true})
    }}
}

/** Retomar: conversa atual em destaque e a próxima ação logo abaixo (0.8.6: no mesmo destaque roxo de Hoje). */
@Composable
private fun ResumeCard(thread:String,next:String?,ok:Boolean,showChat:()->Unit,editOverview:()->Unit) {
    val c=MaterialTheme.colorScheme
    Visual086Hero(Modifier.padding(top=4.dp)) {
        Visual086Eyebrow("Retomar")
        Text(thread,style=MaterialTheme.typography.headlineSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
        Button(enabled=ok,onClick=showChat,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp),shape=RoundedCornerShape(50)){
            Text("Continuar conversa")
            Spacer(Modifier.width(8.dp))
            Icon(Icons.AutoMirrored.Outlined.ArrowForward,null,Modifier.size(18.dp))
        }
        HorizontalDivider(color=Lavender.copy(alpha=.18f))
        Row(verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){
                Text("Próxima ação",style=MaterialTheme.typography.labelMedium,color=Creme)
                Text(next ?: "Nenhuma definida",style=MaterialTheme.typography.bodyMedium,
                    color=if(next==null)c.onSurfaceVariant else c.onSurface,fontWeight=if(next==null)FontWeight.Normal else FontWeight.Medium)
            }
            TextButton(enabled=ok,onClick=editOverview,modifier=Modifier.heightIn(min=48.dp)){Text(if(next==null)"Definir" else "Editar")}
        }
    }
}
