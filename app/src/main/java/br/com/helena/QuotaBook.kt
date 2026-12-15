package br.com.helena

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

internal const val WanQuotaKey = "wan-public"

internal data class QuotaReading(val limited: Boolean?, val detail: String, val time: Long = System.currentTimeMillis())

internal class QuotaBook(context: Context) {
    private val settings = context.getSharedPreferences("tab-quotas", Context.MODE_PRIVATE)

    fun record(id: String, reading: QuotaReading) {
        settings.edit().putString(id, JSONObject()
            .put("limited", reading.limited).put("detail", reading.detail).put("time", reading.time)
            .toString()).apply()
    }

    fun last(id: String): QuotaReading? = settings.getString(id, null)?.let {
        runCatching {
            val json = JSONObject(it)
            QuotaReading(json.opt("limited") as? Boolean, json.getString("detail"), json.getLong("time"))
        }.getOrNull()
    }

    fun forget(id: String) {
        settings.edit().remove(id).apply()
    }
}

private val RemainingQuota = Regex(
    """\b(?:\d+\s+(?:mensagens|requisições|gerações|créditos)\s+(?:restantes|disponíveis)|\d+\s+(?:messages|requests|generations|credits)\s+(?:left|remaining))\b""",
    RegexOption.IGNORE_CASE
)
private val QuotaReached = Regex(
    """(?:você (?:atingiu|excedeu).{0,50}limite|you(?:'ve| have) (?:reached|hit).{0,50}limit|rate limit exceeded|too many requests|cota (?:esgotada|excedida)|quota (?:exceeded|exhausted))""",
    RegexOption.IGNORE_CASE
)

internal fun visibleQuota(notices: List<String>): QuotaReading {
    for (raw in notices) {
        val text = raw.trim().replace(Regex("\\s+"), " ").take(260)
        if (QuotaReached.containsMatchIn(text)) return QuotaReading(true, text)
        val remaining = RemainingQuota.find(text)?.value ?: continue
        return QuotaReading(remaining.substringBefore(' ').toIntOrNull() == 0, text)
    }
    return QuotaReading(null, "Saldo não informado pela página")
}

@Composable
internal fun TabQuotaDialog(
    tabs: List<AccountTab>,
    selected: AccountTab?,
    supportsProfiles: Boolean,
    readings: Map<String, QuotaReading>,
    refreshing: Boolean,
    refresh: () -> Unit,
    close: () -> Unit
) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Cotas das abas") },
        text = {
            LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                item {
                    Text("Avisos que cada provedor mostrou na conta da aba. Abra a aba que quer consultar e atualize.")
                }
                items(tabs, key = { it.id }) { tab ->
                    HorizontalDivider()
                    val reading = readings[tab.id]
                    QuotaRow(
                        tab.label,
                        when {
                            !tab.usesInternalBrowser(supportsProfiles) -> "Sem leitura interna. Consulte a página do serviço."
                            reading == null -> "Ainda não consultada"
                            else -> reading.detail
                        },
                        reading
                    )
                }
                item {
                    HorizontalDivider()
                    val reading = readings[WanQuotaKey]
                    QuotaRow("Wan 2.2 · fila gratuita", reading?.detail ?: "Saldo individual indisponível", reading)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = refresh, enabled = !refreshing && selected?.usesInternalBrowser(supportsProfiles) == true) {
                Text(if (refreshing) "Consultando…" else "Atualizar aba atual")
            }
        },
        dismissButton = { TextButton(onClick = close) { Text("Fechar") } }
    )
}

@Composable
private fun QuotaRow(title: String, detail: String, reading: QuotaReading?) {
    Column {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(detail, color = if (reading?.limited == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        reading?.let {
            Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.time)),
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
