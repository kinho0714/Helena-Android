package br.com.helena

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Componentes compartilhados da laCreme. Todas as telas usam estes para pílulas, rótulos de seção,
// atalhos e estados vazios. Não guardam estado nem chamam lógica: só apresentação.

// Pílula de estado: cor de destaque com fundo de 14%.
@Composable
internal fun LaCremePill(label: String, color: Color) {
    Surface(shape = RoundedCornerShape(50), color = color.copy(alpha = .14f)) {
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 3.dp), style = MaterialTheme.typography.labelSmall,
            color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Rótulo de seção: traço curto da cor de destaque seguido de texto em caixa-alta.
@Composable
internal fun LaCremeSectionLabel(text: String, accent: Color = Lavender) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(width = 18.dp, height = 2.dp).background(accent))
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = accent, fontWeight = FontWeight.SemiBold)
    }
}

// Atalho de ação: superfície tonal com ponto de identidade. Altura mínima de 48 dp para toque confortável.
@Composable
internal fun LaCremeShortcut(label: String, accent: Color, enabled: Boolean = true, onClick: () -> Unit,
    modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onClick, enabled = enabled, modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(50), color = scheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = if (enabled) .45f else .18f))) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (enabled) accent else accent.copy(alpha = .3f)))
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = .38f))
        }
    }
}

// Estado vazio: disco discreto, título e explicação curta. Sem ilustração decorativa.
@Composable
internal fun LaCremeEmptyState(title: String, body: String, accent: Color = Lavender) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(top = 28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(scheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
        }
        Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
