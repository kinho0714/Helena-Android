package br.com.helena

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import java.text.DateFormat
import java.util.Date

// Acentos do escritório. Acompanham a paleta do grafo: cada funcionário recebe um deles de forma estável.
private val OfficeAccentLavender = Color(0xFFC7A2F0)
private val OfficeAccentPeriwinkle = Color(0xFFB4BFFA)
private val OfficeAccentMint = Color(0xFF9EDCC4)
private val OfficeAccentPeach = Color(0xFFFFB48F)
private val OfficeAccentRose = Color(0xFFF59AAA)
private val OfficeAccentAmber = Color(0xFFF2C872)
private val OfficeAccents = listOf(OfficeAccentLavender, OfficeAccentPeriwinkle, OfficeAccentMint,
    OfficeAccentPeach, OfficeAccentRose, OfficeAccentAmber)

private val OfficeSerif = FontFamily.Serif

private fun officeAccent(id: String): Color = OfficeAccents[(id.hashCode() and Int.MAX_VALUE) % OfficeAccents.size]

private fun officeStatusColor(status: OfficeStatus, scheme: ColorScheme): Color = when {
    status.activity == OfficeActivity.WORKING -> OfficeAccentLavender
    status.activity == OfficeActivity.WAITING -> OfficeAccentAmber
    status.availability == OfficeAvailability.AVAILABLE -> OfficeAccentMint
    status.availability == OfficeAvailability.CONFIGURED -> OfficeAccentPeriwinkle
    status.availability == OfficeAvailability.UNAVAILABLE -> scheme.error
    else -> scheme.outline
}

private fun officeInitials(name: String): String =
    name.trim().split(' ', '-', '_').filter(String::isNotBlank).take(2)
        .joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" }

@Composable
internal fun OfficePanel(
    employees: List<Employee>,
    sources: List<OfficeSource>,
    status: (Employee) -> OfficeStatus,
    readyIds: Set<String>,
    usage: (Employee) -> List<String>,
    operationBusy: Boolean,
    message: String?,
    dismiss: () -> Unit,
    add: (OfficeSource) -> String?,
    save: (Employee) -> Boolean,
    remove: (String) -> Boolean,
    converseApi: (OfficeSource) -> Unit,
    verifyWeb: (OfficeSource) -> Unit,
    open: (OfficeSource) -> Unit
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val employee = employees.firstOrNull { it.id == selectedId }
    val sourcesByLink = sources.associateBy(OfficeSource::link)
    if (employee != null) {
        key(employee.id) {
            EmployeePanel(
                employee, sourcesByLink[employee.link], status(employee), usage(employee), operationBusy, message,
                back = { selectedId = null },
                save = { if (save(it)) selectedId = null },
                converseApi = converseApi, verifyWeb = verifyWeb, open = open,
                remove = { if (remove(employee.id)) selectedId = null }
            )
        }
        return
    }
    if (adding) {
        CandidatePanel(
            officeCandidates(sources, employees), operationBusy, message,
            back = { adding = false },
            pick = { source -> add(source)?.let { selectedId = it; adding = false } }
        )
    } else {
        TeamPanel(
            employees, sourcesByLink, status, readyIds, operationBusy, message,
            close = dismiss,
            hire = { adding = true },
            open = { selectedId = it.id }
        )
    }
}

@Composable
private fun OfficeScreen(
    onClose: () -> Unit,
    closeIcon: androidx.compose.ui.graphics.vector.ImageVector,
    closeLabel: String,
    busy: Boolean,
    bottom: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    WorkspaceOverlay(onClose) {
        Surface(Modifier.fillMaxSize(), color = scheme.background) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) {
                        Icon(closeIcon, contentDescription = closeLabel)
                    }
                    Text("Equipe", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                content()
                bottom?.let { bar ->
                    Surface(color = scheme.surface, tonalElevation = 2.dp, modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 10.dp), content = bar)
                    }
                }
            }
        }
    }
}

@Composable
private fun TeamPanel(
    employees: List<Employee>,
    sourcesByLink: Map<OfficeLink, OfficeSource>,
    status: (Employee) -> OfficeStatus,
    readyIds: Set<String>,
    operationBusy: Boolean,
    message: String?,
    close: () -> Unit,
    hire: () -> Unit,
    open: (Employee) -> Unit
) {
    val statuses = employees.associate { it.id to status(it) }
    // 0.7.6 · Mesmo conjunto usado pelo chat (equipe.listar): teamMembers + textReady sobre um único retrato.
    val ready = employees.count { it.id in readyIds }
    val attention = statuses.values.count {
        it.activity == OfficeActivity.IDLE &&
            (it.availability == OfficeAvailability.UNAVAILABLE || it.availability == OfficeAvailability.UNKNOWN)
    }
    OfficeScreen(
        onClose = close, closeIcon = Icons.Default.Close, closeLabel = "Fechar", busy = operationBusy,
        bottom = if (employees.isEmpty()) null else ({
            Button(onClick = hire, enabled = employees.size < MaxOfficeStaff, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Contratar para a equipe")
            }
        })
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                // 0.8.6 · Destaque com o estado da equipe em uma frase e a ocupação real das vagas.
                Appear {
                    Visual086Hero {
                        Text(
                            buildAnnotatedString {
                                append("Equipe de ")
                                withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = MaterialTheme.colorScheme.primary)) {
                                    append("IA")
                                }
                            },
                            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = OfficeSerif),
                            letterSpacing = (-.6).sp
                        )
                        if (employees.isNotEmpty()) Text(teamSummary(statuses.values, ready), style = MaterialTheme.typography.bodyMedium)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(progress = { employees.size.toFloat() / MaxOfficeStaff }, modifier = Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(50)), color = Lavender, trackColor = Line)
                            Text("${employees.size} de $MaxOfficeStaff vagas ocupadas", style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (attention > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Outlined.ErrorOutline, null, tint = ActivityRose, modifier = Modifier.size(18.dp))
                            Text(if (attention == 1) "1 pessoa precisa de atenção: verifique a conexão no detalhe."
                                else "$attention pessoas precisam de atenção: verifique a conexão no detalhe.",
                                style = MaterialTheme.typography.bodySmall, color = ActivityRose)
                        }
                    }
                }
            }
            message?.let { item { OfficeNotice(it) } }
            if (employees.isEmpty()) item { OfficeEmptyTeam(onHire = hire) }
            // Grupos por estado, na ordem de prioridade; dentro de cada grupo a ordem de antes (estado e nome).
            val ordered = employees.sortedWith(compareBy({ teamRank(statuses[it.id] ?: OfficeStatus(OfficeAvailability.UNKNOWN)) }, { normalizedLabel(it.name) }))
            ordered.groupBy { visual086TeamGroup(statuses[it.id] ?: OfficeStatus(OfficeAvailability.UNKNOWN)) }.toSortedMap().forEach { (group, members) ->
                item(key = "team-${group.name}") {
                    Visual086SectionTitle(group.title, members.size.toString(), group.caption)
                    LaCremeGroup {
                        members.forEachIndexed { i, member ->
                            if (i > 0) HorizontalDivider(Modifier.padding(start = 74.dp, end = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
                            OfficeTeamRow(member, sourcesByLink[member.link]?.provider,
                                statuses[member.id] ?: OfficeStatus(OfficeAvailability.UNKNOWN)) { open(member) }
                        }
                    }
                }
            }
        }
    }
}

/** Pessoa em uma linha: avatar com estado, nome, função, disponibilidade escrita e permissões. */
@Composable
private fun OfficeTeamRow(member: Employee, provider: String?, status: OfficeStatus, open: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = open, role = androidx.compose.ui.semantics.Role.Button)
        .heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OfficeAvatar(member.name, member.id, status, member.link.kind, 50.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(member.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(member.specialties.take(3).joinToString(", ").ifBlank { listOfNotNull(member.link.kind.title, provider).joinToString(" · ") },
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            OfficeStatusLine(status)
            Text(permissionSummary(member), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 2)
        }
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun OfficeNotice(text: String) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Text(text, Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            color = scheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun OfficeEmptyTeam(onHire: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                drawCircle(
                    color = OfficeAccentLavender.copy(alpha = .5f), radius = size.minDimension / 2f - 2.dp.toPx(),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f)))
                )
            }
            Text("?", style = MaterialTheme.typography.displaySmall.copy(fontFamily = OfficeSerif),
                color = OfficeAccentLavender)
        }
        Text("A equipe está vazia", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(
            "Contrate uma aba, uma API configurada ou um modelo local. Cada um vira um funcionário com função e histórico próprios.",
            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        Button(onClick = onHire) { Text("Contratar primeiro funcionário") }
    }
}

@Composable
private fun OfficeAvatar(name: String, id: String, status: OfficeStatus, kind: OfficeKind, size: Dp) {
    val scheme = MaterialTheme.colorScheme
    val accent = officeAccent(id)
    val statusColor = officeStatusColor(status, scheme)
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        if (status.activity == OfficeActivity.WORKING) OfficePulse(statusColor, size)
        Box(
            Modifier.size(size * .8f).clip(RoundedCornerShape(size * .3f)).background(accent),
            contentAlignment = Alignment.Center
        ) {
            Text(officeInitials(name), color = scheme.background,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = OfficeSerif, fontSize = (size.value * .34f).sp))
        }
        Box(
            Modifier.align(Alignment.BottomEnd).size(size * .34f).clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Text(kind.title.take(1), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                color = scheme.onSurfaceVariant)
        }
        Box(
            Modifier.align(Alignment.TopEnd).size(size * .26f).clip(CircleShape)
                .background(statusColor).border(2.dp, scheme.surface, CircleShape)
        )
    }
}

// Só existe enquanto o funcionário trabalha. Um único alfa oscilando, sem animação em repouso.
@Composable
private fun OfficePulse(color: Color, size: Dp) {
    val transition = rememberInfiniteTransition(label = "pulso do funcionário")
    val alpha by transition.animateFloat(
        initialValue = .15f, targetValue = .4f,
        animationSpec = infiniteRepeatable(tween(1400, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "alfa do pulso"
    )
    Box(Modifier.size(size).clip(CircleShape).background(color.copy(alpha = alpha)))
}

@Composable
private fun OfficeStatusLine(status: OfficeStatus) {
    // 0.8.6 · Etiqueta com ícone e palavra (a cor não é o único sinal).
    val (tone, label) = visual086TeamTag(status)
    Visual086StatusTag(tone, label)
}

@Composable
private fun OfficePill(text: String, tint: Color) {
    Surface(shape = RoundedCornerShape(50), color = tint.copy(alpha = .14f)) {
        Text(text, Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall,
            color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun CandidatePanel(
    candidates: List<OfficeSource>,
    busy: Boolean,
    message: String?,
    back: () -> Unit,
    pick: (OfficeSource) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    OfficeScreen(onClose = back, closeIcon = Icons.AutoMirrored.Filled.ArrowBack, closeLabel = "Voltar", busy = busy) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Contratar", style = MaterialTheme.typography.headlineMedium.copy(fontFamily = OfficeSerif),
                letterSpacing = (-.6).sp)
            Text("Escolha uma conexão que ainda não trabalha na equipe.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            message?.let { item { OfficeNotice(it) } }
            if (candidates.isEmpty()) item {
                Surface(shape = RoundedCornerShape(24.dp), color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()) {
                    Text(
                        "Nenhuma conexão disponível. Abra uma nova aba, configure uma API ou baixe um modelo local.",
                        Modifier.padding(18.dp), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant
                    )
                }
            }
            items(candidates, key = { "${it.link.kind}:${it.link.target}" }) { source ->
                Surface(
                    onClick = { pick(source) }, enabled = !busy,
                    shape = RoundedCornerShape(24.dp), color = scheme.surface,
                    border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(
                            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                                .background(officeAccent(source.link.target)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(officeInitials(source.title), color = scheme.background,
                                style = MaterialTheme.typography.titleMedium.copy(fontFamily = OfficeSerif))
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(source.title, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("${source.link.kind.title} · ${source.provider}", style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                source.capabilities.forEach { OfficePill(it.title, scheme.primary) }
                            }
                        }
                        Icon(Icons.Default.Add, contentDescription = "Contratar ${source.title}",
                            tint = scheme.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EmployeePanel(
    employee: Employee,
    source: OfficeSource?,
    status: OfficeStatus,
    usage: List<String>,
    operationBusy: Boolean,
    message: String?,
    back: () -> Unit,
    save: (Employee) -> Unit,
    converseApi: (OfficeSource) -> Unit,
    verifyWeb: (OfficeSource) -> Unit,
    open: (OfficeSource) -> Unit,
    remove: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var name by rememberSaveable { mutableStateOf(employee.name) }
    var specialties by rememberSaveable { mutableStateOf(employee.specialties.joinToString(", ")) }
    var enabled by rememberSaveable { mutableStateOf(employee.enabled) }
    var preference by rememberSaveable { mutableStateOf(employee.preference) }
    var allowText by rememberSaveable { mutableStateOf(OfficePermission.OFFICE_TEXT in employee.permissions) }
    var allowFiles by rememberSaveable { mutableStateOf(OfficePermission.OFFICE_FILES in employee.permissions) }
    var confirmRemoval by rememberSaveable { mutableStateOf(false) }
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }

    OfficeScreen(
        onClose = back, closeIcon = Icons.AutoMirrored.Filled.ArrowBack, closeLabel = "Voltar", busy = operationBusy,
        bottom = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = back, modifier = Modifier.weight(1f)) { Text("Voltar") }
                Button(
                    enabled = name.isNotBlank() && !operationBusy,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val permissions = listOfNotNull(
                            OfficePermission.OFFICE_TEXT.takeIf { allowText },
                            OfficePermission.OFFICE_FILES.takeIf { allowFiles }
                        ).toSet()
                        save(employee.copy(name = name.trim(), specialties = officeSpecialties(specialties),
                            enabled = enabled, preference = preference, permissions = permissions))
                    }
                ) { Text("Salvar") }
            }
        }
    ) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Identidade e estado real. Nada aqui é animado além do pulso de quem está trabalhando.
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OfficeAvatar(employee.name, employee.id, status, employee.link.kind, 84.dp)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(employee.name, style = MaterialTheme.typography.headlineSmall.copy(fontFamily = OfficeSerif),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(employee.link.kind.title, source?.provider).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                        OfficeStatusLine(status)
                    }
                }
            }
            status.detail?.let { detail ->
                item { OfficeNotice(detail) }
            }
            if (status.assignment != null) item {
                Surface(shape = RoundedCornerShape(22.dp), color = scheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
                    Text("Em atividade no fluxo Imagem → Vídeo", Modifier.padding(14.dp),
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onPrimaryContainer)
                }
            }
            message?.let { item { OfficeNotice(it) } }

            source?.let { current ->
                item { OfficeSection("Capacidades") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        current.capabilities.forEach { OfficePill(it.title, scheme.primary) }
                    }
                } }
                item { OfficeSection("Conversas") {
                    if (current.link.kind == OfficeKind.API) {
                        OfficeActionRow("Conversar pela Helena", enabled = !operationBusy) { converseApi(current) }
                    }
                    OfficeActionRow(
                        when (current.link.kind) {
                            OfficeKind.WEB -> "Abrir conversa · ${current.title}"
                            OfficeKind.API -> "Abrir configuração da API"
                            OfficeKind.LOCAL -> "Abrir modelos locais"
                        },
                        enabled = !operationBusy
                    ) { open(current) }
                    if (current.link.kind == OfficeKind.WEB) TextButton(
                        enabled = !operationBusy, onClick = { verifyWeb(current) }
                    ) { Text("Verificar sessão") }
                } }
            }

            item { OfficeSection("Identificação") {
                OutlinedTextField(name, { name = it.filterNot(Char::isISOControl).take(60) },
                    label = { Text("Nome") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                OutlinedTextField(specialties, { specialties = it.filterNot(Char::isISOControl).take(304) },
                    label = { Text("Especialidades") }, supportingText = { Text("Separe por vírgulas.") },
                    modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 3)
            } }

            item { OfficeSection("Disponibilidade e permissões") {
                OfficeToggle("Aceitar atribuições futuras", enabled, "Desligado, não entra em planos novos; o histórico continua.") { enabled = it }
                OfficeToggle(OfficePermission.OFFICE_TEXT.title, allowText, "Recebe o texto que você aprovar em cada etapa.") { allowText = it }
                OfficeToggle(OfficePermission.OFFICE_FILES.title, allowFiles, "Só arquivos que você escolher; nunca a pasta inteira.") { allowFiles = it }
            } }

            item { OfficeSection("Preferência na fila") {
                OfficeSegmented(
                    choices = OfficePreference.entries.map { it to it.title },
                    selected = preference,
                    onSelect = { preference = it }
                )
            } }

            if (usage.isNotEmpty()) item { OfficeSection("Uso da equipe") {
                usage.forEach { line ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(5.dp).clip(CircleShape).background(OfficeAccentLavender))
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            } }

            item { OfficeSection("Histórico") {
                if (employee.history.isEmpty()) {
                    Text("Nenhuma atividade registrada ainda.", style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant)
                } else {
                    val events = employee.history.asReversed()
                    @Composable fun line(item: OfficeHistory, last: Boolean) {
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(10.dp)) {
                                Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(OfficeAccentPeriwinkle))
                                if (!last) Box(Modifier.fillMaxHeight().width(1.dp).background(scheme.outlineVariant))
                            }
                            Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(item.event.title, style = MaterialTheme.typography.bodyMedium)
                                Text(format.format(Date(item.at)), style = MaterialTheme.typography.labelSmall,
                                    color = scheme.onSurfaceVariant)
                            }
                        }
                    }
                    events.take(5).forEachIndexed { i, item -> line(item, i == minOf(events.size, 5) - 1) }
                    if (events.size > 5) V84Details("Ver as ${events.size - 5} atividades anteriores", key = "historico-${employee.id}") {
                        events.drop(5).forEachIndexed { i, item -> line(item, i + 5 == events.size - 1) }
                    }
                }
            } }

            item {
                TextButton(onClick = { confirmRemoval = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Remover da equipe", color = scheme.error)
                }
            }
        }
    }
    if (confirmRemoval) {
        AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text("Remover da equipe?") },
            text = { Text("A conexão original e seus dados continuarão na laCreme.") },
            confirmButton = { TextButton(onClick = { confirmRemoval = false; remove() }) { Text("Remover") } },
            dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun OfficeSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    // 0.8.4 · Seção = cabeçalho + superfície única (lista agrupada da laCreme), em vez de blocos soltos.
    Column {
        V84Section(title)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

@Composable
private fun OfficeActionRow(label: String, enabled: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(18.dp),
        color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant), modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) scheme.onSurface else scheme.onSurfaceVariant)
            Icon(Icons.AutoMirrored.Outlined.ArrowForward, contentDescription = null,
                tint = scheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun <T> OfficeSegmented(choices: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(scheme.surfaceContainer).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        choices.forEach { (value, label) ->
            val active = value == selected
            val fill by animateColorAsState(if (active) scheme.primary else Color.Transparent,
                tween(180), label = "cor do segmento")
            Surface(
                onClick = { onSelect(value) }, shape = RoundedCornerShape(50), color = fill,
                modifier = Modifier.weight(1f)
            ) {
                Box(Modifier.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) scheme.onPrimary else scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun OfficeToggle(label: String, checked: Boolean, detail: String? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(checked, change)
    }
}

@Composable
internal fun WorkspaceOverlay(back: () -> Unit, content: @Composable () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = back)
    Surface(modifier = Modifier.fillMaxSize(), content = content)
}
