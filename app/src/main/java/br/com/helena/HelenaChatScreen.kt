package br.com.helena

import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun HelenaChatScreen(
    chat: HelenaChat,
    browser: AccountBrowser,
    openProjects: () -> Unit,
    openTabs: () -> Unit,
    newMedia: () -> Unit,
    mediaWorking: Boolean,
    mediaControls: @Composable () -> Unit,
    onTabCommand: (String) -> Boolean
) {
    var connections by rememberSaveable { mutableStateOf(false) }
    var openMenu by rememberSaveable { mutableStateOf(false) }
    var toolsOpen by rememberSaveable { mutableStateOf(false) }
    var routeMenu by rememberSaveable { mutableStateOf(false) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    val thread = rememberLazyListState()
    val working = chat.busy
    val empty = chat.entries.isEmpty() && !working && chat.failure == null
    val scheme = MaterialTheme.colorScheme
    val routes = RouteMode.entries.filter { route ->
        when (route) {
            RouteMode.AUTO -> true
            RouteMode.COMPARE -> chat.connected.size > 1
            else -> route.engine in chat.connected || route == chat.mode
        }
    }
    val send = {
        if (!onTabCommand(chat.draft)) {
            if (chat.connected.isEmpty()) connections = true else chat.submit()
        }
    }

    LaunchedEffect(chat.project?.id, chat.entries.size, working, chat.failure) {
        if (chat.entries.isNotEmpty() || working || chat.failure != null) {
            val hasStatus = working || chat.failure != null
            thread.scrollToItem((chat.entries.size - if (hasStatus) 0 else 1).coerceAtLeast(0))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(start = 17.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LaCremeMark(Modifier.size(29.dp))
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "laCreme", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-.6).sp
                )
                chat.project?.let { project ->
                    Text(
                        project.title, Modifier.clickable(enabled = !working && !chat.importing, onClick = openProjects),
                        color = scheme.secondary, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Box {
                IconButton(onClick = { openMenu = true }) {
                    Icon(Icons.Outlined.Tune, contentDescription = "Opções da Helena", tint = scheme.primary)
                }
                DropdownMenu(expanded = openMenu, onDismissRequest = { openMenu = false }) {
                    DropdownMenuItem(text = { Text("Conexões") }, onClick = {
                        openMenu = false
                        connections = true
                    })
                    if (routes.size > 1) {
                        DropdownMenuItem(
                            text = { Text("Modelo · ${chat.mode.title}") },
                            enabled = chat.progress == null,
                            onClick = {
                                openMenu = false
                                routeMenu = true
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Verificar logins nas abas") },
                        enabled = !working && chat.progress == null && !chat.importing && !chat.connectionBusy,
                        onClick = {
                            openMenu = false
                            onTabCommand("Verificar logins nas abas")
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Limpar conversa") },
                        enabled = !working && !chat.importing && !chat.connectionBusy &&
                            chat.progress == null && chat.entries.isNotEmpty(),
                        onClick = {
                            openMenu = false
                            clearing = true
                        }
                    )
                }
                DropdownMenu(expanded = routeMenu, onDismissRequest = { routeMenu = false }) {
                    routes.forEach { route ->
                        DropdownMenuItem(
                            text = { Text(route.title) },
                            trailingIcon = {
                                if (chat.mode == route) Icon(Icons.Outlined.Check, contentDescription = "Selecionado")
                            },
                            enabled = chat.progress == null,
                            onClick = {
                                chat.selectMode(route)
                                routeMenu = false
                            }
                        )
                    }
                }
            }
        }
        chat.importError?.let { error ->
            Text(error, Modifier.padding(horizontal = 18.dp), color = scheme.error)
        }
        if (empty) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Appear {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        Text(
                            "Helena", color = scheme.primary, style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "O que você quer criar?", style = MaterialTheme.typography.displaySmall,
                            fontWeight = FontWeight.SemiBold, letterSpacing = (-1.1).sp, lineHeight = 41.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        Surface(color = scheme.surface, shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                                HelenaShortcut(Icons.Outlined.Layers, "Abrir minhas abas", openTabs, !chat.checkingTabs)
                                HorizontalDivider(color = scheme.outlineVariant)
                                HelenaShortcut(Icons.Outlined.Movie, "Imagem → Vídeo", newMedia, !mediaWorking)
                            }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                state = thread, modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(chat.entries) { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.engine == null && !message.summary) Arrangement.End else Arrangement.Start) {
                        val user = message.engine == null && !message.summary
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = if (user) scheme.secondaryContainer else scheme.background,
                            modifier = Modifier.fillMaxWidth(if (user) .83f else 1f)
                        ) {
                            Column(
                                Modifier.padding(
                                    horizontal = if (user) 13.dp else 0.dp,
                                    vertical = if (user) 11.dp else 4.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    when {
                                        user -> "Você"
                                        message.local -> "Helena"
                                        message.summary -> "Helena · síntese via ${message.engine?.title}"
                                        else -> "Helena · ${message.engine?.title}"
                                    },
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium
                                )
                                SelectionContainer {
                                    if (user) Text(message.text, style = MaterialTheme.typography.bodyMedium)
                                    else ChatMarkdown(message.text)
                                }
                            }
                        }
                    }
                }
                if (working) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(
                                if (chat.checkingTabs) "Verificando as sessões das abas…"
                                else "Consultando ${chat.activeEngine?.title}…",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                } else if (chat.failure != null) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(chat.failure.orEmpty(), color = MaterialTheme.colorScheme.error)
                            if (chat.progress != null) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(enabled = !chat.connectionBusy, onClick = chat::runPending) { Text("Retomar pedido") }
                                    TextButton(onClick = chat::endPending) { Text("Encerrar pedido") }
                                }
                            }
                        }
                    }
                }
            }
        }
        mediaControls()
        Surface(
            modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 7.dp, top = 4.dp),
            color = scheme.surface, shape = RoundedCornerShape(26.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 3.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box {
                    IconButton(onClick = { toolsOpen = true }) {
                        Icon(Icons.Default.Add, contentDescription = "Atalhos", tint = scheme.primary)
                    }
                    DropdownMenu(expanded = toolsOpen, onDismissRequest = { toolsOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Imagem → Vídeo") }, enabled = !mediaWorking,
                            onClick = {
                                toolsOpen = false
                                newMedia()
                            }
                        )
                        if (chat.connected.isEmpty()) {
                            DropdownMenuItem(text = { Text("Configurar conexão") }, onClick = {
                                toolsOpen = false
                                connections = true
                            })
                        }
                    }
                }
                BasicTextField(
                    value = chat.draft, onValueChange = chat::updateDraft,
                    minLines = 1, maxLines = 5,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp)
                        .semantics { contentDescription = "Mensagem para Helena" },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary)
                ) { inner ->
                    Box {
                        if (chat.draft.isEmpty()) {
                            Text(
                                "Fale com a Helena", color = scheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        inner()
                    }
                }
                FilledIconButton(
                    onClick = send, shape = CircleShape,
                    enabled = !working && chat.draft.isNotBlank() &&
                        chat.progress == null && !chat.connectionBusy && !chat.importing
                ) {
                    Icon(Icons.Default.ArrowUpward, contentDescription = "Enviar mensagem", Modifier.size(19.dp))
                }
            }
        }
    }
    if (connections) ConnectionsDialog(chat, browser) { connections = false }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Limpar conversa?") },
            text = { Text("O histórico e o rascunho serão removidos deste aparelho.") },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancelar") } },
            confirmButton = {
                TextButton(onClick = {
                    chat.clearConversation()
                    clearing = false
                }) { Text("Limpar") }
            }
        )
    }
}

@Composable
private fun HelenaShortcut(icon: ImageVector, title: String, action: () -> Unit, enabled: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = action)
            .heightIn(min = 47.dp).padding(horizontal = 2.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Icon(icon, contentDescription = null, tint = scheme.secondary, modifier = Modifier.size(18.dp))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant)
        Icon(
            Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
            tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun ConnectionsDialog(chat: HelenaChat, browser: AccountBrowser, close: () -> Unit) {
    var editing by rememberSaveable { mutableStateOf<Engine?>(null) }
    val engine = editing
    if (engine == null) {
        AlertDialog(
            onDismissRequest = close,
            title = { Text("Conexões de API") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("O chat usa chaves próprias de API. As contas nas abas continuam com suas sessões de navegador. O provedor pode cobrar pelas chamadas.")
                    Engine.entries.forEach { provider ->
                        OutlinedButton(enabled = chat.activeEngine == null, onClick = {
                            chat.clearConnectionError()
                            editing = provider
                        }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (provider in chat.connected) "${provider.title} · Configurada" else provider.title)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = close) { Text("Fechar") } }
        )
        return
    }

    key(engine) {
        val configured = engine in chat.connected
        var model by rememberSaveable { mutableStateOf(chat.model(engine)) }
        var secret by remember { mutableStateOf("") }
        val goBack = {
            if (!chat.connectionBusy) {
                chat.clearConnectionError()
                editing = null
            }
        }
        AlertDialog(
            onDismissRequest = goBack,
            title = { Text("API de ${engine.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { browser.openInBrowser(engine.keyPage) }) { Text("Abrir página de chaves") }
                    OutlinedTextField(
                        value = secret, onValueChange = { secret = it.take(4096) },
                        label = { Text(if (configured) "Nova chave (opcional)" else "Chave de API") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !chat.connectionBusy, singleLine = true
                    )
                    OutlinedTextField(value = model, onValueChange = { model = it.take(100) },
                        label = { Text("Modelo") }, singleLine = true, enabled = !chat.connectionBusy)
                    Text("A chave fica protegida no aparelho e é usada para chamar o provedor.",
                        style = MaterialTheme.typography.bodySmall)
                    if (configured) {
                        TextButton(enabled = !chat.connectionBusy, onClick = { chat.removeConnection(engine) { editing = null } }) {
                            Text("Remover chave")
                        }
                    }
                    chat.connectionError?.let { error -> Text(error, color = MaterialTheme.colorScheme.error) }
                }
            },
            dismissButton = { TextButton(enabled = !chat.connectionBusy, onClick = goBack) { Text("Voltar") } },
            confirmButton = {
                val credential = secret.trim()
                TextButton(
                    enabled = !chat.connectionBusy && HelenaApi.ModelId.matches(model.trim()) &&
                        (configured || credential.isNotEmpty()) && credential.all { it in '!'..'~' },
                    onClick = { chat.saveConnection(engine, model.trim(), credential) { editing = null } }
                ) { Text(if (chat.connectionBusy) "Salvando…" else "Salvar") }
            }
        )
    }
}
