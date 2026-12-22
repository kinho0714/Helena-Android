package br.com.helena

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 0.8.5 · Seletor de provedor com busca (VIS-01). Pronto para substituir a fileira horizontal de chips do NewTabDialog
 * (MainActivity, frente Muse/Codex): `Visual085ProviderPicker(provider) { provider = it }`. Só apresentação.
 * O provedor escolhido continua visível mesmo quando a busca o exclui; “Outro site” sempre aparece.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Visual085ProviderPicker(selected: Provider, choose: (Provider) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val shown = visual085FilterProviders(query, selected)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LaCremeSearchField(query, { query = it.take(40) }, "Buscar provedor")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.forEach { option ->
                FilterChip(selected = selected == option, onClick = { choose(option) }, label = { Text(option.title) },
                    modifier = Modifier.heightIn(min = 40.dp))
            }
        }
        if (query.isNotBlank() && Provider.entries.none { it != Provider.CUSTOM && visual085Matches(it, query) })
            Text("Nenhum provedor com “${query.trim()}”. Use “Outro site” com o endereço HTTPS.", style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

internal fun visual085Matches(p: Provider, query: String): Boolean {
    val q = normalizedLabel(query).trim()
    return q.isEmpty() || normalizedLabel(p.title).contains(q) || normalizedLabel(p.home).contains(q)
}

/** Filtra por nome ou endereço; mantém o escolhido e “Outro site”; ordem do catálogo preservada. */
internal fun visual085FilterProviders(query: String, selected: Provider): List<Provider> =
    Provider.entries.filter { it == selected || it == Provider.CUSTOM || visual085Matches(it, query) }
