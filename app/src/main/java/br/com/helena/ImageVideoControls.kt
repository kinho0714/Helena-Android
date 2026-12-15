package br.com.helena

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun ImageVideoControls(
    media: ImageVideoWorkflow,
    resumeJob: () -> Unit,
    pauseJob: () -> Unit,
    endJob: () -> Unit,
    generateWan: () -> Unit,
    importImage: () -> Unit,
    exportMedia: (Boolean) -> Unit
) {
    var watch by rememberSaveable { mutableStateOf(false) }
    var confirmWan by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val job = media.job.takeIf { media.pendingRequest == null }
    val video = job?.let { media.savedVideo() }
    val image = job?.let { media.savedImage() }
    if (job == null && media.pendingRequest == null && media.status == null && media.error == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (media.working) {
            media.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = pauseJob) { Text("Pausar") }
        } else if (media.hasPendingTask) {
            if (media.pendingRequest != null) Text("Planejamento pendente", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = resumeJob) { Text("Retomar fluxo") }
                TextButton(onClick = { confirmEnd = true }) { Text("Encerrar tarefa") }
            }
        }
        if (job != null && media.pendingRequest == null) {
            TextButton(onClick = { details = !details }) { Text(if (details) "Ocultar etapas" else "Detalhes da tarefa") }
            if (details) {
                val planner = job.planner?.let { "${it.title} · ${job.plannerModel.orEmpty()}" } ?: job.plannerModel?.let { "Helena Local · $it" } ?: "Planejamento local"
                Text(planner, style = MaterialTheme.typography.bodySmall)
                val source = media.tabs().firstOrNull { it.id == job.plan.source }?.label.orEmpty()
                val target = if (job.plan.wan) "Wan 2.2" else media.tabs().firstOrNull { it.id == job.plan.destination }?.label.orEmpty()
                val imageState = when {
                    job.imageType != null -> "Imagem salva"
                    job.step == ImageVideoStep.IMAGE_REQUEST -> "Aguardando envio de imagem"
                    else -> "Aguardando resultado de imagem"
                }
                val videoState = when {
                    job.step == ImageVideoStep.DONE -> if (job.plan.imageOnly) "Imagem disponível" else "Vídeo entregue"
                    job.wanDispatchUnconfirmed -> "Envio do vídeo sem confirmação"
                    job.wanEvent != null || job.step in setOf(ImageVideoStep.VIDEO_SUBMIT, ImageVideoStep.VIDEO_WAIT) -> "Aguardando vídeo"
                    else -> "Vídeo pendente"
                }
                Text("$imageState • $source\n$videoState • $target", style = MaterialTheme.typography.bodySmall)
            }
        }
        media.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (video != null) {
            Text("Vídeo pronto", style = MaterialTheme.typography.labelMedium)
            Row {
                TextButton(onClick = { watch = true }) { Text("Assistir") }
                TextButton(onClick = { exportMedia(true) }) { Text("Salvar vídeo") }
            }
        } else if (!media.working && job != null) {
            if (job.step in setOf(ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT)) {
                TextButton(onClick = importImage) { Text("Escolher imagem") }
            } else if (image != null) {
                Row {
                    TextButton(onClick = { exportMedia(false) }) { Text("Salvar imagem") }
                    if (!job.plan.wan) TextButton(onClick = { confirmWan = true }) { Text("Usar Wan 2.2") }
                }
            }
        }
    }
    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text("Encerrar a tarefa?") },
            text = { Text("A Helena deixa de acompanhar a tarefa. Uma geração já enviada ao site ainda pode terminar lá.") },
            confirmButton = { TextButton(onClick = { confirmEnd = false; endJob() }) { Text("Encerrar") } },
            dismissButton = { TextButton(onClick = { confirmEnd = false }) { Text("Voltar") } }
        )
    }
    if (confirmWan) {
        AlertDialog(
            onDismissRequest = { confirmWan = false },
            title = { Text("Gerar pelo Wan 2.2") },
            text = { Text("A imagem salva será enviada ao Space público do Hugging Face. A fila gratuita tem cota.") },
            confirmButton = { TextButton(onClick = { confirmWan = false; generateWan() }) { Text("Gerar vídeo") } },
            dismissButton = { TextButton(onClick = { confirmWan = false }) { Text("Cancelar") } }
        )
    }
    if (watch && video != null) {
        AlertDialog(
            onDismissRequest = { watch = false },
            title = { Text("Vídeo") },
            text = {
                AndroidView(
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                    factory = { context ->
                        VideoView(context).apply {
                            val controls = MediaController(context)
                            controls.setAnchorView(this)
                            setMediaController(controls)
                            setOnPreparedListener { start() }
                            setVideoURI(Uri.fromFile(video))
                        }
                    },
                    onRelease = VideoView::stopPlayback
                )
            },
            confirmButton = { TextButton(onClick = { watch = false }) { Text("Fechar") } }
        )
    }
}

@Composable
internal fun ImageVideoDialog(tabs: List<AccountTab>, dismiss: () -> Unit, start: (ImageVideoPlan) -> Unit) {
    var source by rememberSaveable { mutableStateOf(tabs.getOrNull(0)?.id.orEmpty()) }
    var destination by rememberSaveable { mutableStateOf(tabs.getOrNull(1)?.id.orEmpty()) }
    var wan by rememberSaveable { mutableStateOf(true) }
    var image by rememberSaveable { mutableStateOf("") }
    var video by rememberSaveable { mutableStateOf("Crie um anúncio de 10 segundos usando a imagem anexada.") }
    val ready = tabs.any { it.id == source } && (wan || (tabs.any { it.id == destination } && source != destination)) &&
        image.isNotBlank() && video.isNotBlank()
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Imagem → Vídeo") },
        text = {
            if (tabs.isEmpty()) {
                Text("Abra e autentique uma aba interna do ChatGPT para gerar a imagem.")
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaTabSelector("Aba da imagem", tabs, source) { source = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = wan, onClick = { wan = true }, label = { Text("Wan grátis") })
                        FilterChip(selected = !wan, onClick = { wan = false }, label = { Text("Outra aba") })
                    }
                    if (wan) {
                        Text("A imagem será enviada ao Space público do Hugging Face. O laCreme completa o clipe com a tela final.")
                    } else {
                        MediaTabSelector("Aba do vídeo", tabs, destination) { destination = it }
                    }
                    OutlinedTextField(
                        image, { image = it.take(4000) }, label = { Text("Pedido da imagem") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    OutlinedTextField(
                        video, { video = it.take(4000) }, label = { Text("Pedido do vídeo") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    if (!wan && source == destination) Text("Escolha duas abas diferentes.")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { start(ImageVideoPlan(source, if (wan) "" else destination, image.trim(), video.trim(), wan)) }, enabled = ready) {
                Text("Iniciar")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun MediaTabSelector(label: String, tabs: List<AccountTab>, selected: String, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }) {
            val name = tabs.firstOrNull { it.id == selected }?.label
            Text(if (name == null) label else "$label · $name", maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            tabs.forEachIndexed { index, tab ->
                DropdownMenuItem(text = { Text("${index + 1}. ${tab.label}") }, onClick = {
                    expanded = false
                    select(tab.id)
                })
            }
        }
    }
}
