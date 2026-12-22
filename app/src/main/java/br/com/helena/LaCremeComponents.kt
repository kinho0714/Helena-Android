package br.com.helena

import android.annotation.SuppressLint

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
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

// ───────────── 0.8.1 · Componentes compartilhados da reformulação visual ─────────────
// Linha, título, ação principal, vazio, progresso, seletor e detalhe. Só apresentação: estado e callbacks
// continuam nas telas.

/** Título de página: serifado, com subtítulo curto opcional. Um por tela. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremePageTitle(title: String, subtitle: String? = null, modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        trailing()
    }
}

/** Cabeçalho de grupo numa lista agrupada (substitui grades de cartões iguais). */
@Composable
internal fun LaCremeGroupHeader(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().padding(start = 4.dp, top = 18.dp, bottom = 6.dp),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
}

/** Grupo de linhas sobre uma superfície única, com divisórias finas. */
@Composable
internal fun LaCremeGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(vertical = 4.dp), content = content)
    }
}

/**
 * Linha de lista: ícone opcional numa pastilha, título, apoio e um valor/estado à direita.
 * 56 dp de altura mínima; quebra texto em vez de cortar.
 */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeRow(title: String, supporting: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    accent: Color = Lavender, trailing: String? = null, trailingColor: Color? = null, enabled: Boolean = true,
    modifier: Modifier = Modifier, end: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    val scheme = MaterialTheme.colorScheme
    val base = modifier.fillMaxWidth().heightIn(min = 56.dp)
    Row((if (onClick != null) base.clip(RoundedCornerShape(16.dp)).clickableRow(enabled, onClick) else base)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(accent.copy(alpha = .14f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = if (enabled) accent else accent.copy(alpha = .4f), modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = .45f))
            supporting?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
        }
        trailing?.let {
            Spacer(Modifier.width(10.dp))
            Text(it, style = MaterialTheme.typography.labelMedium, color = trailingColor ?: scheme.onSurfaceVariant, maxLines = 1)
        }
        end?.let { Spacer(Modifier.width(8.dp)); it() }
    }
}

private fun Modifier.clickableRow(enabled: Boolean, onClick: () -> Unit) =
    this.then(Modifier.clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick))

/** Divisória interna de grupo, recuada para alinhar com o texto. */
@Composable
internal fun LaCremeDivider(inset: Boolean = true) {
    HorizontalDivider(Modifier.padding(start = if (inset) 64.dp else 14.dp, end = 14.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = .6f))
}

/** Ação principal de rodapé: um botão largo, fixo, com rótulo-verbo. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremePrimaryAction(label: String, onClick: () -> Unit, enabled: Boolean = true, modifier: Modifier = Modifier,
    note: String? = null) {
    Column(modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center, modifier = Modifier.padding(bottom = 8.dp)) }
        Button(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), shape = RoundedCornerShape(50)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Vazio com ação: diz o que fazer em seguida. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeEmpty(title: String, body: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    action: String? = null, onAction: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(scheme.primary.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, tint = scheme.primary) else Box(Modifier.size(10.dp).clip(CircleShape).background(scheme.primary))
        }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null && onAction != null) FilledTonalButton(onClick = onAction, modifier = Modifier.padding(top = 6.dp)) { Text(action) }
    }
}

/** Progresso com rótulo: determinado quando há fração, indeterminado quando não há (nunca inventa zero). */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeProgress(label: String, fraction: Float? = null, detail: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            detail?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (fraction != null) LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
        else LinearProgressIndicator(Modifier.fillMaxWidth().clip(RoundedCornerShape(50)))
    }
}

/** Seletor segmentado rolável (seções de uma área). Alvo de 48 dp; texto nunca cortado. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeSegments(labels: List<String>, selected: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Surface(onClick = { choose(i) }, shape = RoundedCornerShape(50), color = if (on) scheme.primary.copy(alpha = .18f) else Color.Transparent,
                modifier = Modifier.heightIn(min = 40.dp).semantics { this.selected = on }) {
                Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) scheme.primary else scheme.onSurfaceVariant, maxLines = 1)
                }
            }
        }
    }
}

/** Campo de busca em pílula. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeSearchField(value: String, change: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(value, change, modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(50),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(androidx.compose.material.icons.Icons.Outlined.Search, null) },
        trailingIcon = if (value.isNotEmpty()) ({ IconButton(onClick = { change("") }) {
            Icon(androidx.compose.material.icons.Icons.Outlined.Close, "Limpar busca") } }) else null,
        colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer))
}

/** Par rótulo/valor para telas de detalhe (custo, destino, permissão…). Valor desconhecido aparece como tal. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeDetail(label: String, value: String?, modifier: Modifier = Modifier, emphasis: Color? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.Top) {
        Text(label, Modifier.width(120.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value ?: "Não informado", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
            color = emphasis ?: if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
    }
}

/** Faixa de aviso (custo, privacidade, erro). Quebra linha e nunca cobre a ação. */
@SuppressLint("ModifierParameter") // ordem mantida para chamadas posicionais existentes
@Composable
internal fun LaCremeNotice(text: String, tone: Color = Creme, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = tone.copy(alpha = .10f),
        border = BorderStroke(1.dp, tone.copy(alpha = .28f))) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
            if (action != null && onAction != null) TextButton(onClick = onAction, contentPadding = PaddingValues(0.dp)) { Text(action, color = tone) }
        }
    }
}

/** 0.8.1 · Plural em português claro ("1 projeto", "3 projetos"), no lugar de "projeto(s)". */
internal fun plural(n: Int, one: String, many: String) = if (n == 1) "1 $one" else "$n $many"
