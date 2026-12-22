package br.com.helena

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

/**
 * 0.8.5 · Contrato visual “envio direto” (frente Claude).
 *
 * - [ativo]: estado REAL lido do motor (CodexRunner.envioDiretoAtivo). Nunca um valor otimista local.
 * - [disponivel]: false quando falta estado real, perfil ou projeto; o controle fica desligado e explica (falha fechada).
 * - [aoAlterar]: pedido de mudança. Ligar só depois do consentimento explícito no diálogo; desligar é imediato (revogação).
 *   Quem liga o contrato atualiza [ativo] com o retorno de definirEnvioDireto; se falhar, o controle volta sozinho.
 *
 * Não aprova nada por composição: abrir a tela, recompor ou girar o aparelho nunca chama [aoAlterar].
 */
@Composable
internal fun Visual085Envio(ativo: Boolean, disponivel: Boolean, aoAlterar: (Boolean) -> Unit) {
    var consentir by androidx.compose.runtime.remember { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val ligado = ativo
    Surface(color = if (ligado) Selected else Raised, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Bolt, null, tint = if (ligado) Creme else Outline, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Envio direto", style = MaterialTheme.typography.titleSmall)
                Text(envioLegenda(ativo, disponivel), style = MaterialTheme.typography.bodySmall, color = Muted)
            }
            Switch(
                checked = ligado,
                enabled = ativo || disponivel,
                onCheckedChange = { quer -> if (quer) consentir = true else aoAlterar(false) },
                colors = SwitchDefaults.colors(checkedTrackColor = Violet, checkedThumbColor = Ink),
                modifier = Modifier.semantics {
                    role = Role.Switch
                    contentDescription = "Envio direto ao Codex"
                    stateDescription = envioLegenda(ativo, disponivel)
                }
            )
        }
    }
    if (consentir && disponivel && !ativo) AlertDialog(
        onDismissRequest = { consentir = false },
        icon = { Icon(Icons.Outlined.Bolt, null, tint = Creme) },
        title = { Text("Enviar sem prévia?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Pedidos simples com @codex para esta conta e projeto podem sair sem revisão até o processo encerrar. A cota pode ser desconhecida.")
                Text("Pedidos ambíguos, com anexo ou de outro projeto continuam pedindo revisão. Pode consumir a cota da conta.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                Text("Desligue quando quiser: a revisão volta no próximo pedido.",
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { consentir = false; aoAlterar(true) }) { Text("Permitir") } },
        dismissButton = { TextButton(onClick = { consentir = false }) { Text("Manter revisão") } }
    )
}

/** Legenda única, também usada pela acessibilidade. */
internal fun envioLegenda(ativo: Boolean, disponivel: Boolean): String = when {
    ativo && !disponivel -> "Indisponível agora. Desligue para revogar a autorização."
    !disponivel -> "Indisponível agora. Cada pedido passa pela revisão."
    ativo -> "Ligado neste projeto para esta conta."
    else -> "Desligado. Cada pedido mostra a prévia antes de sair."
}
