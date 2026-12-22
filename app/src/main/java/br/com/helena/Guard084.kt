package br.com.helena

import org.json.JSONArray
import org.json.JSONObject

// Classify full fields before clipping. Imported material never confers consent.
private val sensitive084 = Regex("""(?i)(?:\b(?:api[ _-]?key|access[ _-]?token|authorization|password|secret|cookie|client_secret)\s*["']?\s*[:=]\s*\S+|\bbearer\s+[^\s]{6,}|-----BEGIN [A-Z ]*PRIVATE KEY-----|\b(?:ghp_|github_pat_|sk-proj-)[\w-]{8,})""")
internal fun sensitiveField(s: String) = containsCredential(s) || sensitive084.containsMatchIn(s)
internal fun BrainNode.safeContext() = !sensitiveField(title) && !sensitiveField(body) && !sensitiveField(source)

internal fun unsafePayload(value: Any?): Boolean = when (value) {
    is JSONObject -> value.keys().asSequence().any { key ->
        val v = value.opt(key)
        (v is String && sensitiveField("$key: $v")) || unsafePayload(v)
    }
    is JSONArray -> (0 until value.length()).any { unsafePayload(value.opt(it)) }
    is String -> sensitiveField(value)
    else -> false
}
/** 004 · Onde o filtro encontrou um possível segredo. Só a categoria é mostrada; o conteúdo nunca. */
internal enum class CredentialOrigin(val where: String) {
    REQUEST("no seu pedido"), HISTORY("no histórico desta conversa"), PROJECT("nos trechos do projeto anexados"),
    MEMORY("na memória consultada"), CONTEXT("nas instruções e preferências enviadas junto")
}

internal class CredentialBlock(val origin: CredentialOrigin) : ApiFailure(
    "Envio bloqueado: possível senha, token ou chave ${origin.where}. Nada foi enviado." +
        if (origin == CredentialOrigin.REQUEST) " Remova o trecho e envie de novo." else " Você pode tentar só com o pedido, sem histórico, projeto ou memória.",
    ApiIssue.CONFIGURATION)

internal fun credentialOrigin(request: String, history: List<String>, reference: String?, memory: String?, instructions: String? = null): CredentialOrigin? = when {
    sensitiveField(request) -> CredentialOrigin.REQUEST
    history.any(::sensitiveField) -> CredentialOrigin.HISTORY
    reference != null && sensitiveField(reference) -> CredentialOrigin.PROJECT
    !memory.isNullOrBlank() && sensitiveField(memory) -> CredentialOrigin.MEMORY
    instructions != null && sensitiveField(instructions) -> CredentialOrigin.CONTEXT
    else -> null
}

internal fun requireSafePrompt(body: JSONObject) {
    if (unsafePayload(body)) throw ApiFailure("Envio bloqueado. Revise credenciais no pedido, histórico ou contexto.", ApiIssue.CONFIGURATION)
}

internal enum class RemoteStop(val text:String) {
    QUEUED("A ponte confirmou o cancelamento na fila."),
    REQUESTED("Interrupção solicitada. A execução externa ainda pode continuar."),
    FINISHED("A ponte informou que o trabalho já terminou. O cancelamento foi apenas local."),
    UNKNOWN("Cancelado localmente. Sem confirmação da ponte, a execução remota pode continuar.")
}
internal fun stopReceipt(task:String, response:McpCallOutcome):RemoteStop {
    val result = (response as? McpCallOutcome.Success)?.result ?: return RemoteStop.UNKNOWN
    val fields = result.structured ?: return RemoteStop.UNKNOWN
    if (fields.opt("tarefa") != task) return RemoteStop.UNKNOWN
    return when (fields.optString("situacao")) {
        "cancelado" -> if (!result.isError && fields.opt("pronto") == false) RemoteStop.QUEUED else RemoteStop.UNKNOWN
        "concluido" -> if (!result.isError && fields.opt("pronto") == true) RemoteStop.FINISHED else RemoteStop.UNKNOWN
        "incerto", "executando" -> RemoteStop.REQUESTED
        else -> RemoteStop.UNKNOWN
    }
}
