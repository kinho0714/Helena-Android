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
    exportMedia: (Boolean) -> Unit,
    origin: String? = null
) {
    var watch by rememberSaveable { mutableStateOf(false) }
    var confirmWan by rememberSaveable { mutableStateOf(false) }
    var confirmEnd by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val job = media.job.takeIf { media.pendingRequest == null }
    val video = job?.let { media.savedVideo() }
    val image = job?.let { media.savedImage() }
    if (job == null && media.pendingRequest == null && media.status == null && media.error == null) return
    // 009 · Resultado concluído pertence à conversa em que foi pedido; nas demais, nada de ações de imagem.
    if (job != null && origin != null) LaunchedEffect(job.id, origin) { media.claimOrigin(job.id, origin) }
    val here = job == null || origin == null || (media.originOf(job.id) ?: origin) == origin
    if (!here && !media.working && media.pendingRequest == null && media.error == null &&
        (job?.step == ImageVideoStep.DONE || video != null || image != null)) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (media.working) {
            media.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = pauseJob) { Text("Pausar") }
        } else if (media.hasPendingTask) {
            if (media.pendingRequest != null) Text("Planejamento pendente", style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(onClick = resumeJob) { Text(if(job?.step==ImageVideoStep.VIDEO_REQUEST) "Continuar para vídeo" else "Retomar fluxo") }
                TextButton(onClick = { confirmEnd = true }) { Text("Encerrar tarefa") }
            }
        }
        // Detalhes só enquanto a tarefa de mídia está em andamento; concluída, ficam só as ações do resultado.
        if (job != null && media.pendingRequest == null && job.step != ImageVideoStep.DONE) {
            TextButton(onClick = { details = !details }) { Text(if (details) "Ocultar etapas" else "Detalhes da tarefa") }
            if (details) {
                val planner = if(job.plan.source=="manual") "Imagem fornecida · ${job.plannerModel ?: "celular"}" else job.planner?.let { "${it.title} · ${job.plannerModel.orEmpty()}" } ?: job.plannerModel?.let { "Helena Local · $it" } ?: "Planejamento local"
                Text(planner, style = MaterialTheme.typography.bodySmall)
                val source = if(job.plan.source=="manual") "Arquivo verificado ao importar" else media.tabs().firstOrNull { it.id == job.plan.source }?.label.orEmpty()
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
            Text("Vídeo pronto · ${job.plan.videoPrompt.ifBlank { job.plan.imagePrompt }.take(60)}",
                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row {
                TextButton(onClick = { watch = true }) { Text("Assistir") }
                TextButton(onClick = { exportMedia(true) }) { Text("Salvar vídeo") }
                TextButton(onClick = { confirmEnd = true }) { Text("Dispensar") }
            }
        } else if (!media.working && job != null) {
            if (job.step in setOf(ImageVideoStep.IMAGE_REQUEST, ImageVideoStep.IMAGE_SUBMIT, ImageVideoStep.IMAGE_WAIT)) {
                TextButton(onClick = importImage) { Text("Escolher imagem") }
            } else if (image != null) {
                // 009 · Ações só com artefato de imagem real salvo, identificado pelo pedido de origem.
                Text("Imagem pronta · ${job.plan.imagePrompt.take(60)}", style = MaterialTheme.typography.labelMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row {
                    TextButton(onClick = { exportMedia(false) }) { Text("Salvar imagem") }
                    // switchToWan não age em tarefa concluída: botão só quando ainda pode seguir para vídeo.
                    if (!job.plan.wan && job.step != ImageVideoStep.DONE) TextButton(onClick = { confirmWan = true }) { Text("Usar Wan 2.2") }
                    if (job.step == ImageVideoStep.DONE) TextButton(onClick = { confirmEnd = true }) { Text("Dispensar") }
                }
            }
        }
    }
    val finished = job?.step == ImageVideoStep.DONE && media.pendingRequest == null
    if (confirmEnd) {
        AlertDialog(
            onDismissRequest = { confirmEnd = false },
            title = { Text(if (finished) "Dispensar o resultado?" else "Encerrar a tarefa?") },
            text = { Text(if (finished) "O resultado sai da conversa. Salve antes se quiser guardar o arquivo no aparelho."
                else "A Helena deixa de acompanhar a tarefa. Uma geração já enviada ao site ainda pode terminar lá.") },
            confirmButton = { TextButton(onClick = { confirmEnd = false; endJob() }) { Text(if (finished) "Dispensar" else "Encerrar") } },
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
internal fun ImageVideoDialog(tabs: List<AccountTab>, dismiss: () -> Unit, manualStart:(ImageVideoPlan)->Unit, start: (ImageVideoPlan) -> Unit) {
    var manual by rememberSaveable { mutableStateOf(false) }
    var source by rememberSaveable { mutableStateOf(tabs.getOrNull(0)?.id.orEmpty()) }
    var destination by rememberSaveable { mutableStateOf((tabs.getOrNull(1) ?: tabs.firstOrNull())?.id.orEmpty()) }
    var wan by rememberSaveable { mutableStateOf(true) }
    var image by rememberSaveable { mutableStateOf("") }
    var video by rememberSaveable { mutableStateOf("Crie um anúncio de 10 segundos usando a imagem anexada.") }
    val ready = (manual || (tabs.any { it.id == source } && image.isNotBlank())) &&
        (wan || (tabs.any { it.id == destination } && (manual || source!=destination))) &&
        video.isNotBlank() && !containsCredential(video) && (manual || !containsCredential(image))
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Imagem → Vídeo") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                Checkbox(manual,{manual=it})
                Text("Usar imagem do celular")
            }
            if (tabs.isEmpty() && !manual) {
                Text("Abra e autentique uma aba interna do ChatGPT para gerar a imagem.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(!manual) MediaTabSelector("Aba da imagem", tabs, source) { source = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = wan, onClick = { wan = true }, label = { Text("Wan grátis") })
                        FilterChip(selected = !wan, onClick = { wan = false }, label = { Text("Outra aba") })
                    }
                    if (wan) {
                        Text("A imagem será enviada ao Space público do Hugging Face. O laCreme completa o clipe com a tela final.")
                    } else {
                        MediaTabSelector("Aba do vídeo", tabs, destination) { destination = it }
                    }
                    if(!manual) OutlinedTextField(
                        image, { image = it.take(4000) }, label = { Text("Pedido da imagem") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    OutlinedTextField(
                        video, { video = it.take(4000) }, label = { Text("Pedido do vídeo") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    if (!manual && !wan && source == destination) Text("Escolha duas abas diferentes.")
                    if(manual) Text("O arquivo fica no aparelho até você continuar o fluxo. Confira o destino.")
                    }

                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val plan=ImageVideoPlan(source,if(wan) "" else destination,image.trim(),video.trim(),wan)
                if(manual) manualStart(plan) else start(plan)
            },enabled=ready) {
                Text(if(manual)"Escolher imagem" else "Iniciar")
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
