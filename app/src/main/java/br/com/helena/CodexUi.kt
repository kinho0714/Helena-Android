package br.com.helena

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// 0.8.3 · Frente A · Central compacta do Codex em Integrações e cartões no chat. Mesma identidade visual (Ameixa &
// Creme), botões em FlowRow (fonte grande não corta) e estado sempre escrito. A laCreme é o lugar do uso diário: depois
// da instalação inicial no Termux, conectar, verificar, parar, revogar e pedir trabalhos acontecem aqui.

private fun stateColor(s: CodexChannelState): Color = when (s) {
    CodexChannelState.VERIFIED -> ActivityMint
    CodexChannelState.READY, CodexChannelState.STARTING, CodexChannelState.PAIRING, CodexChannelState.UNKNOWN -> ActivityAmber
    CodexChannelState.ERROR, CodexChannelState.DIVERGENT -> Color(0xFFE7A3B5)
    else -> Muted
}

@Composable
private fun CodexBox(accent: Color = Line, content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = Panel, border = BorderStroke(1.dp, accent.copy(alpha = .5f))) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexCentral(chat: HelenaChat, project: ProjectDocument, export: () -> Unit) {
    val codex = chat.codex
    LaunchedEffect(Unit) { codex.load() }
    val profileId = codex.state.chosenProfile(project.id)
    val profile = codex.state.profile(profileId) ?: CodexProfile(CodexDefaultProfile, "Conta principal")
    val ch = codex.channel(project.id, profileId)
    val link = codex.link(profileId)
    var readiness by remember { mutableStateOf(codex.readiness()) }
    var attempt by remember { mutableStateOf<PermissionAttempt?>(null) }
    var asked by remember { mutableStateOf(0L) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        attempt = PermissionAttempt(granted, System.currentTimeMillis() - asked)
        readiness = codex.readiness()
    }
    // 012 · Ao voltar de Ajustes, a tela relê a permissão (antes só relia após o diálogo).
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(owner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) readiness = codex.readiness() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    var explain by remember { mutableStateOf(false) }
    var pairDialog by remember { mutableStateOf(false) }
    var secretDialog by remember { mutableStateOf(false) }
    var manual by remember { mutableStateOf(false) }
    var profiles by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var confirmRevoke by remember { mutableStateOf(false) }
    LaunchedEffect(codex.busy) { readiness = codex.readiness() }
    val context = androidx.compose.ui.platform.LocalContext.current
    if (explain) AlertDialog(onDismissRequest = { explain = false }, title = { Text("Permitir acionar o Termux?") }, text = {
        Text("Opcional. Com ela, a laCreme pode iniciar o serviço do Codex no Termux por você (só node ~/helena-bridge/control.js com operações fixas). " +
            "Nunca envia seu pedido, tokens ou comandos livres, e só funciona com a laCreme aberta. Sem ela, tudo funciona com o código de pareamento.")
    }, confirmButton = { TextButton(onClick = { explain = false; asked = System.currentTimeMillis(); permission.launch(TermuxPaths.Permission) }) { Text("Conceder") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Agora não") } })
    if (pairDialog) CodexPairDialog(profile, readiness == TermuxReadiness.READY, busy = codex.busy, close = { pairDialog = false },
        viaTermux = { pairDialog = false; codex.pairProfileByTermux(project.id, profileId) }) { code -> pairDialog = false; codex.pairProfile(project.id, profileId, code) }
    if (secretDialog) CodexSecretDialog(close = { secretDialog = false }) { codex.pair(project.id, profileId, it) }
    if (manual) CodexUrlDialog(close = { manual = false }) { codex.connectManual(project.id, profileId, it) }
    var serviceAddress by remember { mutableStateOf(false) }
    if (serviceAddress) CodexUrlDialog(close = { serviceAddress = false }, title = "Endereço do serviço da conta",
        hint = "Use o endereço que “control.js perfil status ${profileId}” mostrou, como http://127.0.0.1:PORTA/. A laCreme confere a prova da chave antes de usar.") {
        codex.setProfileAddress(project.id, profileId, it) }
    if (profiles) CodexProfilesDialog(codex) { profiles = false }
    if (confirmStop) AlertDialog(onDismissRequest = { confirmStop = false }, title = { Text("Parar a ponte deste projeto?") },
        text = { Text("Encerra só a ponte do modo por projeto (0.8.4) no Termux. Tarefas ainda sem resposta não poderão ser consultadas daqui.") },
        confirmButton = { TextButton(onClick = { confirmStop = false; codex.control(project.id, profileId, ControlOp.STOP) }) { Text("Parar") } },
        dismissButton = { TextButton(onClick = { confirmStop = false }) { Text("Voltar") } })
    if (confirmRevoke) AlertDialog(onDismissRequest = { confirmRevoke = false }, title = { Text("Revogar ${profile.nickname} neste aparelho?") },
        text = { Text("Apaga a chave do perfil do cofre e desliga o Codex em todos os projetos que usam esta conta. Tarefas em andamento passam a conferência; " +
            "nada é reenviado. Para configurar de novo, gere outro código no Termux.") },
        confirmButton = { TextButton(onClick = { confirmRevoke = false; codex.revokeProfile(profileId) }) { Text("Revogar") } },
        dismissButton = { TextButton(onClick = { confirmRevoke = false }) { Text("Voltar") } })

    val authorized = codex.authorized(project.id, profileId)
    val summary = codexSummary(link, ch, authorized, profile.nickname)
    val tone = when {
        summary.action == null -> ActivityMint
        summary.action == CodexAction.RECONNECT -> ActivityAmber
        summary.action == CodexAction.PAIR -> Lavender
        else -> Periwinkle
    }
    LaCremeGroup {
        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Codex", style = MaterialTheme.typography.titleMedium)
            V84Status(summary.title, tone, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Text(summary.detail, style = MaterialTheme.typography.bodySmall, color = Muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                codex.state.profiles.forEach { p ->
                    FilterChip(selected = p.id == profileId, onClick = { codex.choose(project.id, p.id) }, enabled = !codex.busy,
                        label = { Text(p.nickname, maxLines = 1) })
                }
                TextButton(onClick = { profiles = true }) { Text("Contas") }
            }
            ch?.note?.takeIf { !ch.usable }?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = ActivityAmber) }
            ch?.status?.takeIf { ch.via == "perfil" || ch.usable }?.let { st ->
                Text("Último estado conhecido · " + codexAccountLine(st), style = MaterialTheme.typography.bodySmall, color = if (st.quota == CodexQuota.LIMIT || st.auth == CodexAuth.NO) ActivityAmber else Ink)
            }
            // 0.8.5 · Última verificação real (do canal ou do serviço da conta); sem registro, diz que nunca foi verificada.
            Text(visual085LastCheck(maxOf(ch?.updated ?: 0L, link?.updated ?: 0L)), style = MaterialTheme.typography.labelMedium, color = Muted)
            // Comandos do Termux ficam em Avançado; aqui só a orientação.
            if (ch?.usable == true) {
                val available = ch.serverId?.let { chat.integrations.state.server(it)?.tool("recuperar") } != null
                Text(if (available) "Recuperação anunciada pela ponte" else "Ponte sem recuperação anunciada",
                    style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            summary.action?.let { action ->
                Button(enabled = !codex.busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                    when (action) {
                        CodexAction.PAIR -> pairDialog = true
                        CodexAction.RECONNECT -> if (readiness == TermuxReadiness.READY) codex.startProfileByTermux(project.id, profileId) else codex.useInProject(project.id, profileId)
                        CodexAction.CONNECT, CodexAction.VERIFY -> codex.useInProject(project.id, profileId)
                    }
                }) { Text(if (codex.busy) "Aguarde…" else if (action == CodexAction.CONNECT) "Usar ${profile.nickname} neste projeto" else action.label) }
            }
        }
    }
    codex.message?.let { Spacer(Modifier.height(6.dp)); Box(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) { V84Message(it) } }
    Spacer(Modifier.height(6.dp))
    // Avisos de envio sempre visíveis, curtos.
    androidx.compose.runtime.key(project.id, profileId) {
        val uiScope = rememberCoroutineScope()
        val active = codex.envioDiretoAtivo(project.id, profileId)
        val ready = codex.disponivel085(project.id, profileId) &&
            (!active || codex.epoch085(project.id, profileId) != null)
        var changing by remember { mutableStateOf(false) }
        Text("${project.title} · ${profile.nickname}", style = MaterialTheme.typography.titleSmall)
        Visual085Envio(active, ready && !changing && !codex.busy) { enable ->
            if (!changing) {
                changing = true
                uiScope.launch {
                    try {
                        val ok = codex.definirEnvioDireto(project.id, profileId, enable)
                        codex.message = when {
                            !ok && !enable -> "Envio bloqueado. Falha ao salvar a revogação. Reiniciar mantém a revisão."
                            !ok -> "Não foi possível autorizar. Confira o canal e aprove primeiro um pedido manual."
                            else -> null
                        }
                    } finally { changing = false }
                }
            }
        }
        if (!ready && !active) Visual085Note("Verifique a ponte 0.8.5 e aprove um pedido manual neste projeto com esta conta. O executor precisa estar restrito e sem limite atingido.")
        else Visual085Note("Só vale nesta sessão do app. Reiniciar o processo restaura a revisão. O pareamento é mantido.")
    }
    val runs = chat.workflows.runsFor(project.id).filter { it.codexStage || (!it.state.open && it.follow != null) }.take(4)
    if (runs.isNotEmpty()) {
        V84Section("Pedidos ao Codex neste projeto", runs.size)
        LaCremeGroup {
            runs.forEachIndexed { i, r ->
                if (i > 0) LaCremeDivider(inset = false)
                LaCremeRow(r.name.removePrefix("Pedido ao Codex · "), codex.recovery[r.id] ?: codexRunLine(r))
                if (r.state == WorkflowRunState.CHECK && r.follow?.profile == profileId)
                    TextButton(enabled = !codex.busy, onClick = { codex.recover(r) }) { Text("Recuperar sem reenviar") }
            }
        }
    }
    V84Details("Avançado", initiallyOpen = false, key = "codex-avancado-${project.id}") {
        val canControl = readiness == TermuxReadiness.READY && !codex.busy
        Text("Ponte no Termux", style = MaterialTheme.typography.labelMedium, color = Lavender)
        val reported = codex.reportedVersion(ch?.instance ?: link?.instance)
        Text("Pacote para exportar · $BridgeAssetVersion\nÚltima versão informada pelo processo · ${reported ?: "não confirmada"}\nConfira a instalação no Termux com control.js versao. Exportar não atualiza o serviço.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = export) { Text("Exportar ponte") }
        }
        Text("Permissão do Termux (opcional)", style = MaterialTheme.typography.labelMedium, color = Lavender)
        val advice = termuxPermissionAdvice(codex.termuxDiagnosis(), attempt)
        Text(advice.text, style = MaterialTheme.typography.bodySmall, color = if (advice.kind == TermuxPermissionKind.GRANTED) ActivityMint else Muted)
        when (advice.kind) {
            TermuxPermissionKind.ASK -> TextButton(onClick = { explain = true }) { Text("Permitir") }
            TermuxPermissionKind.NO_DIALOG, TermuxPermissionKind.DENIED -> TextButton(onClick = {
                runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", context.packageName, null))) }
            }) { Text("Abrir ajustes do app") }
            else -> Unit
        }
        if (link?.paired == true) {
            Text("Serviço do perfil", style = MaterialTheme.typography.labelMedium, color = Lavender)
            CodexCommand("node ~/helena-bridge/control.js perfil start $profileId")
            Text("${link.state.title} · ${link.base?.let(::mcpDestination) ?: "endereço ainda não encontrado"} · instância ${link.instance?.takeLast(8) ?: "—"}",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            ch?.destino?.let { Text("Destino deste projeto: $it", style = MaterialTheme.typography.labelSmall, color = Muted) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (authorized) OutlinedButton(enabled = !codex.busy, onClick = { codex.revokeProject(project.id, profileId) }) { Text("Revogar neste projeto") }
                OutlinedButton(enabled = !codex.busy, onClick = { confirmRevoke = true }) { Text("Revogar conta") }
                TextButton(enabled = !codex.busy, onClick = { serviceAddress = true }) { Text("Informar endereço") }
                TextButton(enabled = !codex.busy, onClick = { pairDialog = true }) { Text("Configurar de novo") }
            }
        }
        Text("Modo por projeto (0.8.4)", style = MaterialTheme.typography.labelMedium, color = Lavender)
        Text("Compatível com a instalação anterior: uma ponte e um segredo por projeto. Prefira o serviço por conta acima.",
            style = MaterialTheme.typography.bodySmall, color = Muted)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = canControl, onClick = { codex.control(project.id, profileId, ControlOp.START) }) { Text("Conectar pelo Termux") }
            TextButton(enabled = !codex.busy, onClick = { manual = true }) { Text("Endereço manual") }
            if (ch?.serverId != null && ch.via != "perfil") TextButton(enabled = !codex.busy, onClick = { secretDialog = true }) { Text(if (ch.paired) "Trocar segredo" else "Parear") }
            if (ch != null && ch.via != "perfil") TextButton(enabled = !codex.busy, onClick = { codex.verify(project.id, profileId) }) { Text("Verificar") }
            if (ch != null && ch.via != "perfil") TextButton(enabled = canControl, onClick = { confirmStop = true }) { Text("Parar") }
            if (ch?.paired == true && ch.via != "perfil") TextButton(enabled = !codex.busy, onClick = { codex.revoke(project.id, profileId) }) { Text("Revogar") }
        }
        codexManualSteps(project.id, profileId).forEachIndexed { i, s ->
            Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall, color = Muted,
                fontFamily = if (s.startsWith("Inicie") || s.startsWith("Para")) FontFamily.Monospace else null)
        }
        Text("O Android pode encerrar o Termux. Depois disso, o serviço precisa ser iniciado de novo no Termux; a laCreme reconecta sozinha e nunca reenvia tarefas.",
            style = MaterialTheme.typography.labelSmall, color = Muted)
    }
}

/** Conta numa frase curta, sem horários técnicos. */
internal fun codexAccountLine(st: CodexStatus): String = buildString {
    append(if (st.auth == CodexAuth.YES) "Conta autenticada" else if (st.auth == CodexAuth.NO) "Login do Codex necessário no Termux" else "Autenticação não informada")
    append(" · ")
    append(when (st.quota) { CodexQuota.AVAILABLE -> "uso disponível"; CodexQuota.LIMIT -> "limite atingido" + (st.resetAt?.let { " até ${it.take(16).replace('T', ' ')} UTC" } ?: ""); CodexQuota.UNKNOWN -> "limite de uso não informado" })
    st.usedPercent?.let { append(" · $it% usado") }
}

/** Comando sem segredo, selecionável e copiável. */
@Composable
internal fun CodexCommand(command: String) {
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    Surface(shape = RoundedCornerShape(12.dp), color = Raised, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SelectionContainer { Text(command, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, color = Ink) }
            TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(command)) }, modifier = Modifier.semantics { contentDescription = "Copiar comando" }) { Text("Copiar comando") }
        }
    }
}

@Composable
private fun CodexPairDialog(profile: CodexProfile, auto: Boolean, busy: Boolean, close: () -> Unit, viaTermux: () -> Unit, submit: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    val valid = parseCodexPairCode(code) != null
    AlertDialog(onDismissRequest = close, title = { Text("Conectar Codex · ${profile.nickname}") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Uma vez por conta. Depois, os projetos que você autorizar usam a mesma conexão, sem voltar ao Termux.", style = MaterialTheme.typography.bodyMedium)
            Text("1. No Termux, rode:", style = MaterialTheme.typography.labelLarge)
            CodexCommand("node ~/helena-bridge/control.js perfil parear ${profile.id}")
            Text("Se der erro, atualize a ponte (Avançado → Exportar ponte e ATUALIZAR_TERMUX). O login do Codex nesse perfil é feito no próprio Termux.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            Text("2. Digite o código que aparecer:", style = MaterialTheme.typography.labelLarge)
            OutlinedTextField(code, { code = it.take(24) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Código de pareamento") },
                placeholder = { Text("41873-ABCDE-FGHJK") }, isError = code.length >= 15 && !valid,
                supportingText = { Text("Vale 5 minutos, uma vez. Não é senha da conta.") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false))
            if (auto) TextButton(enabled = !busy, onClick = viaTermux) { Text("Ou deixe a laCreme pedir o código ao Termux") }
        }
    }, confirmButton = { TextButton(enabled = valid && !busy, onClick = { submit(code) }) { Text("Conectar") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
}

internal fun codexRunLine(r: WorkflowRun): String {
    if (r.state.open && !r.codexStage) return r.state.title.lowercase()
    val f = r.follow ?: return r.state.title.lowercase()
    return when {
        r.needsCodexReview085 -> "aguardando sua aprovação"
        r.state == WorkflowRunState.REPLY -> "aguardando o Codex (${f.last ?: "enviado"}) · ${f.polls} consulta(s) · até ${workflowClock(f.until)}"
        r.state == WorkflowRunState.DONE -> "resposta entregue na conversa"
        r.state == WorkflowRunState.CANCELLED -> "cancelado (envio já feito não é desfeito)"
        r.state == WorkflowRunState.PAUSED && f.last == "limite" -> "limite do perfil: esperando"
        r.state == WorkflowRunState.CHECK -> "conferir: ${r.pause?.take(90) ?: "sem confirmação"}"
        else -> r.state.title.lowercase()
    } + " · tarefa ${f.tarefa.takeLast(8)}"
}

@Composable
private fun CodexSecretDialog(close: () -> Unit, save: (String) -> Unit) {
    var secret by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Pareamento manual") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cole o conteúdo do arquivo privado de pareamento indicado no README da ponte (sem “Bearer”). Desligue antes o histórico da área de " +
                "transferência e do teclado. O segredo fica cifrado no cofre do aparelho e vale até você revogar.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(secret, { secret = it.take(512) }, Modifier.fillMaxWidth(), label = { Text("Segredo do par") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false))
        }
    }, confirmButton = { TextButton(enabled = secret.isNotBlank(), onClick = { save(secret); secret = ""; close() }) { Text("Guardar e verificar") } },
        dismissButton = { TextButton(onClick = { secret = ""; close() }) { Text("Cancelar") } })
}

@Composable
private fun CodexUrlDialog(close: () -> Unit, title: String = "Endereço da ponte (manual)",
    hint: String = "Use o endereço que o control.js mostrou no Termux. Só http://127.0.0.1:PORTA/mcp é aceito.", save: (String) -> Unit) {
    var url by remember { mutableStateOf("http://127.0.0.1:") }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(hint, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(url, { url = it.take(64) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Endereço") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        }
    }, confirmButton = { TextButton(onClick = { save(url.trim()); close() }) { Text("Usar") } }, dismissButton = { TextButton(onClick = close) { Text("Cancelar") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CodexProfilesDialog(codex: CodexRunner, close: () -> Unit) {
    var id by remember { mutableStateOf("") }
    var nick by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Perfis do Codex") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cada perfil é um identificador do Termux com apelido só local. A escolha é sempre manual e as tarefas de um perfil " +
                "nunca passam para outro. Não use e-mail como apelido.", style = MaterialTheme.typography.bodySmall)
            codex.state.profiles.forEach { p ->
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${p.nickname} · ${p.id}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                    if (p.id != CodexDefaultProfile) TextButton(onClick = { codex.removeProfile(p.id) }) { Text("Remover") }
                }
            }
            OutlinedTextField(id, { id = it.take(48) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Identificador (ex.: trabalho)") })
            OutlinedTextField(nick, { nick = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Apelido local") })
        }
    }, confirmButton = { TextButton(enabled = id.isNotBlank(), onClick = { codex.addProfile(id, nick); id = ""; nick = "" }) { Text("Adicionar") } },
        dismissButton = { TextButton(onClick = close) { Text("Fechar") } })
}

// ---- Chat ---------------------------------------------------------------------------------------------------------------

/** Seletor no chat: “Codex · apelido” liga o envio do próximo pedido desta conversa ao Codex (sempre com prévia). */
@Composable
internal fun CodexChatChip(chat: HelenaChat) {
    val project = chat.project ?: return
    val codex = chat.codex
    val armed = codex.armedFor(project.id, chat.activeThread)
    val profileId = armed ?: codex.state.chosenProfile(project.id)
    val ch = codex.channel(project.id, profileId)
    if (armed == null && ch == null) return
    val nick = codex.profileOf(profileId)?.nickname ?: profileId
    AssistChip(onClick = { codex.arm(project.id, chat.activeThread, if (armed == null) profileId else null) },
        // 0.8.5 · Rótulo curto; o estado completo continua na descrição de acessibilidade e em Integrações.
        label = { Text(if (armed != null) "Cancelar destino · Codex · $nick" else "Codex · $nick", style = MaterialTheme.typography.labelMedium, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) },
        leadingIcon = { Box(Modifier.size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(
            if (armed != null) Lavender else stateColor(ch?.state ?: CodexChannelState.UNKNOWN))) },
        modifier = Modifier.padding(horizontal = 16.dp).semantics { contentDescription = if (armed != null) "Próximo pedido ao Codex, conta $nick. Toque para voltar à Helena"
            else "Codex, conta $nick, ${ch?.state?.title?.lowercase()}. Toque para enviar o próximo pedido ao Codex" })
}

/** Cartão no chat para o pedido ao Codex: dados exatos antes de enviar; depois, espera, conferência ou limite. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CodexRunCard(chat: HelenaChat, run: WorkflowRun) {
    val codex = chat.codex
    val scope = rememberCoroutineScope()
    var preview by remember(run.id, run.version) { mutableStateOf<WorkflowToolApproval?>(null) }
    val f = run.follow ?: return
    val index = run.snapshot.steps.indexOfFirst { it.kind == WorkflowStepKind.TOOL }.takeIf { it >= 0 } ?: return
    LaunchedEffect(run.id, run.version) { if (run.needsCodexReview085) preview = chat.workflows.previewTool(run, index) }
    val nick = codex.profileOf(f.profile)?.nickname ?: f.profile
    // 0.8.5 · Cartão de execução sem cara de console: quem executa, em qual conta e projeto, o pedido legível e a ação
    // necessária. Dados exatos do envio (destino, argumentos) continuam disponíveis em “Dados exatos do envio”.
    val request = (run.snapshot.steps[index].inputs["texto"] as? WorkflowValue.Text)?.text
    val tone = when {
        run.needsCodexReview085 -> Lavender
        run.state == WorkflowRunState.CHECK -> ActivityAmber
        run.state == WorkflowRunState.PAUSED -> ActivityAmber
        else -> ActivityMint
    }
    Visual085RunCard(
        executor = "Codex", account = nick, project = run.projectTitle, tone = tone,
        status = visual085RunStatus(run), live = !run.needsCodexReview085
    ) {
        if (run.needsCodexReview085) {
            val p = preview
            request?.let { Visual085Quote(it) }
            if (run.snapshot.steps.size > 1) Text("Depois, ${run.snapshot.steps.drop(1).joinToString { it.label ?: "revisão" }} recebe a resposta como texto.",
                style = MaterialTheme.typography.bodySmall, color = Muted)
            Visual085Note("Envia uma vez e acompanha só esta tarefa por até ${CodexFollowWindow / 60_000} min. Usa a cota da conta $nick.")
            p?.issues?.forEach { Visual085Problem(it) }
            V84Details("Dados exatos do envio", key = "codex-exato-${run.id}") {
                Text("Perfil ${f.profile} · tarefa ${f.tarefa} · ferramenta iniciar", style = MaterialTheme.typography.labelSmall, color = Muted)
                Text("Destino: ${p?.check?.destination ?: "carregando…"}", style = MaterialTheme.typography.labelSmall, color = Muted)
                Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer { Text(p?.argumentsText ?: "Carregando a prévia exata…", style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace) }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = !codex.busy && p?.hash != null, onClick = { p?.hash?.let { codex.approve(run, it) } },
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Aprovar e enviar ao Codex" }) {
                    Text(if (p?.hash == null) "Preparando…" else "Aprovar e enviar") }
                OutlinedButton(enabled = !codex.busy, onClick = { codex.refuse(run) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Recusar") }
            }
        } else {
            codex.recovery[run.id]?.let { Text(it, color = Lavender) }
            if (codex.recovery[run.id] == null) run.pause?.let {
                Text(if ((run.steps.first().failure == "bridge-busy")) "Ponte ocupada. Retomar mantém o ID e pede nova aprovação."
                    else it.replace("A ponte não entrega o resultado a outra sessão.", "Confira se há recibo R3."),
                    style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            V84Details("Detalhes", key = "codex-det-${run.id}") {
                Text(codexRunLine(run), style = MaterialTheme.typography.labelSmall, color = Muted)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (run.state == WorkflowRunState.CHECK) {
                    OutlinedButton(enabled = !codex.busy, onClick = { codex.recover(run) }) { Text("Recuperar sem reenviar") }
                }
                if ((run.steps.first().failure == "bridge-busy") && run.state in setOf(WorkflowRunState.FAILED, WorkflowRunState.CHECK))
                    OutlinedButton(enabled = !codex.busy, onClick = { codex.resumeBusy(run) }) { Text("Ponte ocupada · rever envio") }
                if (run.state == WorkflowRunState.CHECK && f.last in setOf("fila", "executando") && codex.canPoll(run))
                    OutlinedButton(enabled = !codex.busy, onClick = { codex.extend(run) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Consultar de novo") }
                if (run.state == WorkflowRunState.PAUSED && f.last == "limite")
                    OutlinedButton(onClick = { scope.launch { chat.workflows.replyFor(run, "Certo, vou esperar o limite do perfil $nick renovar. Nada foi trocado de conta nem enviado a outro executor.") } },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text("Esperar") }
                TextButton(enabled = !codex.busy, onClick = { chat.workflows.cancelPlan(run) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Cancelar") }
            }
        }
    }
}

/**
 * Entrada do chat para o Codex: “@codex …”, “Codex: …”, “peça ao Codex …” ou o seletor ligado na conversa. Devolve true
 * quando tratou a frase. Nada é enviado aqui: o cartão mostra os dados exatos e espera Aprovar.
 */
internal fun codexFromChat(prompt: String, chat: HelenaChat, scope: kotlinx.coroutines.CoroutineScope): Boolean {
    val text = prompt.trim()
    if (text.isEmpty() || chat.busy || chat.progress != null || chat.routing) return false
    val projectId = chat.project?.id
    // Um atalho do cabeçalho não é o rascunho marcado pelo usuário.
    if (text.startsWith("@codex",ignoreCase = true) && codexAsk(text) == null) {
        chat.codex.clearDestination()
        if (containsCredential(text)) chat.rejectSensitiveCommand()
        else chat.recordMemoryAction(text, "Use @codex ou @codex/perfil seguido do pedido. Nada foi enviado.", tool = "Helena · Codex")
        return true
    }
    val ask = if (prompt == chat.draft) chat.codex.selection.take(projectId, chat.activeThread, text) ?: return false
        else codexAsk(text) ?: return false
    if (containsCredential(ask.text)) { chat.rejectSensitiveCommand(); return true }
    if (projectId == null) {
        chat.recordMemoryAction(text, "Para enviar ao Codex, abra o espaço (projeto) do pedido: cada projeto tem o próprio canal e as tarefas não se misturam. Nada foi enviado.",
            tool = "Helena · Codex")
        return true
    }
    val profile = ask.profile ?: chat.codex.state.chosenProfile(projectId)
    val epoch = if (directText085(ask)) chat.codex.epoch085(projectId, profile) else null
    val nick = chat.codex.profileOf(profile)?.nickname ?: profile
    chat.recordMemoryAction(text, "Codex · $nick · ${chat.project?.title}. Conferindo destino e autorização…", tool = "Helena · Codex")
    val thread = chat.activeThread
    chat.routing = true
    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
        val reply = try { chat.codex.propose(ask.copy(profile = profile), projectId, thread, epoch) } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { error.message ?: "Não foi possível confirmar o envio. Confira a tarefa antes de repetir." }
        finally { chat.routing = false }
        chat.appendSkillEntries(projectId, thread, listOf(ChatEntry(reply, summary = true, local = true,
            officeId = "codex:${System.currentTimeMillis()}", tool = "Helena · Codex")))
    }
    return true
}
