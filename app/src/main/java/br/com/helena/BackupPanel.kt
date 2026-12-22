package br.com.helena

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 0.8.1 · Backup em página própria: Criar cópia ou Restaurar, escopo expansível, aviso de privacidade antes de
 * exportar e prévia antes de aplicar. Voltar retorna à origem. Mesmos callbacks da versão em diálogo.
 */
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
    BackHandler(enabled = !busy, onBack = close)
    var scope by rememberSaveable { mutableStateOf(false) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close, enabled = !busy) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") }
                LaCremePageTitle(if (preview == null) "Backup" else "Restaurar esta cópia?", modifier = Modifier.weight(1f))
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (preview == null) {
                    LaCremeGroup {
                        LaCremeRow("Criar cópia", "Salva um ZIP com seus projetos, memória e preferências", Icons.Outlined.Backup,
                            enabled = !busy, onClick = export)
                        LaCremeDivider()
                        LaCremeRow("Restaurar", "Escolha um ZIP; você vê o conteúdo antes de aplicar", Icons.Outlined.Restore,
                            enabled = !busy, onClick = import)
                    }
                    LaCremeNotice("A cópia inclui o texto original dos projetos. Guarde-a em local privado. " +
                        "Sessões das abas, e-mails, chaves de API, históricos de conversa, execuções de fluxos e autorizações de envio ficam fora.")
                    LaCremeGroup {
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable { scope = !scope }.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("O que entra na cópia", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Icon(if (scope) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, if (scope) "Recolher" else "Expandir")
                        }
                        if (scope) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            listOf("Projetos em Markdown, resumos, próxima ação e vínculos dos espaços", "Segundo Cérebro: conhecimentos, relações e originais",
                                "Skills próprias e ativações por projeto", "Fluxos (gatilhos entram desligados)", "Abas (sem sessão) e equipe").forEach {
                                Text("• $it", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text("Depois de restaurar, revise permissões da equipe, envio externo das skills e gatilhos dos fluxos.",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                } else {
                    LaCremeGroupHeader("Conteúdo do arquivo")
                    LaCremeGroup {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            preview.brain?.let { Text("Memória · " + plural(it.graph.nodes.size, "conhecimento", "conhecimentos") + " e " + plural(it.graph.documents.size, "documento", "documentos") + ".") }
                            if (preview.spaces.isNotEmpty()) Text("Espaços · ${preview.spaces.size} com resumo, próxima ação ou vínculos.")
                            preview.workflows?.let { Text("Fluxos · " + plural(it.definitions.size, "definição", "definições") + ". Gatilhos entram desligados e nenhuma execução é retomada.") }
                            preview.skills?.let { Text("Skills: " + plural(it.custom.size, "própria", "próprias") + ", ativações em " + plural(it.activations.size, "projeto", "projetos") + ".") }
                            Text(plural(preview.projects.size, "projeto", "projetos") + ", " + plural(preview.tabs.size, "aba", "abas") + " e " + plural(preview.employees.size, "integrante da equipe", "integrantes da equipe") + ". " +
                            "Os itens entram junto dos atuais. Projetos iguais e apelidos já em uso serão ignorados.")
                        }
                    }
                    LaCremeNotice("Nada é apagado: os itens entram junto dos atuais. Permissões externas não são restauradas.")
                }
                if (busy) LaCremeProgress(if (preview == null) "Preparando a cópia" else "Aplicando")
                message?.let { LaCremeNotice(it, MaterialTheme.colorScheme.primary) }
            }
            if (preview != null) Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = close, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Cancelar") }
                Button(onClick = restore, enabled = !busy, modifier = Modifier.weight(1f).heightIn(min = 52.dp)) { Text("Mesclar") }
            }
        }
    }
}
