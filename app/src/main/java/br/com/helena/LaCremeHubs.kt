package br.com.helena

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.TaskAlt

// Destinos acessíveis pela central "Mais" e pelas Configurações. Cada destino chama um callback já existente.
internal class LaCremeTargets(
    val office: () -> Unit,
    val tasks: () -> Unit,
    val activities: () -> Unit,
    val projects: () -> Unit,
    val memory: () -> Unit,
    val review: () -> Unit,
    val intelligence: () -> Unit,
    val localModels: () -> Unit,
    val genesis: () -> Unit,
    val lab: () -> Unit,
    val backup: () -> Unit,
    val tabs: () -> Unit
)

/** Números reais exibidos nos cartões. */
internal data class LaCremeCounts(
    val employees: Int,
    val openTasks: Int,
    val waitingTasks: Int,
    val runningActivities: Int,
    val projects: Int,
    val tabs: Int,
    val apis: Int,
    val localModel: String?,
    val localModelsAvailable: Boolean,
    val idle: Boolean
)

internal fun laCremeHubItems(c: LaCremeCounts, go: LaCremeTargets): List<HubItem> = buildList {
    // 0.8.1 · Mais organizado por tarefa, em listas curtas. Abas ficam só na barra inferior; Revisão dentro do
    // Segundo Cérebro (e em Hoje quando algo espera você).
    add(HubItem("Projetos", if (c.projects == 0) "Criar ou importar um projeto" else if (c.projects == 1) "1 projeto" else "${c.projects} projetos",
        Icons.Outlined.FolderOpen, ActivityPeach, enabled = c.idle, action = go.projects, group = "Trabalho"))
    add(HubItem("Atividade", if (c.runningActivities == 0) "Downloads, testes e tarefas em segundo plano" else "${c.runningActivities} em andamento",
        Icons.Outlined.Bolt, ActivityLavender, action = go.activities, group = "Trabalho",
        badge = c.runningActivities.takeIf { it > 0 }?.toString()))
    add(HubItem("Tarefas da equipe", when {
        c.waitingTasks > 0 -> if (c.waitingTasks == 1) "1 espera você" else "${c.waitingTasks} esperam você"
        c.openTasks > 0 -> if (c.openTasks == 1) "1 em andamento" else "${c.openTasks} em andamento"
        else -> "Delegar e acompanhar etapas"
    }, Icons.Outlined.TaskAlt, Lavender, action = go.tasks, group = "Trabalho", badge = c.waitingTasks.takeIf { it > 0 }?.toString()))
    add(HubItem("Equipe", if (c.employees == 0) "Monte quem trabalha para você" else "Quem trabalha para você e com quais permissões",
        Icons.Outlined.Groups, Periwinkle, action = go.office, group = "Trabalho"))
    add(HubItem("Segundo Cérebro", "Biblioteca, grafo e revisão do que a Helena sabe", Icons.Outlined.AccountTree, ActivityMint,
        action = go.memory, group = "Conhecimento"))
    add(HubItem("Inteligência", if (c.apis == 0 && c.localModel == null) "Escolha quem responde" else buildString {
        append(if (c.apis == 0) "Nenhum serviço on-line" else if (c.apis == 1) "1 serviço on-line" else "${c.apis} serviços on-line")
        c.localModel?.let { append(" · local: $it") }
    }, Icons.Outlined.Key, Lavender, enabled = c.idle, action = go.intelligence, group = "Inteligência"))
    if (c.localModelsAvailable) {
        add(HubItem("Modelos locais", c.localModel?.let { "Em uso: $it" } ?: "Baixar um modelo para usar sem internet", Icons.Outlined.Memory, ActivityAmber,
            enabled = c.idle, action = go.localModels, group = "Inteligência"))
        add(HubItem("Helena Genesis", "Personalidade e módulos aprovados", Icons.Outlined.AutoAwesome, Lavender, action = go.genesis, group = "Inteligência"))
        add(HubItem("Laboratório", "Comparar modelos locais no aparelho", Icons.Outlined.Science, ActivityPeach, enabled = c.idle, action = go.lab, group = "Inteligência"))
    }
    add(HubItem("Backup", "Criar cópia ou restaurar", Icons.Outlined.Backup, ActivityAmber, enabled = c.idle, action = go.backup, group = "Preferências"))
}

internal fun laCremeSettings(c: LaCremeCounts, go: LaCremeTargets, version: String): List<SettingsEntry> = buildList {
    // 0.8.1 · Configurações só com preferências; as áreas de trabalho ficam em Mais.
    add(SettingsEntry("Inteligência", "Quem responde", if (c.apis == 0) "Nenhum serviço on-line configurado"
        else "Ordem, limites, custos e troca automática", Icons.Outlined.Key, go.intelligence))
    if (c.localModelsAvailable) {
        add(SettingsEntry("Inteligência", "Modelos locais", c.localModel?.let { "Em uso: $it" } ?: "Helena sem internet desligada", Icons.Outlined.Memory, go.localModels))
        add(SettingsEntry("Inteligência", "Helena Genesis", "Personalidade e módulos por tarefa", Icons.Outlined.AutoAwesome, go.genesis))
    }
    add(SettingsEntry("Sistema", "Atividade e notificações", "O que roda em segundo plano", Icons.Outlined.Bolt, go.activities))
    add(SettingsEntry("Sistema", "Backup e restauração", "Projetos, memória e preferências", Icons.Outlined.Backup, go.backup))
    add(SettingsEntry("Sobre", "laCreme $version", "Escritório de IAs comandado pela Helena", Icons.Outlined.Info) {})
}
