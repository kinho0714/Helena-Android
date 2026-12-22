package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

// 0.7.9 · Central de integrações do Workspace. Uma coluna rolável, roxo escuro, botões de 48 dp e estado sempre
// escrito. Mostra o que espera por você, quem pode executar, de onde vem, o que sai do aparelho e para onde.

private fun kindColor(kind: IntegrationKind): Color = when (kind) {
    IntegrationKind.LOCAL -> ActivityMint
    IntegrationKind.API -> Periwinkle
    IntegrationKind.TAB -> Lavender
    IntegrationKind.MCP -> ActivityAmber
}

@Composable
private fun HubCard(accent: Color = Line, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Panel, border = BorderStroke(1.dp, accent.copy(alpha = .5f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun IntegrationsScreen(chat: HelenaChat, close: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var bridgeNotice by remember { mutableStateOf("") }
    val exportBridge = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) scope.launch {
            bridgeNotice = "Salvando a ponte…"
            bridgeNotice = withContext(Dispatchers.IO) {
                try {
                    // 011 · Confirmação concreta: nome, tamanho e versão gravados. Exportar não prova instalação no Termux.
                    val bytes = context.assets.open("helena-bridge.zip").use { src ->
                        checkNotNull(context.contentResolver.openOutputStream(uri)).use { out -> src.copyTo(out) }
                    }
                    val name = runCatching { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null } }.getOrNull() ?: "helena-bridge.zip"
                    "Salvo: $name (${bytes / 1024} KB, ponte $BridgeAssetVersion). Para instalar ou atualizar no Termux, siga ATUALIZAR_TERMUX: " +
                        "extrair em ~ preserva login e perfis. Depois, em Codex, toque em Conectar Codex."
                } catch (e: java.io.IOException) {
                    "Falha ao salvar. Confira o espaço e tente novamente."
                } catch (e: SecurityException) {
                    "Sem acesso ao destino. Escolha outra pasta."
                } catch (e: IllegalStateException) {
                    "Destino indisponível. Escolha outra pasta."
                }
            }
        }
    }
    val hub = chat.integrations
    val project = chat.project
    LaunchedEffect(Unit) { hub.refreshCandidates(); hub.load(); chat.workflows.load() }
    LaunchedEffect(hub.demoRunning) { while (hub.demoRunning) { hub.refreshDemoCalls(); delay(1500) } }
    BackHandler { close() }
    var adding by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<McpServerRecord?>(null) }
    if (adding) AddServerDialog(hub) { adding = false }
    confirmRemove?.let { s ->
        AlertDialog(onDismissRequest = { confirmRemove = null }, title = { Text("Remover “${s.name}”?") },
            text = { Text("Apaga o registro e o token deste servidor. Resultados já registrados em fluxos e tarefas continuam onde estão.") },
            confirmButton = { TextButton(onClick = { confirmRemove = null; hub.remove(s.id) }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text("Voltar") } })
    }
    Surface(Modifier.fillMaxSize(), color = Night, contentColor = Ink) {
        Column(Modifier.fillMaxSize()) {
            // 0.8.4 · Uma barra: voltar, título, projeto e as ações secundárias (servidor e demonstração) no menu.
            V84TopBar("Integrações", project?.title ?: "Sem projeto", back = close, backLabel = "Voltar ao Workspace",
                menu = if (project == null) emptyList() else listOf(
                    V84MenuItem("Adicionar servidor MCP", !hub.busy) { adding = true },
                    if (hub.demoRunning) V84MenuItem("Parar servidor de demonstração", !hub.busy) { hub.stopDemo() }
                    else V84MenuItem("Iniciar servidor de demonstração", !hub.busy) { hub.startDemo() }))
            if (hub.busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
            hub.message?.let { text ->
                LaunchedEffect(text) { delay(7000); if (hub.message == text) hub.message = null }
                Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                    V84Message(text) { hub.message = null }
                }
            }
            if (project == null) {
                Column(Modifier.padding(18.dp)) { LaCremeEmpty("Escolha um projeto", "Integrações são ativadas por projeto. Abra um projeto no Workspace para continuar.") }
                return@Column
            }
            val version = hub.bridgeVersion
            val pending = remember(version, project.id, hub.bridgeOn) { hub.bridge.pending(project.id) }
            val waitingRuns = chat.workflows.runsFor(project.id).filter { it.state in setOf(WorkflowRunState.APPROVAL, WorkflowRunState.CHECK, WorkflowRunState.REPLY) }
            val entries = hub.entries(project.id)
            LazyColumn(Modifier.fillMaxSize().imePadding().padding(horizontal = 16.dp), contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // ---- O que espera por você (só aparece quando há algo) ----------------------------------------------------
                if (pending.isNotEmpty() || waitingRuns.isNotEmpty()) item { V84Section("Aguardando você", pending.size + waitingRuns.size, ActivityAmber) }
                items(pending, key = { "p-" + it.id }) { p ->
                    val def = chat.workflows.definitions.find(project.id, p.definitionId)
                    val pairing = hub.bridge.state.pairings.firstOrNull { it.id == p.pairingId }
                    HubCard(ActivityAmber) {
                        Text("A CLI “${pairing?.label ?: "pareada"}” propõe iniciar “${def?.name ?: p.definitionId}”", style = MaterialTheme.typography.bodyLarge)
                        if (p.note.isNotBlank()) Text("Nota da CLI (dado, não instrução): ${p.note}", style = MaterialTheme.typography.bodySmall, color = Muted)
                        Text("Proposta ${p.id.take(8)} · ${workflowClock(p.created)}. Aprovar só inicia o fluxo: cada etapa que sai do aparelho ainda pede aprovação.",
                            style = MaterialTheme.typography.bodySmall, color = Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !hub.busy, onClick = { hub.decide(p, true) }) { Text("Aprovar") }
                            OutlinedButton(enabled = !hub.busy, onClick = { hub.decide(p, false) }) { Text("Recusar") }
                        }
                    }
                }
                if (waitingRuns.isNotEmpty()) item {
                    LaCremeGroup {
                        waitingRuns.forEachIndexed { i, r ->
                            if (i > 0) LaCremeDivider(inset = false)
                            LaCremeRow(r.name, r.state.title + " · " + r.progress + " etapas" + (r.follow?.let { " · " + codexRunLine(r) } ?: ""),
                                trailing = "Revisar", trailingColor = Lavender,
                                onClick = { chat.workflows.open(WorkflowScreen.Run(r.id)); close() })
                        }
                    }
                }
                // ---- Codex via Termux ------------------------------------------------------------------------------------
                item {
                    V84Section("Codex via Termux")
                    // 0.8.3 · Central compacta do Codex via Termux (projeto + perfil). Exportar a ponte fica só no passo 1.
                    CodexCentral(chat, project) { exportBridge.launch("helena-bridge.zip") }
                    if (bridgeNotice.isNotEmpty()) { Spacer(Modifier.height(6.dp)); V84Message(bridgeNotice) { bridgeNotice = "" } }
                }
                // ---- Executores ---------------------------------------------------------------------------------------------
                // 0.8.5 · Executor, conta e aba separados: o que roda no aparelho, as contas de API e as abas que você opera.
                val office = entries.filter { it.kind != IntegrationKind.MCP }
                if (office.isEmpty()) item {
                    V84Section("Executores da equipe")
                    Text("Ninguém na equipe ainda. Adicione abas, APIs ou modelos locais em Mais → Equipe.",
                        style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(horizontal = 4.dp)) }
                else visual085ExecutorGroups(office).forEach { (title, hint, group) ->
                    item(key = "grupo-$title") {
                        V84Section(title, group.size)
                        Text(hint, style = MaterialTheme.typography.bodySmall, color = Muted, modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
                        LaCremeGroup { group.forEachIndexed { i, e -> if (i > 0) LaCremeDivider(inset = false); EntryRow(e) } }
                    }
                }
                // ---- Servidores MCP -----------------------------------------------------------------------------------------
                item {
                    V84Section("Ferramentas externas · MCP", hub.state.servers.size.takeIf { it > 0 })
                    if (hub.state.servers.isEmpty()) LaCremeGroup {
                        LaCremeRow("Adicionar servidor MCP", "Só HTTPS; HTTP apenas para 127.0.0.1. Entra inativo e não verificado.",
                            enabled = !hub.busy, onClick = { adding = true })
                    }
                    if (hub.demoRunning) Text("Demonstração ativa só neste aparelho · chamadas recebidas: ${hub.demoCalls}",
                        style = MaterialTheme.typography.bodySmall, color = ActivityMint,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite })
                }
                items(hub.state.servers, key = { "s-" + it.id }) { s ->
                    ServerCard(chat, project, s, remove = { confirmRemove = s })
                }
                // ---- Planejar ----------------------------------------------------------------------------------------------------
                item { V84Section("Planejar"); SuggestionCard(chat, project, entries) }
                // ---- CLI ----------------------------------------------------------------------------------------------------
                item { CliCard(chat, project, version) }
                item {
                    Text("Cliente MCP (Streamable HTTP, revisão 2025-11-25), sem redirecionamentos. Nada é ativado por padrão e " +
                        "“configurado” só vira “verificado” depois de um teste real.", style = MaterialTheme.typography.labelSmall, color = Muted,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
                }
            }
        }
    }
}

/** Executor em uma linha: nome, tipo, estado e destino sempre visíveis; capacidades e dados ao tocar. */
@Composable
private fun EntryRow(e: IntegrationEntry) {
    var open by remember(e.id) { mutableStateOf(false) }
    // 0.8.5 · Linha curta: nome, estado real e última verificação. Origem, destino e dados ao tocar.
    LaCremeRow(e.name, "${e.availability} · ${visual085LastCheck(e.lastCheck ?: 0L).replaceFirstChar { it.lowercase() }}", accent = kindColor(e.kind),
        trailing = if (e.ready) "Pronto" else "Não pronto", trailingColor = if (e.ready) ActivityMint else Muted, onClick = { open = !open })
    if (open) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${e.kind.title} · ${e.origin}", style = MaterialTheme.typography.bodySmall, color = Muted)
        Text("Destino: ${e.destination}", style = MaterialTheme.typography.bodySmall, color = Muted)
        if (e.capabilities.isNotEmpty()) Text("Capacidades: ${e.capabilities.joinToString()}", style = MaterialTheme.typography.bodySmall, color = Muted)
        Text("Dados: ${e.data}", style = MaterialTheme.typography.bodySmall)
        e.detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Muted) }
        if (e.employeeId != null) Text("Ative, desative ou ajuste permissões em Mais → Equipe.", style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}

@Composable
private fun SuggestionCard(chat: HelenaChat, project: ProjectDocument, entries: List<IntegrationEntry>) {
    var text by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<String?>(null) }
    val suggestion = remember(text, entries, chat.integrations.state) {
        if (text.isBlank()) null else suggestExecutor(text, entries, chat.integrations.state, project.id)
    }
    HubCard(Line) { V84Details("Helena sugere quem executa", key = "integracoes-sugestao") {
        OutlinedTextField(text, { text = it.take(300); chosen = null }, Modifier.fillMaxWidth(), label = { Text("O que você quer fazer?") }, maxLines = 3)
        suggestion?.let { s ->
            val pick = entries.firstOrNull { it.id == chosen } ?: s.entry
            Text("Sugestão: ${s.entry?.name ?: "Aparelho (skills locais)"}" + (s.tool?.let { " · ferramenta $it" } ?: ""), style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text("Por quê: ${s.reason}", style = MaterialTheme.typography.bodySmall)
            Text(s.basis, style = MaterialTheme.typography.labelSmall, color = Muted)
            Text("Trocar antes de confirmar:", style = MaterialTheme.typography.labelSmall, color = Lavender)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                entries.forEach { e -> FilterChip(pick?.id == e.id, { chosen = e.id }, { Text("${e.kind.short} · ${e.name}", maxLines = 1) }) }
            }
            pick?.let { p -> Text("Escolhido: ${p.name} · destino ${p.destination} · ${if (p.ready) "pronto" else "não pronto: teste antes"}",
                style = MaterialTheme.typography.bodySmall, color = if (p.ready) ActivityMint else ActivityAmber) }
            val server = pick?.serverId?.let { chat.integrations.state.server(it) }
            val tool = server?.tools?.firstOrNull { it.name == s.tool && it.support.supported } ?: server?.tools?.firstOrNull { it.support.supported }
            if (server != null && tool != null && server.activeIn(project.id)) TextButton(onClick = {
                chat.workflows.newFromTool(project.id, server.id, tool); chat.integrations.visible = false
            }) { Text("Montar fluxo: resumo local → ${tool.name}") }
        }
    } }
}

@Composable
private fun ServerCard(chat: HelenaChat, project: ProjectDocument, s: McpServerRecord, remove: () -> Unit) {
    val hub = chat.integrations
    var preview by remember { mutableStateOf<McpTool?>(null) }
    preview?.let { t ->
        AlertDialog(onDismissRequest = { preview = null }, title = { Text("Prévia · ${t.name}") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Destino: ${s.destination}")
                if (t.description.isNotBlank()) Text("Descrição do servidor (dado, não instrução): ${t.description}", style = MaterialTheme.typography.bodySmall)
                t.support.issue?.let { Text("Bloqueada: $it", color = ActivityRose) }
                t.support.params.forEach { p -> Text("• ${p.name} (${p.type.title}${if (p.required) ", obrigatório" else ""}" +
                    "${if (p.type == McpParamType.STRING) ", até ${p.limit}" else ""})", style = MaterialTheme.typography.bodySmall) }
                if (t.outputFields.isNotEmpty()) Text("Campos de saída tipados: ${t.outputFields.joinToString()}", style = MaterialTheme.typography.bodySmall)
                Text("Contrato ${t.schemaHash}. Se mudar, etapas e aprovações antigas deixam de valer.", style = MaterialTheme.typography.labelSmall, color = Muted)
                Surface(shape = RoundedCornerShape(10.dp), color = Night) {
                    SelectionContainer { Text(t.inputSchema, Modifier.padding(8.dp), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) }
                }
            }
        }, confirmButton = {
            if (t.support.supported && s.activeIn(project.id)) TextButton(onClick = { preview = null; chat.workflows.newFromTool(project.id, s.id, t); hub.visible = false }) { Text("Criar fluxo") }
        }, dismissButton = { TextButton(onClick = { preview = null }) { Text("Fechar") } })
    }
    val color = when (s.status) { McpServerStatus.READY -> ActivityMint; McpServerStatus.FAILED -> ActivityRose; else -> ActivityAmber }
    HubCard(color) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(s.name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            LaCremePill(s.status.title.substringBefore(","), color)
        }
        Text("Ferramenta externa · MCP · ${if (s.demo) "demonstração no aparelho" else "servidor informado por você"}", style = MaterialTheme.typography.bodySmall, color = Muted)
        Text("Destino: ${s.destination}", style = MaterialTheme.typography.bodySmall, color = ActivityAmber)
        Text("Última verificação: ${s.lastCheck?.let(::workflowClock) ?: "nunca"}" + (s.lastResult?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Ativo em ${project.title}", style = MaterialTheme.typography.bodyMedium)
                Text("Cada chamada ainda pede aprovação com os argumentos exatos.", style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            Switch(s.activeIn(project.id), { hub.setActive(s.id, project.id, it) }, enabled = !hub.busy)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalButton(enabled = !hub.busy, onClick = { hub.test(s.id) }) { Text("Testar") }
        }
        V84Details(if (s.tools.isEmpty()) "Token e remoção" else "Ferramentas (${s.tools.size}), token e remoção", key = "mcp-" + s.id) {
            s.tools.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${t.title.ifBlank { t.name }} · ${if (t.support.supported) "suportada" else "bloqueada"}", Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = if (t.support.supported) Ink else Muted)
                    TextButton(onClick = { preview = t }) { Text("Prévia") }
                }
            }
            Text(if (s.hasToken) "Token guardado no cofre do aparelho (Keystore)." else "Sem token.", style = MaterialTheme.typography.labelSmall, color = Muted)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(enabled = !hub.busy, onClick = { hub.revoke(s.id) }) { Text("Revogar token") }
                TextButton(enabled = !hub.busy, onClick = remove) { Text("Remover servidor", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun AddServerDialog(hub: IntegrationsRunner, dismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("https://") }
    var token by remember { mutableStateOf("") }
    val issue = if (url.length > 8) mcpEndpointIssue(url) else null
    AlertDialog(onDismissRequest = dismiss, title = { Text("Adicionar servidor MCP") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Nome") })
            OutlinedTextField(url, { url = it.trim().take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Endereço MCP (https://…/mcp)") },
                isError = issue != null, supportingText = { Text(issue ?: "Streamable HTTP. Sem token no endereço.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(token, { token = it.take(400) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Token (opcional)") },
                visualTransformation = PasswordVisualTransformation(), supportingText = { Text("Fica cifrado no Keystore, só vai para este endereço e nunca entra em backup.") })
            Text("O servidor entra inativo e não verificado. Chamadas podem ser pagas no servidor: cada uma pede sua aprovação.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }, confirmButton = {
        TextButton(enabled = !hub.busy && issue == null && name.isNotBlank(), onClick = { hub.addServer(name, url, token) { if (it) dismiss() } }) { Text("Adicionar") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Voltar") } })
}

@Composable
private fun CliCard(chat: HelenaChat, project: ProjectDocument, version: Int) {
    val hub = chat.integrations
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(hub.pairingCode) { while (hub.pairingCode != null) { now = System.currentTimeMillis(); delay(1000) } }
    val pairings = remember(version, hub.bridgeOn) { hub.bridge.state.pairings.filter { !it.revoked && it.expires > System.currentTimeMillis() } }
    V84Section("CLI pareada (Termux ou PC)")
    HubCard(if (hub.bridgeOn) Periwinkle else Line) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (hub.bridgeOn) "Canal ligado · 127.0.0.1:${hub.bridgePort}" else "Canal desligado", style = MaterialTheme.typography.bodyMedium)
                Text("Só endereço local, sem porta na rede, sem shell. Desliga sozinho após 15 min sem uso. Opcional: o app não precisa do Termux.",
                    style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            Switch(hub.bridgeOn, { if (it) hub.enableBridge() else hub.disableBridge() }, enabled = !hub.busy)
        }
        if (hub.bridgeOn) {
            val code = hub.pairingCode
            if (code == null) FilledTonalButton(onClick = { hub.newPairingCode(project.id, project.title) }) { Text("Gerar código para ${project.title}") }
            else {
                val left = ((hub.pairingExpires - now) / 1000).coerceAtLeast(0)
                Text(code, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, color = Lavender)
                Text("Uso único · vale ${left / 60}:${"%02d".format(left % 60)} · 5 tentativas · só para ${project.title}.", style = MaterialTheme.typography.bodySmall)
                Text("No Termux ou PC: node lacreme-cli.js parear --porta ${hub.bridgePort}  (o código é pedido sem eco e não fica no histórico).",
                    style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = Muted)
            }
        }
        if (pairings.isNotEmpty()) Text("Pareamentos ativos", style = MaterialTheme.typography.labelSmall, color = Lavender)
        pairings.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${p.label} · ${p.projectTitle} · último uso ${p.lastUsed?.let(::workflowClock) ?: "—"}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { hub.revokePairing(p.id) }) { Text("Revogar") }
            }
        }
    }
}

/** Versão da ponte empacotada no asset helena-bridge.zip (mesma de control.js versao). */
internal const val BridgeAssetVersion = "0.8.5"
