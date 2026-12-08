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
    importImage: () -> Unit,
    exportMedia: (Boolean) -> Unit
) {
    var watch by rememberSaveable { mutableStateOf(false) }
    val job = media.job
    val video = media.savedVideo()
    val image = media.savedImage()
    if (job == null && media.status == null && media.error == null) return
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        if (job != null && job.step != ImageVideoStep.DONE && !media.working) {
            TextButton(onClick = resumeJob) { Text("Retomar fluxo") }
        }
        media.status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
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
            if (job.step == ImageVideoStep.IMAGE_WAIT) {
                TextButton(onClick = importImage) { Text("Escolher imagem") }
            } else if (image != null) {
                TextButton(onClick = { exportMedia(false) }) { Text("Salvar imagem") }
            }
        }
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
    var image by rememberSaveable { mutableStateOf("") }
    var video by rememberSaveable { mutableStateOf("Crie um anúncio de 10 segundos usando a imagem anexada.") }
    val ready = tabs.any { it.id == source } && tabs.any { it.id == destination } &&
        source != destination && image.isNotBlank() && video.isNotBlank()
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Imagem → Vídeo") },
        text = {
            if (tabs.size < 2) {
                Text("Abra e autentique duas abas internas do ChatGPT para executar o fluxo.")
            } else {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaTabSelector("Aba da imagem", tabs, source) { source = it }
                    MediaTabSelector("Aba do vídeo", tabs, destination) { destination = it }
                    OutlinedTextField(
                        image, { image = it.take(4000) }, label = { Text("Pedido da imagem") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    OutlinedTextField(
                        video, { video = it.take(4000) }, label = { Text("Pedido do vídeo") },
                        modifier = Modifier.fillMaxWidth(), maxLines = 4
                    )
                    if (source == destination) Text("Escolha duas abas diferentes.")
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { start(ImageVideoPlan(source, destination, image.trim(), video.trim())) }, enabled = ready) {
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
