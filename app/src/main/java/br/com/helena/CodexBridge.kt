package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.time.Instant
import java.util.UUID

// 0.8.3 · Frente A · Canal “Codex via Termux”. Regras puras (sem Android), testáveis na JVM:
//  - controle do ciclo de vida da ponte pelo arquivo fixo $HOME/helena-bridge/control.js (contrato v1: start, status e stop
//    com argumentos separados, sem shell, uma linha JSON no stdout, sem token);
//  - correlação do retorno do Termux (nonce único, operação, projeto e perfil) e recusa de retorno forjado ou repetido;
//  - leitura estrita de estado_codex (conta, cota e observação), sem confundir uso de tokens com cota restante;
//  - perfis por identificador opaco com apelido local, um canal por projeto e perfil, sem misturar tarefas;
//  - roteamento do chat (“@codex …”, “Codex: …”, “peça ao Codex …”) e espera progressiva limitada das consultas.
// Nada aqui executa comando: o Android só aciona node + control.js com operações fixas (TermuxControl.kt).

internal const val CodexContractVersion = 1
internal const val CodexDefaultProfile = "default"
internal const val CodexMaxProfiles = 6
internal const val CodexMaxText = 3000
internal const val CodexIdPrefix = "codex"
internal val CodexBridgeId = Regex("""[A-Za-z0-9_-]{1,48}""")
internal val CodexDestinoPattern = Regex("""[A-Za-z0-9_-]{1,120}""")
internal val CodexTaskId = Regex("""[A-Za-z0-9_-]{1,64}""")
internal val CodexBridgeTools = setOf("iniciar", "consultar", "cancelar", "estado_codex")
internal const val CodexServerName = "helena-bridge"

/** Caminhos fixos no Termux (pacote com.termux). Nenhum vem de texto do usuário, do chat ou do servidor.
 * São caminhos do app Termux (RUN_COMMAND exige caminho absoluto), não do armazenamento da laCreme: SdCardPath não se aplica. */
@Suppress("SdCardPath")
internal object TermuxPaths {
    const val Package = "com.termux"
    const val Service = "com.termux.app.RunCommandService"
    const val Permission = "com.termux.permission.RUN_COMMAND"
    const val Home = "/data/data/com.termux/files/home"
    const val Node = "/data/data/com.termux/files/usr/bin/node"
    const val BridgeDir = "$Home/helena-bridge"
    const val Control = "$BridgeDir/control.js"
}

internal enum class ControlOp(val arg: String, val title: String, val profileScope: Boolean = false) {
    START("start", "Conectar"), STATUS("status", "Verificar"), STOP("stop", "Parar"),
    /** 0.8.4.1 · Serviço do perfil: iniciar/recuperar e abrir pareamento (o código volta só pelo retorno privado). */
    PROFILE_START("start", "Iniciar serviço do perfil", true), PROFILE_PAIR("parear", "Parear perfil", true)
}

/** Argumentos separados (argv) de node: o arquivo fixo, a operação fixa e dois IDs opacos já validados. Nunca prompt ou token. */
internal fun controlArguments(op: ControlOp, project: String, profile: String): List<String> {
    require(CodexBridgeId.matches(project)) { "Projeto inválido para a ponte." }
    require(CodexBridgeId.matches(profile)) { "Perfil inválido para a ponte." }
    if (op.profileScope) return listOf(TermuxPaths.Control, "perfil", op.arg, profile)
    return listOf(TermuxPaths.Control, op.arg, project, profile)
}

/** ID do projeto na ponte: o próprio ID do Workspace (UUID cabe em 1–48 ASCII). */
internal fun codexBridgeProject(projectId: String): String {
    require(CodexBridgeId.matches(projectId)) { "Projeto sem identificador compatível com a ponte." }
    return projectId
}

internal enum class ControlCode(val title: String, val guide: String) {
    NOT_INSTALLED("Ponte não instalada", "Exporte a ponte em Integrações e siga o README no Termux (pasta helena-bridge no HOME privado)."),
    LOGIN_REQUIRED("Login do Codex necessário", "Abra o Termux e faça o login do Codex nesse perfil. A laCreme nunca copia credenciais."),
    UNSUPPORTED("Não suportado", "Esta versão da ponte ou do Codex não oferece a operação. Atualize a ponte pelo README."),
    BUSY("Ocupada", "A ponte está trocando de estado. Espere alguns segundos e toque em Verificar."),
    INVALID("Pedido recusado", "A ponte recusou o projeto ou o perfil. Confira o identificador do perfil."),
    INTERNAL("Erro interno da ponte", "Abra o Termux e veja a mensagem local da ponte. Nada foi enviado ao Codex.");
    companion object { fun of(code: String) = entries.firstOrNull { it.name == code } }
}

/** Resposta de control.js já validada. Qualquer desvio do contrato vira [Invalid] (nunca sucesso). */
internal sealed interface ControlReply {
    data class Ready(val url: String, val destino: String, val instance: String, val bridgeVersion: String? = null) : ControlReply
    data class ProfileReady(val base: String, val instance: String, val code: String?, val bridgeVersion: String? = null) : ControlReply
    data object Stopped : ControlReply
    data class Error(val code: ControlCode) : ControlReply
    data class Invalid(val reason: String) : ControlReply
}

private val ProfileControlKeys = setOf("v", "ok", "state", "escopo", "profile", "url", "instance", "codigo", "code", "versao")
internal val BridgeVersionPattern = Regex("""\d+\.\d+\.\d+(?:\.\d+)?""")

/** 0.8.4.1 · Linha JSON de control.js perfil …: escopo, perfil pedido, base em loopback, instância e (só em parear) código. */
internal fun parseProfileControlReply(stdout: String?, op: ControlOp, profile: String): ControlReply {
    val text = stdout?.trim().orEmpty()
    if (text.isEmpty()) return ControlReply.Invalid("A ponte não respondeu nada.")
    if (text.length > 2048 || text.contains('\n') || text.contains('\r')) return ControlReply.Invalid("Resposta da ponte fora do formato.")
    val j = runCatching { JSONObject(text) }.getOrNull() ?: return ControlReply.Invalid("A resposta da ponte não é JSON válido.")
    if (j.keys().asSequence().any { it !in ProfileControlKeys }) return ControlReply.Invalid("Campo inesperado na resposta da ponte. Nada foi guardado.")
    if (j.opt("v") != CodexContractVersion) return ControlReply.Invalid("Versão de contrato da ponte incompatível. Atualize a ponte (ATUALIZAR_TERMUX).")
    if (j.opt("ok") == false) return ControlReply.Error(ControlCode.of(j.opt("code") as? String ?: "") ?: return ControlReply.Invalid("Código de erro desconhecido."))
    if (j.opt("ok") != true || j.opt("escopo") != "perfil" || j.opt("profile") != profile) return ControlReply.Invalid("A ponte respondeu por outro perfil ou escopo. Nada foi guardado.")
    if (j.opt("state") != "ready") return ControlReply.Invalid("O serviço do perfil não ficou pronto.")
    val base = (j.opt("url") as? String)?.takeIf { codexProfileBaseIssue(it) == null } ?: return ControlReply.Invalid("Endereço do serviço recusado.")
    val instance = (j.opt("instance") as? String)?.takeIf(CodexInstance::matches) ?: return ControlReply.Invalid("Instância fora do formato.")
    val code = j.opt("codigo") as? String
    if (op == ControlOp.PROFILE_PAIR && (code == null || parseCodexPairCode(code)?.port != codexPortOf(base))) return ControlReply.Invalid("Código de pareamento ausente ou de outra porta.")
    if (op != ControlOp.PROFILE_PAIR && code != null) return ControlReply.Invalid("Código de pareamento inesperado.")
    val versao = (j.opt("versao") as? String)?.takeIf(BridgeVersionPattern::matches)
    if (j.has("versao") && versao == null) return ControlReply.Invalid("Versão da ponte fora do formato.")
    return ControlReply.ProfileReady(base, instance, code, versao)
}

private val ControlKeys = setOf("v", "ok", "state", "project", "profile", "url", "destino", "instance", "code", "versao")

/** URL que a ponte pode anunciar: http://127.0.0.1:PORTA/mcp. Sem usuário, consulta, fragmento ou outro host. */
internal fun bridgeUrlIssue(url: String): String? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return "endereço ilegível"
    if (uri.scheme != "http" || uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return "endereço fora do formato"
    if (uri.host != "127.0.0.1") return "a ponte só pode escutar em 127.0.0.1"
    if (uri.port !in 1024..65535) return "porta inválida"
    // 0.8.4.1 · /mcp (par da 0.8.4) ou /p/<projeto>/mcp (serviço por perfil).
    if (uri.rawPath != "/mcp" && !Regex("/p/[A-Za-z0-9_-]{1,48}/mcp").matches(uri.rawPath)) return "caminho diferente de /mcp"
    return null
}

/**
 * Lê o stdout de control.js: exatamente uma linha JSON UTF-8 (até 2 KiB). Confere versão, operação, projeto e perfil
 * pedidos, URL em loopback, destino do próprio projeto e instância. Campos desconhecidos (ex.: token) recusam a resposta.
 */
internal fun parseControlReply(stdout: String?, op: ControlOp, project: String, profile: String): ControlReply {
    val text = stdout?.trim().orEmpty()
    if (text.isEmpty()) return ControlReply.Invalid("A ponte não respondeu nada.")
    if (text.length > 2048) return ControlReply.Invalid("Resposta da ponte grande demais.")
    if (text.contains('\n') || text.contains('\r')) return ControlReply.Invalid("A ponte respondeu mais de uma linha (logs no canal de resposta).")
    val j = runCatching { JSONObject(text) }.getOrNull() ?: return ControlReply.Invalid("A resposta da ponte não é JSON válido.")
    val unknown = j.keys().asSequence().filter { it !in ControlKeys }.toList()
    if (unknown.isNotEmpty()) return ControlReply.Invalid("Campo inesperado na resposta da ponte (${unknown.take(3).joinToString { it.take(20) }}). Nada foi guardado.")
    if (j.opt("v") != CodexContractVersion) return ControlReply.Invalid("Versão de contrato da ponte incompatível.")
    val ok = j.opt("ok") as? Boolean ?: return ControlReply.Invalid("Resposta sem ok.")
    val state = j.opt("state") as? String ?: return ControlReply.Invalid("Resposta sem state.")
    if (!ok) {
        if (state != "error") return ControlReply.Invalid("Falha sem state=error.")
        val code = ControlCode.of(j.opt("code") as? String ?: "") ?: return ControlReply.Invalid("Código de erro desconhecido.")
        return ControlReply.Error(code)
    }
    if (j.opt("project") != project || j.opt("profile") != profile)
        return ControlReply.Invalid("A ponte respondeu por outro projeto ou perfil. Nada foi guardado.")
    return when (state) {
        "stopped" -> if (op == ControlOp.STOP || op == ControlOp.STATUS) ControlReply.Stopped
            else ControlReply.Invalid("Conectar devolveu a ponte parada.")
        "ready" -> {
            if (op == ControlOp.STOP) return ControlReply.Invalid("Parar devolveu a ponte ativa.")
            val url = j.opt("url") as? String ?: return ControlReply.Invalid("Resposta sem url.")
            bridgeUrlIssue(url)?.let { return ControlReply.Invalid("Endereço recusado: $it.") }
            val destino = j.opt("destino") as? String ?: return ControlReply.Invalid("Resposta sem destino.")
            if (!Regex("""[A-Za-z0-9_-]{1,100}""").matches(destino) || !destino.startsWith("$project-"))
                return ControlReply.Invalid("Destino fora do formato do projeto.")
            val instance = j.opt("instance") as? String ?: return ControlReply.Invalid("Resposta sem instance.")
            if (!Regex("""[A-Za-z0-9_-]{1,64}""").matches(instance)) return ControlReply.Invalid("Instância fora do formato.")
            val versao = (j.opt("versao") as? String)?.takeIf(BridgeVersionPattern::matches)
            if (j.has("versao") && versao == null) return ControlReply.Invalid("Versão da ponte fora do formato.")
            ControlReply.Ready(url, destino, instance, versao)
        }
        else -> ControlReply.Invalid("Estado desconhecido da ponte.")
    }
}

// ---- Retorno do Termux --------------------------------------------------------------------------------------------

/** O que o Termux devolve no PendingIntent (bundle “result”). Lido no Android, interpretado aqui. */
internal data class TermuxRunResult(val stdout: String?, val stderrLength: Int, val exitCode: Int?, val err: Int?, val errmsg: String?)

/** Pedido de controle aguardando o retorno. Gravado antes de acionar o Termux; o retorno só vale para ele, uma vez. */
internal data class ControlRequest(val nonce: String, val op: ControlOp, val projectId: String, val profile: String, val created: Long) {
    fun encode(): JSONObject = JSONObject().put("nonce", nonce).put("op", op.name).put("project", projectId).put("profile", profile).put("created", created)
    companion object {
        fun decode(j: JSONObject) = ControlRequest(j.getString("nonce").also { require(ControlNonce.matches(it)) }, ControlOp.valueOf(j.getString("op")),
            j.getString("project").also(::requireOfficeId), j.getString("profile").also { require(CodexBridgeId.matches(it)) }, j.getLong("created"))
    }
}

internal val ControlNonce = Regex("""[a-f0-9]{32}""")

/** Endereço do retorno: lacreme-termux://result/<nonce>, igual ao extra gravado. Qualquer outra forma é ignorada. */
internal fun receiverNonce(scheme: String?, host: String?, path: List<String>, extra: String?): String? {
    if (scheme != "lacreme-termux" || host != "result" || path.size != 1) return null
    val nonce = path.single()
    return nonce.takeIf { it == extra && ControlNonce.matches(it) }
}
internal const val ControlReplyTimeout = 45_000L
internal fun newControlNonce(): String = UUID.randomUUID().toString().replace("-", "")

/** Resultado interpretado de uma operação de controle. */
internal sealed interface ControlOutcome {
    data class Done(val request: ControlRequest, val reply: ControlReply) : ControlOutcome
    /** Sem retorno confiável: o pedido pode ter rodado. Verificar (status), nunca repetir sozinho. */
    data class Unknown(val request: ControlRequest, val reason: String) : ControlOutcome
    data class Rejected(val reason: String) : ControlOutcome
    /** O Termux recusou antes de rodar (permissão, configuração): nada aconteceu na ponte. */
    data class NotRun(val request: ControlRequest, val guide: String) : ControlOutcome
}

/**
 * Correlaciona o retorno: o nonce vem no endereço do PendingIntent (imutável), precisa estar entre os pedidos abertos e
 * só é aceito uma vez. Operação e par conferidos de novo na linha JSON. Erros do Termux (permissão, allow-external-apps,
 * processo encerrado) viram orientação, nunca sucesso.
 */
internal fun correlateControl(open: List<ControlRequest>, nonce: String?, uriNonce: String?, result: TermuxRunResult?, now: Long): Pair<ControlOutcome, List<ControlRequest>> {
    if (nonce == null || uriNonce == null || nonce != uriNonce || !ControlNonce.matches(nonce))
        return ControlOutcome.Rejected("Retorno sem correlação válida: ignorado.") to open
    val request = open.firstOrNull { it.nonce == nonce } ?: return ControlOutcome.Rejected("Retorno desconhecido ou repetido: ignorado.") to open
    val rest = open - request
    if (now - request.created > 10 * 60_000) return ControlOutcome.Rejected("Retorno tardio demais: confira com Verificar.") to rest
    if (result == null) return ControlOutcome.Unknown(request, "O Termux não devolveu o resultado. Toque em Verificar.") to rest
    if (result.err != null && result.err != -1 && result.err != 0) {
        val why = mcpCleanText(result.errmsg.orEmpty(), 160)
        val guide = when {
            why.contains("allow-external-apps", true) -> "Ative allow-external-apps=true em ~/.termux/termux.properties e reabra o Termux."
            why.contains("permission", true) -> "Conceda a permissão Executar comandos no Termux para a laCreme, ou use o fluxo manual."
            else -> "O Termux não executou o pedido${if (why.isBlank()) "" else " ($why)"}. Use o fluxo manual ou tente Verificar."
        }
        return ControlOutcome.NotRun(request, guide) to rest
    }
    val reply = if (request.op.profileScope) parseProfileControlReply(result.stdout, request.op, request.profile)
        else parseControlReply(result.stdout, request.op, codexBridgeProject(request.projectId), request.profile)
    // Saída de erro sem JSON: o processo terminou sem a linha do contrato (encerrado, Node ausente).
    if (reply is ControlReply.Invalid && result.stdout.isNullOrBlank() && (result.exitCode ?: 0) != 0)
        return ControlOutcome.Unknown(request, "A ponte terminou sem resposta (código ${result.exitCode}). Confira Node e a pasta helena-bridge no Termux.") to rest
    return ControlOutcome.Done(request, reply) to rest
}

// ---- Disponibilidade do Termux no aparelho -------------------------------------------------------------------------

internal enum class TermuxReadiness(val title: String, val guide: String) {
    MISSING("Termux não encontrado", "Instale o Termux (F-Droid ou GitHub). Sem ele, a laCreme mostra o passo a passo manual e nada é executado."),
    NO_PERMISSION("Sem permissão para acionar o Termux", "Conceda “Executar comandos no Termux” só se quiser conectar daqui. Recusar mantém o fluxo manual."),
    HIDDEN("App em segundo plano", "Abra a laCreme na tela para conectar, verificar ou parar a ponte. Nada é acionado em segundo plano."),
    READY("Termux pronto para operações fixas", "A laCreme só aciona node control.js start/status/stop com projeto e perfil.")
}

internal fun termuxReadiness(installed: Boolean, permission: Boolean, visible: Boolean): TermuxReadiness = when {
    !installed -> TermuxReadiness.MISSING
    !permission -> TermuxReadiness.NO_PERMISSION
    !visible -> TermuxReadiness.HIDDEN
    else -> TermuxReadiness.READY
}

/** Passo a passo manual (sem permissão, sem Termux:API, sem automação viável). Texto fixo: nada copiado do servidor. */
internal fun codexManualSteps(projectId: String, profile: String): List<String> = listOf(
    "Em Integrações, toque em Exportar ponte e salve helena-bridge.zip.",
    "No Termux, extraia o ZIP no HOME privado (~/helena-bridge) e confira o código. Siga o README da ponte.",
    "Faça o login do Codex no Termux nesse perfil. A laCreme nunca recebe nem copia credenciais.",
    "Inicie: node ~/helena-bridge/control.js start ${codexBridgeProject(projectId)} $profile",
    "Volte aqui e toque em Verificar. No primeiro uso, faça o pareamento com o segredo do arquivo privado indicado no README.",
    "Para encerrar: node ~/helena-bridge/control.js stop ${codexBridgeProject(projectId)} $profile"
)

// ---- estado_codex ------------------------------------------------------------------------------------------------------

internal enum class CodexAuth(val key: String, val title: String) { YES("sim", "autenticado"), NO("nao", "login necessário"), UNKNOWN("desconhecido", "autenticação desconhecida") }
internal enum class CodexQuota(val key: String, val title: String) { AVAILABLE("disponivel", "cota disponível"), LIMIT("limite", "limite atingido"), UNKNOWN("desconhecida", "cota desconhecida") }

/** Estado da conta no executor. [usedPercent] e [resetAt] só quando a ponte informa; nunca deduzidos de tokens gastos. */
internal data class CodexStatus(val profile: String, val auth: CodexAuth, val quota: CodexQuota, val usedPercent: Int?, val resetAt: String?,
    val observedAt: String, val source: String, /** 0.8.5 · ponte atestou executor restrito verificado; ausente = false (fail-closed p/ envio direto). */
    val restricted: Boolean = false) {
    fun line(): String = buildString {
        append(auth.title); append(" · "); append(quota.title)
        usedPercent?.let { append(" · $it% usado") }
        resetAt?.let { append(" · reinicia ${it.take(16).replace('T', ' ')} UTC") }
        append(" · observado ${observedAt.take(16).replace('T', ' ')} UTC ($source)")
    }
    fun encode(): JSONObject = JSONObject().put("perfil", profile).put("autenticado", auth.key).put("cota", quota.key).put("observadoEm", observedAt)
        .put("origem", source).put("restrito", restricted).apply { usedPercent?.let { put("usadoPercentual", it) }; resetAt?.let { put("reinicioEm", it) } }
}

private fun isoUtc(value: Any?): String? = (value as? String)?.takeIf { it.length <= 40 && it.endsWith("Z") && runCatching { Instant.parse(it) }.isSuccess }

/** structuredContent de estado_codex: campos primitivos, valores fechados. Qualquer desvio → null (estado desconhecido). */
internal fun parseCodexStatus(structured: JSONObject?): CodexStatus? {
    val s = structured ?: return null
    val profile = (s.opt("perfil") as? String)?.takeIf(CodexBridgeId::matches) ?: return null
    val auth = CodexAuth.entries.firstOrNull { it.key == s.opt("autenticado") } ?: return null
    val quota = CodexQuota.entries.firstOrNull { it.key == s.opt("cota") } ?: return null
    val used = if (s.has("usadoPercentual")) (s.opt("usadoPercentual") as? Number)?.toDouble()?.takeIf { it in 0.0..100.0 }?.toInt() ?: return null else null
    val reset = if (s.has("reinicioEm")) isoUtc(s.opt("reinicioEm")) ?: return null else null
    val observed = isoUtc(s.opt("observadoEm")) ?: return null
    val source = (s.opt("origem") as? String)?.takeIf { it in setOf("app-server", "erro", "desconhecida") } ?: return null
    val restricted = if (s.has("restrito")) (s.opt("restrito") as? Boolean) ?: return null else false
    return CodexStatus(profile, auth, quota, used, reset, observed, source, restricted)
}

/**
 * Mensagem final do executor: content[0].text não vazio. JSON de controle, aviso “HELENA:” ou só a situação não contam
 * como resposta (o cliente usaria o JSON estruturado quando não há texto; aqui isso é recusado).
 */
internal fun bridgeFinalText(result: McpToolResult): String? {
    val t = result.text.trim()
    if (t.isEmpty() || helenaErrorCode(t) != null) return null
    if ((t.startsWith("{") || t.startsWith("[")) && runCatching { org.json.JSONTokener(t).nextValue() }.getOrNull().let { it is JSONObject || it is JSONArray }) return null
    if (t in setOf("fila", "executando", "concluido", "cancelado", "incerto", "indisponivel", "limite", "falhou")) return null
    return t
}

/** Erro sanitizado da ponte: “HELENA:CODIGO …”. */
internal fun helenaErrorCode(text: String?): String? = Regex("""^\s*HELENA:([A-Z_]{2,24})\b""").find(text.orEmpty())?.groupValues?.get(1)

// ---- Perfis e canais -------------------------------------------------------------------------------------------------

/** Perfil do Codex no Termux: identificador opaco (o mesmo do control.js) e apelido só local. Nunca e-mail ou conta real. */
internal data class CodexProfile(val id: String, val nickname: String) {
    fun encode(): JSONObject = JSONObject().put("id", id).put("nickname", nickname)
    companion object { fun decode(j: JSONObject) = CodexProfile(j.getString("id").also { require(CodexBridgeId.matches(it)) }, j.getString("nickname").take(40)) }
}

internal enum class CodexChannelState(val title: String) {
    OFF("Desconectado"), STARTING("Conectando"), READY("Conectado, falta verificar"), VERIFIED("Verificado"),
    STOPPED("Parado"), PAIRING("Pareamento necessário"), DIVERGENT("Divergência"), ERROR("Erro"), UNKNOWN("Conferir")
}

/** Um canal = um projeto + um perfil + um servidor MCP próprio (instância da ponte). Tarefas nunca passam de um canal a outro. */
internal data class CodexChannel(
    val projectId: String,
    val profile: String,
    val serverId: String? = null,
    val state: CodexChannelState = CodexChannelState.OFF,
    val url: String? = null,
    val destino: String? = null,
    val instance: String? = null,
    val note: String? = null,
    val status: CodexStatus? = null,
    val paired: Boolean = false,
    val updated: Long = 0,
    /** 0.8.4.1 · "perfil": canal do serviço por perfil (token derivado); null: par manual da 0.8.4. */
    val via: String? = null
) {
    val key get() = "$projectId/$profile"
    val usable get() = state == CodexChannelState.VERIFIED && serverId != null && paired
    fun encode(): JSONObject = JSONObject().put("project", projectId).put("profile", profile).put("server", serverId).put("state", state.name)
        .put("url", url).put("destino", destino).put("instance", instance).put("note", note).put("paired", paired).put("updated", updated)
        .put("via", via).apply { status?.let { put("status", it.encode()) } }
    companion object {
        fun decode(j: JSONObject): CodexChannel {
            fun opt(k: String) = if (j.isNull(k)) null else j.optString(k).takeIf(String::isNotEmpty)
            val url = opt("url")?.takeIf { bridgeUrlIssue(it) == null }
            // AUD-COD-03 · “verificado” vale só na sessão do app que verificou: ao recarregar, volta a “falta verificar”.
            val stored = runCatching { CodexChannelState.valueOf(j.getString("state")) }.getOrDefault(CodexChannelState.OFF)
            return CodexChannel(j.getString("project").also(::requireOfficeId), j.getString("profile").also { require(CodexBridgeId.matches(it)) },
                opt("server")?.also(::requireOfficeId), if (stored == CodexChannelState.VERIFIED) CodexChannelState.READY else stored,
                url, opt("destino"), opt("instance"), opt("note")?.take(300), parseCodexStatus(j.optJSONObject("status")), j.optBoolean("paired"), j.optLong("updated"),
                opt("via")?.takeIf { it == "perfil" })
        }
    }
}

/** 0.8.5 · Concessao de envio direto @codex: projeto+perfil, vinculada a destino/instancia/servidor/schema.
 * Qualquer mudanca de vinculo torna inelegivel (volta ao cartao manual). epoch invalida decisoes antigas. */
internal data class DirectGrant(val projectId: String, val profile: String, val epoch: Long, val destino: String,
    val instance: String?, val serverId: String, val schemaHash: String, val grantedAt: Long) {
    fun encode(): JSONObject = JSONObject().put("project", projectId).put("profile", profile).put("epoch", epoch)
        .put("destino", destino).put("instance", instance ?: JSONObject.NULL).put("server", serverId)
        .put("schema", schemaHash).put("grantedAt", grantedAt)
    companion object {
        fun decode(j: JSONObject): DirectGrant {
            val epoch = j.getLong("epoch"); require(epoch > 0)
            return DirectGrant(j.getString("project").also(::requireOfficeId),
                j.getString("profile").also { require(CodexBridgeId.matches(it)) }, epoch,
                j.getString("destino").takeIf { it.isNotEmpty() && it.length <= 100 } ?: error("destino"),
                if (j.isNull("instance")) null else j.getString("instance").take(64),
                j.getString("server").also(::requireOfficeId),
                j.getString("schema").takeIf { it.length in 16..128 } ?: error("schema"), j.optLong("grantedAt"))
        }
    }
}

/** Registro do canal: perfis, canais, perfil escolhido por projeto e pedidos de controle aguardando retorno. Sem segredos. */
internal data class CodexState(
    val profiles: List<CodexProfile> = listOf(CodexProfile(CodexDefaultProfile, "Conta principal")),
    val channels: List<CodexChannel> = emptyList(),
    val chosen: Map<String, String> = emptyMap(),
    val pending: List<ControlRequest> = emptyList(),
    /** 0.8.4.1 · Serviço de cada perfil (configurado uma vez) e perfis autorizados por projeto (um projeto pode ter vários). */
    val links: List<CodexLink> = emptyList(),
    val authorized: Map<String, Set<String>> = emptyMap(),
    /** 0.8.5 · Concessoes de envio direto e aprovacoes manuais ja feitas (projeto/perfil). */
    val direct: List<DirectGrant> = emptyList(),
    val manualApprovals: Set<String> = emptySet()
) {
    fun directGrant(projectId: String, profile: String) = direct.firstOrNull { it.projectId == projectId && it.profile == profile }
    fun withoutDirect(projectId: String, profile: String) =
        copy(direct = direct.filterNot { it.projectId == projectId && it.profile == profile })
    fun link(profile: String) = links.firstOrNull { it.profile == profile }
    fun putLink(link: CodexLink) = copy(links = links.filterNot { it.profile == link.profile } + link)
    fun isAuthorized(projectId: String, profile: String) = profile in authorized[projectId].orEmpty()
    fun profile(id: String) = profiles.firstOrNull { it.id == id }
    fun channel(projectId: String, profile: String) = channels.firstOrNull { it.projectId == projectId && it.profile == profile }
    fun chosenProfile(projectId: String) = chosen[projectId]?.takeIf { p -> profiles.any { it.id == p } } ?: CodexDefaultProfile
    fun put(channel: CodexChannel) = copy(channels = channels.filterNot { it.key == channel.key } + channel)
    fun encode(): JSONObject = JSONObject().put("format", "lacreme-codex").put("version", 1)
        .put("profiles", JSONArray(profiles.map(CodexProfile::encode))).put("channels", JSONArray(channels.map(CodexChannel::encode)))
        .put("chosen", JSONObject(chosen)).put("pending", JSONArray(pending.takeLast(8).map(ControlRequest::encode)))
        .put("links", JSONArray(links.map(CodexLink::encode)))
        .put("authorized", JSONObject().apply { authorized.forEach { (k, v) -> put(k, JSONArray(v.sorted())) } })
        .put("direct", JSONArray(direct.map(DirectGrant::encode)))
        .put("manualApprovals", JSONArray(manualApprovals.sorted()))
    companion object {
        fun decode(j: JSONObject): CodexState {
            require(j.optString("format") == "lacreme-codex" && j.optInt("version") == 1) { "Registro do Codex incompatível." }
            fun <T> list(k: String, f: (JSONObject) -> T) = (j.optJSONArray(k) ?: JSONArray()).let { a -> List(a.length()) { a.getJSONObject(it) } }
                .mapNotNull { runCatching { f(it) }.getOrNull() }
            val profiles = list("profiles", CodexProfile::decode).distinctBy { it.id }.take(CodexMaxProfiles)
            val chosen = (j.optJSONObject("chosen") ?: JSONObject()).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }
                .filter { (k, v) -> runCatching { requireOfficeId(k) }.isSuccess && CodexBridgeId.matches(v) }
            val authorized = (j.optJSONObject("authorized") ?: JSONObject()).let { o -> o.keys().asSequence().associateWith { k ->
                val a = o.optJSONArray(k) ?: JSONArray(); List(a.length()) { a.optString(it) }.filter(CodexBridgeId::matches).toSet() } }
                .filter { (k, v) -> v.isNotEmpty() && runCatching { requireOfficeId(k) }.isSuccess }
            val kept = profiles.ifEmpty { CodexState().profiles }
            val auth = authorized.mapValues { (_, v) -> v.filter { p -> kept.any { it.id == p } }.toSet() }.filterValues { it.isNotEmpty() }
            // Concessao so vale com perfil existente e projeto ainda autorizado; registro malformado cai sozinho.
            val direct = list("direct", DirectGrant::decode).distinctBy { it.projectId + "/" + it.profile }
                .filter { g -> kept.any { it.id == g.profile } && g.profile in auth[g.projectId].orEmpty() }
            val manual = (j.optJSONArray("manualApprovals") ?: JSONArray()).let { a -> List(a.length()) { a.optString(it) } }
                .filter { entry ->
                    val parts = entry.split("/")
                    parts.size == 2 && runCatching { requireOfficeId(parts[0]) }.isSuccess &&
                        kept.any { it.id == parts[1] } && parts[1] in auth[parts[0]].orEmpty()
                }.toSet()
            return CodexState(kept, list("channels", CodexChannel::decode).distinctBy { it.key }, chosen,
                list("pending", ControlRequest::decode), list("links", CodexLink::decode).distinctBy { it.profile }.filter { l -> kept.any { it.id == l.profile } },
                auth, direct, manual)
        }
    }
}

internal class CodexStore(private val directory: File) {
    private val file = File(directory, "codex-v1.json")
    /** AUD-PER-03 · Arquivo corrompido nao vira estado vazio sobrescrito: quarentena uma vez e save recusado. */
    @Volatile var corrupt: Boolean = false
        private set
    private var quarantined = false
    @Synchronized fun load(): CodexState {
        if (!file.isFile) return CodexState()
        return runCatching { CodexState.decode(JSONObject(readBrainBytes(file, 256 * 1024).toString(Charsets.UTF_8))).copy(direct = emptyList()) }
            .getOrElse {
                corrupt = true
                if (!quarantined) {
                    quarantined = true
                    runCatching {
                        val quarantine = File(directory, "codex-v1.json.corrupt-" + System.currentTimeMillis())
                        if (!quarantine.exists()) file.copyTo(quarantine)
                    }
                }
                CodexState()
            }
    }
    @Synchronized fun save(state: CodexState) {
        check(!corrupt) { "Registro do Codex corrompido foi preservado em quarentena; nada foi sobrescrito." }
        directory.mkdirs()
        // Consentimento é de sessão. Mesmo uma gravação antiga nunca restaura o envio.
        val bytes = state.copy(direct = emptyList()).encode().toString().toByteArray()
        require(bytes.size <= 256 * 1024)
        writeBrainFile(file, bytes)
    }
}

/** Novo perfil: identificador opaco ASCII (o mesmo usado no Termux) e apelido local. Sem e-mail, sem credencial. */
internal fun addCodexProfile(state: CodexState, id: String, nickname: String): Pair<CodexState?, String?> {
    val clean = id.trim()
    if (!CodexBridgeId.matches(clean)) return null to "Use de 1 a 48 letras ASCII, números, hífen ou sublinhado no identificador."
    if (state.profiles.any { it.id == clean }) return null to "Este perfil já existe."
    if (state.profiles.size >= CodexMaxProfiles) return null to "Use até $CodexMaxProfiles perfis."
    val nick = nickname.trim().filterNot(Char::isISOControl).take(40).ifBlank { clean }
    if (nick.contains('@') || containsCredential(nick)) return null to "Use um apelido local, sem e-mail ou credencial."
    return state.copy(profiles = state.profiles + CodexProfile(clean, nick)) to null
}

/** Remover perfil: só sem canal ativo. Tarefas registradas continuam nos fluxos (não migram para outro perfil). */
internal fun removeCodexProfile(state: CodexState, id: String): Pair<CodexState?, String?> {
    if (id == CodexDefaultProfile) return null to "O perfil padrão não pode ser removido."
    if (state.channels.any { it.profile == id && it.state in setOf(CodexChannelState.READY, CodexChannelState.VERIFIED, CodexChannelState.STARTING) })
        return null to "Pare o canal deste perfil antes de removê-lo."
    return state.copy(profiles = state.profiles.filterNot { it.id == id }, channels = state.channels.filterNot { it.profile == id },
        chosen = state.chosen.filterValues { it != id }, links = state.links.filterNot { it.profile == id },
        authorized = state.authorized.mapValues { (_, v) -> v - id }.filterValues { it.isNotEmpty() },
        direct = state.direct.filterNot { it.profile == id },
        manualApprovals = state.manualApprovals.filterNot { it.endsWith("/" + id) }.toSet()) to null
}

/**
 * Verificação do par depois de tools/list e estado_codex: servidor da ponte, ferramentas do contrato, destino anunciado
 * igual ao do control.js e conta (perfil) igual à pedida. Devolve o motivo do bloqueio, ou null.
 */
internal fun codexVerifyIssue(channel: CodexChannel, serverName: String?, tools: List<McpTool>, status: CodexStatus?): String? {
    if (serverName != CodexServerName) return "O servidor em ${channel.url ?: "—"} não se identificou como a ponte da Helena."
    val missing = CodexBridgeTools - tools.map { it.name }.toSet()
    if (missing.isNotEmpty()) return "A ponte não oferece ${missing.sorted().joinToString()}. Atualize a ponte (versão com Codex)."
    val destino = channel.destino?.takeIf { CodexDestinoPattern.matches(it) }
        ?: return "Destino desconhecido: conecte pelo Termux (control.js status) para saber o destino desta instância. Nada será enviado."
    // O contrato não exige enum no esquema; se a ponte anunciar um, ele precisa ser exatamente o destino desta instância.
    val enums = tools.filter { it.name in CodexBridgeTools }.mapNotNull { t -> runCatching { JSONObject(t.inputSchema).getJSONObject("properties")
        .getJSONObject("destino").optJSONArray("enum")?.let { a -> List(a.length(), a::getString) } }.getOrNull() }
    if (enums.any { it != listOf(destino) }) return "Divergência de endpoint: o destino anunciado não é o desta instância. Nada será enviado. Toque em Verificar ou reconecte."
    if (status == null) return "estado_codex não respondeu no formato do contrato. Nada será enviado."
    if (status.profile != channel.profile) return "Divergência de conta: a ponte respondeu pelo perfil “${status.profile}”, não “${channel.profile}”. Nada será enviado."
    return null
}

// ---- Chat -------------------------------------------------------------------------------------------------------------

internal data class CodexAsk(val profile: String?, val text: String,
    /** 0.8.5 · true somente para "@codex[/perfil]" digitado; seletor armado, "Codex:" e frase natural = false. */
    val explicit: Boolean = false)

private val CodexLead = Regex("""^\s*(?:@codex(?:/([A-Za-z0-9_-]{1,48}))?[\s,:]+|codex(?:/([A-Za-z0-9_-]{1,48}))?\s*:\s*|(?:helena[\s,]+)?(?:pe[çc]a|pergunte|mande|envie|delegue)\s+(?:ao|para o|pro)\s+codex(?:/([A-Za-z0-9_-]{1,48}))?[\s,:]+(?:que\s+)?)""", RegexOption.IGNORE_CASE)

/** “@codex …”, “@codex/trabalho …”, “Codex: …”, “peça ao Codex …”. Texto entre aspas não é ordem; o resto é conversa comum. */
internal fun codexAsk(text: String): CodexAsk? {
    val m = CodexLead.find(text) ?: return null
    val body = text.substring(m.range.last + 1).trim()
    if (body.isEmpty()) return null
    val profile = m.groupValues.drop(1).firstOrNull { it.isNotEmpty() }
    val explicit = text.trimStart().startsWith("@codex", ignoreCase = true)
    return CodexAsk(profile, body, explicit)
}

/** Texto aprovado: 1–3000 caracteres, sem só espaços, sem credencial. Nunca cortado em silêncio. */
internal fun codexTextIssue(text: String): String? = when {
    text.isBlank() -> "Escreva o pedido para o Codex."
    text.length > CodexMaxText -> "O pedido tem ${text.length} caracteres; o limite do contrato é $CodexMaxText. Encurte (nada é cortado em silêncio)."
    containsCredential(text) -> "Remova senhas, tokens ou chaves do pedido antes de enviar ao Codex."
    else -> null
}

internal fun newCodexTaskId(): String = "hx-" + UUID.randomUUID().toString()

/** Prazo das consultas automáticas cobertas pela aprovação. */
internal const val CodexFollowWindow = 10 * 60_000L
/** Espera progressiva entre consultas (s): limitada, sem recriar a sessão. */
internal val CodexPollDelays = listOf(2, 3, 5, 8, 13, 20, 30)
internal fun codexPollDelay(polls: Int): Long = CodexPollDelays[polls.coerceIn(0, CodexPollDelays.lastIndex)] * 1000L

internal fun codexStepLabel(profile: CodexProfile) = "Codex · ${profile.nickname} (executor delegado via Termux)"

internal fun CodexState.directReady(project: String, profileId: String, schema: String?): Boolean {
    val c = channel(project, profileId) ?: return false
    val status = c.status ?: return false
    return profile(profileId) != null && chosenProfile(project) == profileId && isAuthorized(project, profileId) &&
        "$project/$profileId" in manualApprovals && c.usable && !c.destino.isNullOrBlank() &&
        !c.instance.isNullOrBlank() && !c.serverId.isNullOrBlank() && !schema.isNullOrBlank() &&
        status.profile == profileId && status.restricted && status.auth == CodexAuth.YES && status.quota != CodexQuota.LIMIT
}

// Só texto simples. Sinais de arquivos, publicação ou operação financeira pedem revisão.
private val review085 = Regex("""(?i)\b(?:anex\w*|arquivos?|uploads?|imagens?|imagem|fotos?|pdf|zip|documentos?|pagar|comprar|custo|publ\w*|deploy|apagar|excluir|deletar|remover|outro projeto|outra conta)\b|content://|file://|https?://|@codex|\S+\.(?:md|txt|apk|png|jpg|mp4|csv|json|kt)\b""")
internal fun directText085(ask: CodexAsk, hasAttachment: Boolean = false) =
    ask.explicit && !hasAttachment && ask.text.isNotBlank() && !sensitiveField(ask.text) && !review085.containsMatchIn(ask.text)

internal val WorkflowRun.needsCodexReview085: Boolean get() = planPending ||
    (state.open && codexStage && steps.first().state == WorkflowStepState.APPROVAL && (steps.first().attempts.isEmpty() || steps.first().fingerprint != null))
