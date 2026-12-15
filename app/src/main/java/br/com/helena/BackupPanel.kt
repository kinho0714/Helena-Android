package br.com.helena

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun BackupPanel(
    busy: Boolean,
    preview: PortableBackup?,
    message: String?,
    close: () -> Unit,
    export: () -> Unit,
    import: () -> Unit,
    restore: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) close() },
        title = { Text(if (preview == null) "Backup da laCreme" else "Restaurar backup?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (preview == null) {
                    Text("Guarde projetos Markdown, abas, equipe e memória em um ZIP.")
                    Text("O arquivo inclui o texto original dos projetos. Guarde-o em local privado. " +
                        "Sessões, e-mails, chaves de API e históricos ficam fora. Revise e reative as permissões da equipe após restaurar.")
                    if (!busy) {
                        TextButton(onClick = export) { Text("Exportar backup") }
                        TextButton(onClick = import) { Text("Importar backup") }
                    }
                } else {
                    preview.brain?.let { Text("Memória · ${it.graph.nodes.size} nós e ${it.graph.documents.size} documentos.") }
                    Text("O arquivo contém ${preview.projects.size} projeto(s) e ${preview.tabs.size} aba(s) e ${preview.employees.size} funcionário(s). " +
                        "Os itens entram junto dos atuais. Projetos iguais e apelidos já em uso serão ignorados.")
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                message?.let { Text(it) }
            }
        },
        confirmButton = {
            if (preview == null) TextButton(enabled = !busy, onClick = close) { Text("Fechar") }
            else TextButton(enabled = !busy, onClick = restore) { Text("Mesclar") }
        },
        dismissButton = if (preview != null) {
            { TextButton(enabled = !busy, onClick = close) { Text("Cancelar") } }
        } else null
    )
}
