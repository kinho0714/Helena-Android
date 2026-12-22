package br.com.helena

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

// 0.8.4.1 · Codex: configurar uma vez por perfil e usar em vários projetos.
//
// Decisão (ver docs/0841/CODEX_PERFIS.md): um serviço local por perfil no Termux (control.js perfil …) atende todos os
// projetos. A confiança é criada uma vez por instalação e perfil, com um código de pareamento de uso único digitado no
// app; a chave do perfil chega cifrada e fica só no cofre do Android. Cada projeto usa um token derivado próprio
// (HMAC da chave do perfil com o ID do projeto) e o próprio endereço /p/<projeto>/mcp, com fila, sessões, recibos e destino
// separados. Antes de enviar qualquer token, o app desafia o serviço (/ola): só quem conhece a chave responde certo, então
// porta aberta ou identidade alegada não bastam. A porta é derivada da chave (nenhum número fixo no código), para o app
// reencontrar o serviço depois de reinício sem RUN_COMMAND. Perfis são independentes: chave, porta, CODEX_HOME e cota
// próprios; nada troca de conta sozinho. O modo por par da 0.8.4 (start <projeto> <perfil> + segredo do arquivo) continua.

internal const val CodexPairAlphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
internal val CodexInstance = Regex("""[a-f0-9]{24}""")
private val Hex64 = Regex("""[a-f0-9]{64}""")

/** Código digitado: PORTA-XXXXX-XXXXX. Aceita espaços, minúsculas, O→0 e I/L→1. */
internal data class CodexPairCode(val port: Int, val secret: String)

internal fun parseCodexPairCode(text: String): CodexPairCode? {
    val parts = text.trim().split('-', ' ').filter { it.isNotBlank() }
    if (parts.size < 2) return null
    val port = parts.first().toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
    val secret = parts.drop(1).joinToString("").uppercase().replace('O', '0').replace('I', '1').replace('L', '1')
    if (secret.length != 10 || secret.any { it !in CodexPairAlphabet }) return null
    return CodexPairCode(port, secret)
}

internal fun hmac(key: ByteArray, data: String): ByteArray = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key, "HmacSHA256")); doFinal(data.toByteArray(Charsets.UTF_8))
}
internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
private fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
internal fun randomHex(bytes: Int): String = ByteArray(bytes).also(SecureRandom()::nextBytes).hex()
private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

/** Chave do perfil (64 hex) → token de um projeto. O token de A não abre B nem revela a chave. */
internal fun codexProjectToken(master: String, profile: String, project: String): String {
    require(Hex64.matches(master) && CodexBridgeId.matches(profile) && CodexBridgeId.matches(project))
    return hmac(unhex(master), "helena-projeto-v1|$profile|$project").hex()
}

/** Portas candidatas do serviço do perfil, derivadas da chave (mesma conta do service.js). */
internal fun codexProfilePorts(master: String, profile: String): List<Int> = (0..3).map { k ->
    val h = hmac(unhex(master), "helena-porta-v1|$profile|$k")
    val v = ((h[0].toLong() and 0xff) shl 24) or ((h[1].toLong() and 0xff) shl 16) or ((h[2].toLong() and 0xff) shl 8) or (h[3].toLong() and 0xff)
    20000 + (v % 40000).toInt()
}

/** Base do serviço do perfil: http://127.0.0.1:PORTA/ — sem usuário, consulta, fragmento ou outro host. */
internal fun codexProfileBaseIssue(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return "endereço ilegível"
    if (uri.scheme != "http" || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return "endereço fora do formato"
    if (uri.host != "127.0.0.1") return "o serviço só pode escutar em 127.0.0.1"
    if (uri.port !in 1024..65535) return "porta inválida"
    if (uri.rawPath != "/" && uri.rawPath.isNotEmpty()) return "use só http://127.0.0.1:PORTA/"
    return null
}
internal fun codexProfileBase(port: Int) = "http://127.0.0.1:$port/"
internal fun codexProjectEndpoint(base: String, project: String): String {
    require(codexProfileBaseIssue(base) == null && CodexBridgeId.matches(project))
    return base.trimEnd('/') + "/p/$project/mcp"
}
internal fun codexPortOf(base: String): Int? = runCatching { URI(base).port }.getOrNull()?.takeIf { it in 1024..65535 }

/** Resposta de /ola conferida: perfil, projeto e instância pedidos, destino do próprio projeto e prova com a chave. */
internal data class CodexHello(val instance: String, val destino: String)

internal fun parseCodexHello(body: JSONObject?, master: String, profile: String, project: String, challenge: String): CodexHello? {
    val j = body ?: return null
    if (j.opt("v") != 1 || j.opt("perfil") != profile || j.opt("projeto") != project) return null
    val instance = (j.opt("instancia") as? String)?.takeIf(CodexInstance::matches) ?: return null
    val destino = j.opt("destino") as? String ?: return null
    if (destino != "$project-$instance") return null
    val mac = j.opt("mac") as? String ?: return null
    val expected = hmac(unhex(master), "helena-ola-v1|$profile|$project|$challenge|$instance").hex()
    return if (same(mac, expected)) CodexHello(instance, destino) else null
}

/** Etapa 2 do pareamento: chave derivada do código (que nunca trafega), prova do app e da ponte, chave cifrada. */
internal class CodexPairing(private val code: CodexPairCode, private val profile: String, val clientNonce: String = randomHex(16)) {
    private fun key(instance: String, sn: String) = hmac(code.secret.toByteArray(Charsets.US_ASCII), "helena-parear-v1|$profile|$instance|$clientNonce|$sn")
    fun firstBody(): JSONObject = JSONObject().put("perfil", profile).put("cn", clientNonce)
    fun secondBody(first: JSONObject): JSONObject? {
        val instance = (first.opt("instancia") as? String)?.takeIf(CodexInstance::matches) ?: return null
        val sn = (first.opt("sn") as? String)?.takeIf { Regex("[a-f0-9]{32}").matches(it) } ?: return null
        if (first.opt("v") != 1 || first.opt("perfil") != profile) return null
        return JSONObject().put("perfil", profile).put("cn", clientNonce).put("sn", sn).put("prova", hmac(key(instance, sn), "cliente").hex())
    }
    /** Devolve a chave do perfil (64 hex) só se a prova da ponte e a cifra autenticada conferem. */
    fun master(first: JSONObject, second: JSONObject): String? = runCatching {
        val instance = first.getString("instancia"); val sn = first.getString("sn")
        if (second.opt("v") != 1 || second.opt("perfil") != profile || second.opt("instancia") != instance) return null
        val k = key(instance, sn)
        if (!same(second.getString("prova"), hmac(k, "servidor").hex())) return null
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(hmac(k, "chave"), "AES"), GCMParameterSpec(128, Base64.getDecoder().decode(second.getString("iv"))))
        c.updateAAD("helena-parear-v1|$profile|$instance".toByteArray())
        c.doFinal(Base64.getDecoder().decode(second.getString("ct"))).hex().takeIf(Hex64::matches)
    }.getOrNull()
}

/** POST JSON só em loopback, sem proxy nem redirecionamento, tempo curto. Nunca leva token. */
internal fun loopbackPost(url: String, body: JSONObject, timeoutMs: Int = 4000): Pair<Int, JSONObject?> {
    val u = URL(url)
    require(u.protocol == "http" && u.host == "127.0.0.1") { "Somente 127.0.0.1." }
    val c = u.openConnection(Proxy.NO_PROXY) as HttpURLConnection
    return try {
        c.instanceFollowRedirects = false
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.requestMethod = "POST"; c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val status = c.responseCode
        val text = if (status == 200) c.inputStream.use { s -> val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(1024); var n = 0
            while (out.size() < 4096 && s.read(buf).also { n = it } > 0) out.write(buf, 0, n); out.toByteArray().toString(Charsets.UTF_8) } else null
        status to text?.let { runCatching { JSONObject(it) }.getOrNull() }
    } finally { c.disconnect() }
}

// ---- Registro: perfis ligados e projetos autorizados ---------------------------------------------------------------

internal enum class CodexLinkState(val title: String) {
    UNPAIRED("Não configurado"), PAIRED("Configurado"), ONLINE("Conectado"), OFFLINE("Serviço não encontrado"), ERROR("Erro")
}

/** Ligação do app com o serviço de um perfil. Sem segredo: a chave fica só no cofre do Android. */
internal data class CodexLink(
    val profile: String,
    val base: String? = null,
    val instance: String? = null,
    val state: CodexLinkState = CodexLinkState.UNPAIRED,
    val note: String? = null,
    val updated: Long = 0
) {
    val paired get() = state != CodexLinkState.UNPAIRED
    fun encode(): JSONObject = JSONObject().put("profile", profile).put("base", base).put("instance", instance).put("state", state.name)
        .put("note", note).put("updated", updated)
    companion object {
        fun decode(j: JSONObject): CodexLink {
            fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).takeIf(String::isNotEmpty)
            return CodexLink(j.getString("profile").also { require(CodexBridgeId.matches(it)) }, opt("base")?.takeIf { codexProfileBaseIssue(it) == null },
                opt("instance")?.takeIf(CodexInstance::matches), runCatching { CodexLinkState.valueOf(j.getString("state")) }.getOrDefault(CodexLinkState.UNPAIRED),
                opt("note")?.take(300), j.optLong("updated"))
        }
    }
}

/** Primeira autorização de um perfil num projeto: registrada uma vez, revogável por projeto. */
internal fun authorizeProfile(state: CodexState, projectId: String, profile: String): CodexState =
    state.copy(authorized = state.authorized + (projectId to (state.authorized[projectId].orEmpty() + profile)))

internal fun revokeProjectProfile(state: CodexState, projectId: String, profile: String): CodexState {
    val left = state.authorized[projectId].orEmpty() - profile
    return state.copy(authorized = if (left.isEmpty()) state.authorized - projectId else state.authorized + (projectId to left),
        direct = state.direct.filterNot { it.projectId == projectId && it.profile == profile },
        manualApprovals = state.manualApprovals - "$projectId/$profile")
}

/** Resumo de uma frase do perfil neste projeto + a próxima ação única. */
internal data class CodexSummary(val title: String, val detail: String, val action: CodexAction?)
internal enum class CodexAction(val label: String) { PAIR("Conectar Codex"), CONNECT("Usar neste projeto"), RECONNECT("Reconectar"), VERIFY("Verificar agora") }

internal fun codexSummary(link: CodexLink?, channel: CodexChannel?, authorized: Boolean, nickname: String): CodexSummary = when {
    link == null || !link.paired -> CodexSummary("Codex ainda não configurado",
        "Configure uma vez a conta $nickname. Depois ela fica disponível para qualquer projeto que você autorizar.", CodexAction.PAIR)
    link.state == CodexLinkState.OFFLINE -> CodexSummary("Serviço do Codex não encontrado",
        link.note ?: "Confira o serviço no Termux e toque em Reconectar.", CodexAction.RECONNECT)
    link.state == CodexLinkState.ERROR -> CodexSummary("Serviço sem verificação", link.note ?: "Confira o pareamento.", CodexAction.RECONNECT)
    channel?.usable == true && channel.status?.auth == CodexAuth.NO ->
        CodexSummary("Login necessário", "Ponte verificada. Entre no Codex pelo Termux e verifique novamente.", CodexAction.VERIFY)
    channel?.usable == true && channel.status?.auth == CodexAuth.UNKNOWN ->
        CodexSummary("Login não confirmado", "A ponte respondeu sem confirmar a conta.", CodexAction.VERIFY)
    channel?.usable == true && channel.status?.quota == CodexQuota.LIMIT ->
        CodexSummary("Limite de uso", "Aguarde a renovação da cota.", CodexAction.VERIFY)
    channel?.usable == true && authorized -> CodexSummary("Pronto neste projeto",
        "Peça com @codex no chat da Helena. Você confere texto, projeto e conta antes de cada envio.", null)
    !authorized -> CodexSummary("Conta $nickname configurada",
        "Autorize o uso neste projeto. Outros projetos continuam separados: tarefas, resultados e histórico não se misturam.", CodexAction.CONNECT)
    channel?.state == CodexChannelState.DIVERGENT || channel?.state == CodexChannelState.ERROR -> CodexSummary("Precisa de atenção",
        channel.note ?: "A verificação falhou. Nada foi enviado.", CodexAction.RECONNECT)
    else -> CodexSummary("Autorizado neste projeto", "Falta confirmar a conexão nesta sessão do app.", CodexAction.VERIFY)
}

// ---- 012 · Diagnóstico da permissão RUN_COMMAND (sem presumir causa) -------------------------------------------------

/** O que o próprio Android informa: Termux instalado, permissão registrada no sistema, pedida no manifesto e concedida. */
internal data class TermuxDiagnosis(val installed: Boolean, val defined: Boolean, val declared: Boolean, val granted: Boolean)
/** Resultado real do último pedido: concedida ou não e quanto tempo o retorno levou (sem diálogo, volta quase na hora). */
internal data class PermissionAttempt(val granted: Boolean, val elapsedMs: Long)
internal enum class TermuxPermissionKind { MISSING, NOT_DEFINED, NOT_DECLARED, GRANTED, ASK, NO_DIALOG, DENIED }
internal data class TermuxPermissionAdvice(val kind: TermuxPermissionKind, val text: String)

internal fun termuxPermissionAdvice(d: TermuxDiagnosis, attempt: PermissionAttempt?): TermuxPermissionAdvice = when {
    !d.installed -> TermuxPermissionAdvice(TermuxPermissionKind.MISSING, "Termux não encontrado neste aparelho. A conexão por código também depende do Termux com a ponte.")
    d.granted -> TermuxPermissionAdvice(TermuxPermissionKind.GRANTED, "Concedida. A laCreme pode iniciar o serviço do Codex no Termux por você (o Termux também exige allow-external-apps=true).")
    !d.declared -> TermuxPermissionAdvice(TermuxPermissionKind.NOT_DECLARED, "Esta compilação não pede a permissão. Use o código de pareamento.")
    !d.defined -> TermuxPermissionAdvice(TermuxPermissionKind.NOT_DEFINED, "O Android não tem registrada a permissão “Executar comandos no Termux” agora, então não há o que conceder. " +
        "Não é necessária: o código de pareamento funciona sem ela.")
    attempt == null -> TermuxPermissionAdvice(TermuxPermissionKind.ASK, "Não concedida. É opcional: serve só para a laCreme iniciar o serviço no Termux por você.")
    attempt.elapsedMs < 600 -> TermuxPermissionAdvice(TermuxPermissionKind.NO_DIALOG, "O Android respondeu “não concedida” em ${attempt.elapsedMs} ms, sem mostrar o pedido. " +
        "Se quiser concedê-la, abra os ajustes do app → Permissões (em aparelhos Samsung, pode estar em “Permissões adicionais”). Não é obrigatória.")
    else -> TermuxPermissionAdvice(TermuxPermissionKind.DENIED, "Não concedida. Nada muda na conexão por código. Para conceder depois, use os ajustes do app.")
}
