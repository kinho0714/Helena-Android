package br.com.helena

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

// 0.8.3 · Frente A · Canal Codex no Android. Liga o controlador do Termux, o cofre de integrações, o motor de fluxos
// (fonte de verdade das tarefas) e o chat. Regras:
//  - conta mostrada só por apelido local; perfil = identificador opaco do control.js; um canal por projeto e perfil;
//  - verificação real (servidor, ferramentas, destino, conta) antes de qualquer envio; divergência bloqueia;
//  - iniciar uma vez, depois de você aprovar os dados exatos; consultas só desta tarefa, na mesma sessão MCP, com espera
//    progressiva até o prazo mostrado; reaberto o app, a sessão original não existe mais: conferência, nunca reenvio;
//  - limite vira aviso com “esperar”: não troca de conta nem usa outro executor pago.

internal class CodexRunner(directory: File, private val context: Context, private val chat: HelenaChat, private val scope: CoroutineScope) {
    private val store = CodexStore(directory)
    private val termux by lazy { TermuxControl(context) }

    var state by mutableStateOf(CodexState())
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    /** Perfil escolhido no chat por conversa (projeto/conversa → perfil): só o próximo pedido vai ao Codex. */
    val selection = R4CodexSelection()
    /** App visível: só assim o Termux é acionado. */
    @Volatile var visible = false
        private set

    /** Execuções acompanhadas neste processo → sessão MCP usada no iniciar. Fora daqui não há como consultar com segurança. */
    private val live = ConcurrentHashMap<String, String>()
    private val polls = ConcurrentHashMap<String, Job>()
    /** 0.8.5 · Envio direto: epochs revogados nesta sessao e intencoes ja transmitindo (fencing). */
    private val reportedVersions = androidx.compose.runtime.mutableStateMapOf<String, String>()
    fun reportedVersion(instance: String?) = instance?.let { reportedVersions[it] }
    private fun rememberVersion(instance: String, version: String?) {
        if (version == null) reportedVersions.remove(instance) else reportedVersions[instance] = version
    }
    private val directMutex = Mutex()
    private val revokedEpochs = ConcurrentHashMap.newKeySet<Long>()
    private val revokedPairs = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    private val transmitting = ConcurrentHashMap.newKeySet<String>()
    private val epochCounter = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())

    fun foreground() { visible = true; scope.launch { runCatching { load(); chat.integrations.load(); refreshLinks(); revalidate() } } }
    fun background() { visible = false; stamps.clear() }

    suspend fun load() {
        if (loaded) return
        var s = withContext(Dispatchers.IO) { store.load() }
        // Retornos do Termux que chegaram com o app fechado: só valem para pedidos gravados (nonce), uma vez.
        val inbox = withContext(Dispatchers.IO) { TermuxInbox.drain(context) }
        loaded = true
        state = s
        for ((nonce, result) in inbox) {
            val (outcome, rest) = correlateControl(state.pending, nonce, nonce, result, System.currentTimeMillis())
            state = state.copy(pending = rest)
            applyControl(outcome)
        }
        // Pedidos sem retorno: o canal fica para conferir (Verificar), nunca é repetido.
        s = state
        if (s.pending.isNotEmpty()) {
            s = s.copy(pending = emptyList(), channels = s.channels.map { ch ->
                if (s.pending.any { it.projectId == ch.projectId && it.profile == ch.profile })
                    ch.copy(state = CodexChannelState.UNKNOWN, note = "Uma operação ficou sem retorno quando o app fechou. Toque em Verificar.") else ch })
        }
        if (store.corrupt) {
            message = "O registro do Codex estava corrompido e foi preservado em quarentena; nada foi sobrescrito. " +
                "Reconfigure os perfis ou restaure o backup."
            state = s
        } else save(s)
    }

    private suspend fun save(next: CodexState) {
        withContext(Dispatchers.IO) { store.save(next) }
        state = next
    }

    private fun act(block: suspend () -> String?) {
        if (busy) { message = "Outra ação do Codex está em andamento."; return }
        busy = true
        scope.launch {
            try { load(); chat.integrations.load(); block()?.let { message = it } }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { message = e.message ?: "Falha no canal Codex." }
            finally { busy = false }
        }
    }

    fun readiness(): TermuxReadiness = termuxReadiness(termux.installed(), termux.permitted(), visible)
    fun termuxDiagnosis(): TermuxDiagnosis = termux.diagnosis()
    fun profileOf(id: String) = state.profile(id)
    fun channel(projectId: String, profile: String) = state.channel(projectId, profile)

    private fun projectTitle(projectId: String) = chat.projects.firstOrNull { it.id == projectId }?.title ?: "projeto"

    private suspend fun putChannel(ch: CodexChannel) = save(state.put(ch.copy(updated = System.currentTimeMillis())))

    // ---- Controle (Termux) -------------------------------------------------------------------------------------------

    /** Conectar, Verificar ou Parar pelo Termux. Só com a laCreme visível e a permissão concedida; senão, fluxo manual. */
    fun control(projectId: String, profile: String, op: ControlOp) = act {
        val ready = readiness()
        if (ready != TermuxReadiness.READY) return@act "${ready.title}. ${ready.guide}"
        if (op == ControlOp.STOP && liveRuns(projectId, profile).isNotEmpty())
            return@act "Há tarefa do Codex aguardando resposta neste canal. Cancele a tarefa antes de parar (parar não desfaz o envio)."
        val request = ControlRequest(newControlNonce(), op, projectId, profile, System.currentTimeMillis())
        val before = channel(projectId, profile) ?: CodexChannel(projectId, profile)
        // Grava o pedido antes de acionar: um retorno com o app recriado ainda encontra o pedido pelo nonce.
        save(state.copy(pending = state.pending + request).put(before.copy(state = if (op == ControlOp.START) CodexChannelState.STARTING else before.state)))
        val raw = termux.run(request)
        raw.exceptionOrNull()?.let { e ->
            save(state.copy(pending = state.pending - request).put(before))
            return@act e.message
        }
        val (outcome, rest) = correlateControl(state.pending, request.nonce, request.nonce, raw.getOrNull(), System.currentTimeMillis())
        state = state.copy(pending = rest)
        applyControl(outcome)
    }

    private suspend fun applyControl(outcome: ControlOutcome): String {
        val (request, text) = when (outcome) {
            is ControlOutcome.Rejected -> { save(state); return outcome.reason }
            is ControlOutcome.NotRun -> outcome.request to outcome.guide
            is ControlOutcome.Unknown -> outcome.request to outcome.reason
            is ControlOutcome.Done -> outcome.request to null
        }
        val ch = channel(request.projectId, request.profile) ?: CodexChannel(request.projectId, request.profile)
        if (text != null) {
            putChannel(ch.copy(state = if (outcome is ControlOutcome.Unknown) CodexChannelState.UNKNOWN else CodexChannelState.ERROR, note = text))
            return text
        }
        val nick = profileOf(request.profile)?.nickname ?: request.profile
        return when (val reply = (outcome as ControlOutcome.Done).reply) {
            is ControlReply.Ready -> {
                rememberVersion(reply.instance, reply.bridgeVersion)
                val restarted = ch.instance != null && ch.instance != reply.instance
                if (restarted) lose(request.projectId, request.profile, "A ponte reiniciou (instância nova). A tarefa da instância anterior não pode ser consultada daqui; confira no Termux. Nada foi reenviado.")
                val server = chat.integrations.upsertBridgeServer(ch.serverId, "Codex · $nick · ${projectTitle(request.projectId)}".take(60), reply.url, request.projectId)
                val next = ch.copy(serverId = server.id, url = reply.url, destino = reply.destino, instance = reply.instance,
                    state = if (ch.paired) CodexChannelState.READY else CodexChannelState.PAIRING,
                    note = if (ch.paired) "Ponte ativa em ${mcpDestination(reply.url)}. Verificando…" else "Ponte ativa. Faça o pareamento manual (segredo do arquivo privado indicado no README).")
                putChannel(next)
                if (next.paired) verifyNow(next) else next.note!!
            }
            ControlReply.Stopped -> {
                lose(request.projectId, request.profile, "A ponte foi parada. A tarefa não pode mais ser consultada; confira no Termux. Nada foi reenviado.")
                ch.serverId?.let { chat.integrations.closeBridge(it, "Ponte parada.") }
                putChannel(ch.copy(state = CodexChannelState.STOPPED, note = "Ponte parada. O pareamento continua guardado até você revogar."))
                "Canal Codex · $nick parado."
            }
            is ControlReply.Error -> {
                putChannel(ch.copy(state = if (reply.code == ControlCode.BUSY) CodexChannelState.UNKNOWN else CodexChannelState.ERROR,
                    note = "${reply.code.title}. ${reply.code.guide}"))
                "${reply.code.title}. ${reply.code.guide}"
            }
            is ControlReply.Invalid -> {
                putChannel(ch.copy(state = CodexChannelState.ERROR, note = reply.reason))
                reply.reason
            }
            // Retorno tardio de uma operação do perfil: só atualiza onde o serviço está; código de pareamento tardio é descartado.
            is ControlReply.ProfileReady -> {
                rememberVersion(reply.instance, reply.bridgeVersion)
                val link = state.link(request.profile) ?: CodexLink(request.profile)
                if (link.paired) save(state.putLink(link.copy(base = reply.base, instance = reply.instance, updated = System.currentTimeMillis())))
                "Serviço do perfil ${profileOf(request.profile)?.nickname ?: request.profile} ativo."
            }
        }
    }

    // ---- Fluxo manual, pareamento, verificação, revogação -----------------------------------------------------------

    /** Fluxo manual (sem permissão ou sem Termux acionável): você informa o endereço que a ponte mostrou. */
    fun connectManual(projectId: String, profile: String, url: String) = act {
        bridgeUrlIssue(url.trim())?.let { return@act "Endereço recusado: $it. Use exatamente http://127.0.0.1:PORTA/mcp." }
        val ch = channel(projectId, profile) ?: CodexChannel(projectId, profile)
        val nick = profileOf(profile)?.nickname ?: profile
        if (ch.url != null && ch.url != url.trim()) lose(projectId, profile, "O endereço da ponte mudou. Tente recuperar o recibo R3 ou confira no Termux.")
        val server = chat.integrations.upsertBridgeServer(ch.serverId, "Codex · $nick · ${projectTitle(projectId)}".take(60), url.trim(), projectId)
        val next = ch.copy(serverId = server.id, url = url.trim(), destino = null, instance = "manual",
            state = if (ch.paired) CodexChannelState.READY else CodexChannelState.PAIRING,
            note = if (ch.paired) "Endereço informado por você. Verificando…" else "Endereço informado. Faça o pareamento manual.")
        putChannel(next)
        if (next.paired) verifyNow(next) else next.note
    }

    fun pair(projectId: String, profile: String, secret: String) = act {
        val clean = secret.trim()
        if (clean.length !in 16..512 || clean.any { it.code !in 0x21..0x7E }) return@act "Segredo em formato inesperado. Cole só o conteúdo do arquivo privado, sem “Bearer” nem espaços."
        val ch = channel(projectId, profile) ?: return@act "Conecte a ponte deste perfil antes de parear."
        val serverId = ch.serverId ?: return@act "Conecte a ponte deste perfil antes de parear."
        chat.integrations.pairBridge(serverId, clean)
        val next = ch.copy(paired = true, state = CodexChannelState.READY, note = "Pareado. Verificando…")
        putChannel(next)
        verifyNow(next)
    }

    fun verify(projectId: String, profile: String) = act {
        val ch = channel(projectId, profile) ?: return@act "Canal ainda não conectado."
        // Com o Termux acionável, status confere a instância antes (não inicia nada); sem ele, verifica pelo MCP.
        if (readiness() == TermuxReadiness.READY && ch.instance != "manual") {
            val request = ControlRequest(newControlNonce(), ControlOp.STATUS, projectId, profile, System.currentTimeMillis())
            save(state.copy(pending = state.pending + request))
            val raw = termux.run(request)
            if (raw.isSuccess) {
                val (outcome, rest) = correlateControl(state.pending, request.nonce, request.nonce, raw.getOrNull(), System.currentTimeMillis())
                state = state.copy(pending = rest)
                return@act applyControl(outcome)
            }
            save(state.copy(pending = state.pending - request))
        }
        verifyNow(ch)
    }

    private suspend fun verifyNow(ch: CodexChannel): String {
        val serverId = ch.serverId ?: return "Canal sem servidor."
        if (!ch.paired) return "Faça o pareamento antes de verificar."
        return try {
            val destino = ch.destino
            // A mesma porta pode voltar com outra instância. Renovar só a sessão
            // comprovadamente expirada e repetir exclusivamente a sondagem de leitura.
            val original = chat.integrations.bridgeSession(serverId)
            val (session, tools, statusCall) = try {
                chat.integrations.probeBridge(serverId, destino.orEmpty())
            } catch (e: McpException) {
                if (e.kind != McpFailureKind.EXPIRED || original == null ||
                    original != chat.integrations.bridgeSession(serverId) ||
                    channel(ch.projectId,ch.profile)?.copy(updated = ch.updated) != ch) throw e
                stamps.remove(serverId)
                chat.integrations.closeBridge(serverId, "Sessão anterior expirada. Conferindo o canal.")
                chat.integrations.probeBridge(serverId, destino.orEmpty())
            }
            // Fluxo manual: o destino vem do contrato anunciado (um só valor, do próprio projeto).
            val announced = tools.firstOrNull { it.name == "iniciar" }?.let { t -> runCatching { JSONObject(t.inputSchema).getJSONObject("properties")
                .getJSONObject("destino").getJSONArray("enum").let { a -> if (a.length() == 1) a.getString(0) else null } }.getOrNull() }
            val currentManual = announced?.takeIf { ch.instance == "manual" && it.startsWith(codexBridgeProject(ch.projectId) + "-") }
            val resolved = currentManual ?: destino ?: announced?.takeIf { it.startsWith(codexBridgeProject(ch.projectId) + "-") }
            val status = if (destino != resolved && resolved != null) chat.integrations.probeBridge(serverId, resolved).third else statusCall
            val parsed = status?.takeIf { !it.isError }?.let { parseCodexStatus(it.structured) }
            if (channel(ch.projectId,ch.profile)?.copy(updated = ch.updated) != ch) return "Canal alterado durante a verificação."
            val target = ch.copy(destino = resolved)
            val issue = if (resolved == null) "A ponte não anunciou um destino deste projeto. Nada será enviado." else codexVerifyIssue(target, session.serverName, tools, parsed)
            if (issue != null) {
                chat.integrations.markBridge(serverId, null, emptyList(), Exception(issue))
                putChannel(target.copy(state = CodexChannelState.DIVERGENT, note = issue, status = parsed?.takeIf { it.profile == ch.profile } ?: ch.status))
                issue
            } else {
                chat.integrations.markBridge(serverId, session, tools, null)
                putChannel(target.copy(state = CodexChannelState.VERIFIED, note = "Verificado: ponte, ferramentas, destino e conta conferem.", status = parsed))
                "Codex · ${profileOf(ch.profile)?.nickname ?: ch.profile} verificado: ${parsed?.line() ?: "estado da conta desconhecido"}."
            }
        } catch (e: McpException) {
            if (channel(ch.projectId,ch.profile)?.copy(updated = ch.updated) != ch) return "Canal alterado durante a verificação."
            chat.integrations.markBridge(serverId, null, emptyList(), e)
            val pairing = e.kind == McpFailureKind.REFUSED
            putChannel(ch.copy(state = if (pairing) CodexChannelState.PAIRING else CodexChannelState.ERROR,
                note = if (pairing) "A ponte recusou o segredo. Se ele mudou, refaça o pareamento manual." else "${e.kind.title}: ${e.message}"))
            if (pairing) "Pareamento recusado pela ponte: refaça o pareamento." else "${e.kind.title}: ${e.message}"
        }
    }

    fun revoke(projectId: String, profile: String) = act {
        val ch = channel(projectId, profile) ?: return@act "Nada a revogar."
        lose(projectId, profile, "Pareamento revogado por você. A tarefa não pode mais ser consultada daqui; nada foi reenviado.")
        ch.serverId?.let { chat.integrations.revokeBridge(it) }
        putChannel(ch.copy(paired = false, state = CodexChannelState.OFF, status = null, note = "Pareamento revogado: segredo apagado do cofre."))
        "Pareamento do Codex · ${profileOf(profile)?.nickname ?: profile} revogado."
    }

    // ---- 0.8.4.1 · Serviço por perfil: configurar uma vez, usar em vários projetos --------------------------------------

    fun link(profile: String) = state.link(profile)
    fun authorized(projectId: String, profile: String) = state.isAuthorized(projectId, profile)

    /** Configuração única do perfil com o código mostrado no Termux (control.js perfil parear). */
    fun pairProfile(projectId: String, profile: String, codeText: String) = act { pairWithCode(projectId, profile, codeText) }

    /** Com a permissão do Termux: inicia (ou recupera) o serviço do perfil e pareia sem digitar código. */
    fun pairProfileByTermux(projectId: String, profile: String) = act {
        val ready = readiness()
        if (ready != TermuxReadiness.READY) return@act "${ready.title}. Use o código: rode o comando no Termux e digite o código aqui."
        when (val reply = runProfileOp(projectId, profile, ControlOp.PROFILE_PAIR)) {
            is ControlReply.ProfileReady -> pairWithCode(projectId, profile, reply.code!!)
            is ControlReply.Error -> "${reply.code.title}. ${reply.code.guide}"
            is ControlReply.Invalid -> reply.reason
            null -> lastControlNote ?: "O Termux não devolveu resposta. Rode o comando no Termux e digite o código."
            else -> "Resposta inesperada do Termux. Nada foi guardado."
        }
    }

    /** Com a permissão do Termux: inicia o serviço de um perfil já configurado e reconecta este projeto. */
    fun startProfileByTermux(projectId: String, profile: String) = act {
        val ready = readiness()
        if (ready != TermuxReadiness.READY) return@act "${ready.title}. Inicie o serviço no Termux com o comando mostrado e toque em Reconectar."
        when (val reply = runProfileOp(projectId, profile, ControlOp.PROFILE_START)) {
            is ControlReply.ProfileReady -> connectProject(projectId, profile, authorize = false)
            is ControlReply.Error -> "${reply.code.title}. ${reply.code.guide}"
            is ControlReply.Invalid -> reply.reason
            null -> lastControlNote ?: "O Termux não devolveu resposta."
            else -> "Resposta inesperada do Termux."
        }
    }

    private var lastControlNote: String? = null

    private suspend fun runProfileOp(projectId: String, profile: String, op: ControlOp): ControlReply? {
        val request = ControlRequest(newControlNonce(), op, projectId, profile, System.currentTimeMillis())
        save(state.copy(pending = state.pending + request))
        val raw = termux.run(request)
        raw.exceptionOrNull()?.let { e -> save(state.copy(pending = state.pending - request)); lastControlNote = e.message; return null }
        val (outcome, rest) = correlateControl(state.pending, request.nonce, request.nonce, raw.getOrNull(), System.currentTimeMillis())
        save(state.copy(pending = rest))
        return when (outcome) {
            is ControlOutcome.Done -> outcome.reply.also { r ->
                if (r is ControlReply.ProfileReady) rememberVersion(r.instance, r.bridgeVersion)
            }
            is ControlOutcome.NotRun -> { lastControlNote = outcome.guide; null }
            is ControlOutcome.Unknown -> { lastControlNote = outcome.reason; null }
            is ControlOutcome.Rejected -> { lastControlNote = outcome.reason; null }
        }
    }

    private suspend fun pairWithCode(projectId: String, profile: String, codeText: String): String {
        if (state.profile(profile) == null) return "Perfil inexistente."
        val code = parseCodexPairCode(codeText) ?: return "Código em formato inesperado. Digite como o Termux mostrou (ex.: 41873-ABCDE-FGHJK)."
        val pairing = CodexPairing(code, profile)
        val base = codexProfileBase(code.port)
        val nick = profileOf(profile)?.nickname ?: profile
        val first = try { withContext(Dispatchers.IO) { loopbackPost(base + "parear/1", pairing.firstBody()) } }
            catch (e: java.io.IOException) { return "Nada respondeu em 127.0.0.1:${code.port}. Confira se o serviço ainda está ativo no Termux e gere outro código." }
        if (first.first == 409) return "Este código venceu ou já foi usado. Gere outro no Termux (vale 5 minutos, uma vez)."
        val firstBody = first.second?.takeIf { first.first == 200 } ?: return "O serviço recusou o pareamento (HTTP ${first.first}). Nada foi guardado."
        val second = pairing.secondBody(firstBody) ?: return "Resposta do serviço fora do formato. Nada foi guardado."
        val two = try { withContext(Dispatchers.IO) { loopbackPost(base + "parear/2", second) } }
            catch (e: java.io.IOException) { return "O serviço parou durante o pareamento. Gere outro código." }
        if (two.first == 401) return "Código incorreto. Confira e tente de novo (3 tentativas por código)."
        val master = two.second?.takeIf { two.first == 200 }?.let { pairing.master(firstBody, it) }
            ?: return "O serviço não provou conhecer o código. Nada foi guardado."
        chat.integrations.saveProfileSecret(profile, master)
        save(state.putLink(CodexLink(profile, base, firstBody.getString("instancia"), CodexLinkState.ONLINE, "Configurado neste aparelho.", System.currentTimeMillis())))
        // O projeto onde você configurou já fica autorizado; os demais pedem confirmação no primeiro uso.
        val result = connectProject(projectId, profile, authorize = true)
        return "Codex · $nick configurado uma vez neste aparelho. $result"
    }

    /** Serviço já ativo em outra porta (manual): guarda o endereço e só usa depois do desafio com a chave do perfil. */
    fun setProfileAddress(projectId: String, profile: String, url: String) = act {
        codexProfileBaseIssue(url.trim())?.let { return@act "Endereço recusado: $it." }
        val link = state.link(profile)?.takeIf { it.paired } ?: return@act "Configure a conta primeiro (Conectar Codex)."
        save(state.putLink(link.copy(base = url.trim().let { if (it.endsWith("/")) it else "$it/" })))
        connectProject(projectId, profile, authorize = false)
    }

    /** “Usar neste projeto” / “Reconectar”: encontra o serviço do perfil, confere a prova da chave, liga este projeto e verifica. */
    fun useInProject(projectId: String, profile: String) = act {
        val note = connectProject(projectId, profile, authorize = true)
        if (link(profile)?.state == CodexLinkState.ONLINE && channel(projectId,profile)?.usable == true) {
            chat.workflows.load()
            chat.workflows.runsFor(projectId).filter { it.follow?.profile == profile && eligible(it) &&
                it.id !in confirmed && !(it.steps.first().failure == "bridge-busy") }.forEach { recoverReadOnly(it,false) }
        }
        note
    }

    /**
     * Liga o projeto ao serviço do perfil sem Termux: desafio (/ola), token derivado só deste projeto, endpoint próprio e
     * verificação (ferramentas, destino, conta). Instância nova = tarefas anteriores viram conferência, nunca reenvio.
     */
    private suspend fun connectProject(projectId: String, profile: String, authorize: Boolean): String {
        val nick = profileOf(profile)?.nickname ?: profile
        val master = chat.integrations.profileSecret(profile) ?: run {
            state.link(profile)?.takeIf { it.paired }?.let {
                save(state.putLink(it.copy(state = CodexLinkState.UNPAIRED, note = "A chave do perfil não está mais no cofre. Configure de novo.")))
            }
            return "Codex · $nick precisa ser configurado (Conectar Codex)."
        }
        var failure: Int? = null
        val found = discover(profile, master, projectId) { failure = it }
        val link = state.link(profile) ?: CodexLink(profile)
        if (found == null) {
            val note = r4ProbeIssue(failure)
            save(state.putLink(link.copy(state = if (failure == null) CodexLinkState.OFFLINE else CodexLinkState.ERROR, note = note, updated = System.currentTimeMillis())))
            return "Codex · $nick. $note Nada foi enviado."
        }
        val (base, hello) = found
        save(state.putLink(link.copy(base = base, instance = hello.instance, state = CodexLinkState.ONLINE, note = null, updated = System.currentTimeMillis())))
        val ch = channel(projectId, profile) ?: CodexChannel(projectId, profile)
        if (ch.instance != null && ch.instance != hello.instance)
            lose(projectId, profile, "O serviço do Codex reiniciou (instância nova). Tente recuperar o recibo R3 ou confira no Termux. Nada foi reenviado.")
        val endpoint = codexProjectEndpoint(base, projectId)
        val server = chat.integrations.upsertBridgeServer(ch.serverId, "Codex · $nick · ${projectTitle(projectId)}".take(60), endpoint, projectId)
        chat.integrations.pairBridgeIfChanged(server.id, codexProjectToken(master, profile, projectId))
        val next = ch.copy(serverId = server.id, url = endpoint, destino = hello.destino, instance = hello.instance, paired = true, via = "perfil",
            state = CodexChannelState.READY, note = "Conectado pelo serviço do perfil. Verificando…")
        putChannel(next)
        if (authorize && !state.isAuthorized(projectId, profile)) save(authorizeProfile(state, projectId, profile))
        return verifyNow(next)
    }

    /** Tenta o último endereço e as portas derivadas da chave; aceita só quem prova conhecer a chave do perfil. */
    private suspend fun discover(profile: String, master: String, projectId: String, observed: (Int) -> Unit): Pair<String, CodexHello>? = withContext(Dispatchers.IO) {
        val ports = (listOfNotNull(state.link(profile)?.base?.let(::codexPortOf)) + codexProfilePorts(master, profile)).distinct()
        for (port in ports) {
            val base = codexProfileBase(port)
            val challenge = randomHex(16)
            val body = JSONObject().put("perfil", profile).put("projeto", codexBridgeProject(projectId)).put("c", challenge)
            val reply = runCatching { loopbackPost(base + "ola", body, 2500) }.getOrNull()
            reply?.first?.let(observed)
            val hello = reply?.takeIf { it.first == 200 }?.second?.let { parseCodexHello(it, master, profile, projectId, challenge) }
            if (hello != null) return@withContext base to hello
        }
        null
    }

    /** Ao voltar ao app: confere cada perfil configurado (sem enviar nada). Instância nova derruba só as sessões daquele perfil. */
    private suspend fun refreshLinks() {
        for (link in state.links.filter { it.paired }) {
            val master = chat.integrations.profileSecret(link.profile) ?: continue
            val anyProject = state.channels.firstOrNull { it.profile == link.profile && it.via == "perfil" }?.projectId ?: continue
            var failure: Int? = null
            val found = discover(link.profile, master, anyProject) { failure = it }
            val now = state.link(link.profile) ?: continue
            if (found == null) {
                save(state.putLink(now.copy(state = if (failure == null) CodexLinkState.OFFLINE else CodexLinkState.ERROR, note = r4ProbeIssue(failure), updated = System.currentTimeMillis())))
                continue
            }
            if (now.instance != null && now.instance != found.second.instance)
                state.channels.filter { it.profile == link.profile && it.via == "perfil" }.forEach { ch ->
                    lose(ch.projectId, ch.profile, "O serviço do Codex reiniciou. Tente recuperar o recibo R3 ou confira no Termux. Nada foi reenviado.")
                    putChannel(ch.copy(state = CodexChannelState.READY, note = "Serviço reiniciado: reconecta sozinho no próximo pedido."))
                }
            save(state.putLink(now.copy(base = found.first, instance = found.second.instance, state = CodexLinkState.ONLINE, note = null,
                updated = System.currentTimeMillis())))
        }
    }

    /** Revogar o perfil neste aparelho: apaga a chave e os tokens derivados de todos os projetos. */
    fun revokeProfile(profile: String) = act {
        state.channels.filter { it.profile == profile && it.via == "perfil" }.forEach { ch ->
            lose(ch.projectId, profile, "Perfil revogado por você. Nada foi reenviado.")
            ch.serverId?.let { chat.integrations.revokeBridge(it) }
            putChannel(ch.copy(paired = false, state = CodexChannelState.OFF, status = null, note = "Perfil revogado."))
        }
        chat.integrations.removeProfileSecret(profile)
        val cleared = state.putLink(CodexLink(profile, note = "Revogado neste aparelho. Para invalidar também no Termux, apague ~/.helena-083/.perfis/$profile/chave.",
            updated = System.currentTimeMillis()))
        state.direct.filter { it.profile == profile }.forEach { revokedEpochs += it.epoch }
        save(cleared.copy(authorized = cleared.authorized.mapValues { (_, v) -> v - profile }.filterValues { it.isNotEmpty() },
            direct = cleared.direct.filterNot { it.profile == profile },
            manualApprovals = cleared.manualApprovals.filterNot { it.endsWith("/" + profile) }.toSet()))
        "Codex · ${profileOf(profile)?.nickname ?: profile} revogado neste aparelho."
    }

    /** Revogar só um projeto: apaga o token derivado dele e a autorização; os outros projetos seguem. */
    fun revokeProject(projectId: String, profile: String) = act {
        state.directGrant(projectId, profile)?.let { revokedEpochs += it.epoch }
        val ch = channel(projectId, profile)
        lose(projectId, profile, "Uso do perfil neste projeto revogado por você. Nada foi reenviado.")
        ch?.serverId?.let { chat.integrations.revokeBridge(it) }
        ch?.let { putChannel(it.copy(paired = false, state = CodexChannelState.OFF, status = null, note = "Revogado neste projeto.")) }
        save(revokeProjectProfile(state, projectId, profile))
        "Codex · ${profileOf(profile)?.nickname ?: profile} não pode mais ser usado neste projeto."
    }

    // ---- Perfis ---------------------------------------------------------------------------------------------------------

    fun addProfile(id: String, nickname: String) = act {
        val (next, issue) = addCodexProfile(state, id, nickname)
        if (next == null) return@act issue
        save(next); "Perfil “${next.profiles.last().nickname}” cadastrado. Conecte-o por projeto; tarefas não passam de um perfil a outro."
    }

    fun removeProfile(id: String) = act {
        val (next, issue) = removeCodexProfile(state, id)
        if (next == null) return@act issue
        state.channels.filter { it.profile == id }.mapNotNull { it.serverId }.forEach { chat.integrations.revokeBridge(it) }
        save(next); "Perfil removido. Tarefas já registradas continuam nos pedidos."
    }

    fun choose(projectId: String, profile: String) = act {
        if (state.profile(profile) == null) return@act "Perfil inexistente."
        save(state.copy(chosen = state.chosen + (projectId to profile)))
        "Codex · ${profileOf(profile)?.nickname} escolhido para este projeto."
    }

    /** Atestação efêmera por sessão. Nunca persistir o TTL nem compartilhar entre instâncias. */
    private val stamps = ConcurrentHashMap<String, R4CodexStamp>()
    val recovery = androidx.compose.runtime.mutableStateMapOf<String, String>()
    private val recovering = mutableSetOf<String>()
    private val confirmed = mutableSetOf<String>()
    private val retryProof by lazy { context.getSharedPreferences("codex-r4-retry", Context.MODE_PRIVATE) }
    private fun proof(r: WorkflowRun) = sha256Hex(listOf(r.projectId,r.id,r.follow?.tarefa,r.follow?.profile,
        r.steps.first().attempts.lastOrNull(),r.steps.first().fingerprint).joinToString("/"))
    private fun fresh(ch: CodexChannel): Boolean {
        val id = ch.serverId ?: return false
        if (!visible || ch.status?.let { r4Recent(it, System.currentTimeMillis()) } != true) return false
        return stamps[id]?.fresh(ch, chat.integrations.bridgeSession(id), android.os.SystemClock.elapsedRealtime()) == true
    }

    private suspend fun attest(ch: CodexChannel): Boolean {
        val id = ch.serverId ?: return false
        val session = chat.integrations.bridgeSession(id) ?: return false
        if (!visible) return false
        if (fresh(ch)) return true
        stamps.remove(id)
        val start = android.os.SystemClock.elapsedRealtime()
        val result = chat.integrations.callBridge(id, "estado_codex", JSONObject().put("destino", ch.destino), session)
        if (channel(ch.projectId,ch.profile) != ch || chat.integrations.bridgeSession(id) != session) return false
        val status = (result as? McpCallOutcome.Success)?.result?.takeUnless { it.isError }?.let { parseCodexStatus(it.structured) }
        if (status == null || status.profile != ch.profile) {
            val detail = (result as? McpCallOutcome.Failed)?.kind?.title ?: "Resposta incompatível ou perfil divergente"
            putChannel(ch.copy(state = CodexChannelState.ERROR, note = "$detail. Verifique antes de enviar."))
            return false
        }
        putChannel(ch.copy(status = status))
        val current = channel(ch.projectId,ch.profile) ?: return false
        if (current.copy(updated = ch.updated) != ch.copy(status = status)) return false
        stamps[id] = R4CodexStamp(current,session,start)
        return fresh(current) && status.restricted && status.auth == CodexAuth.YES && status.quota != CodexQuota.LIMIT
    }

    fun clearDestination() = selection.clear()

    private fun eligible(r: WorkflowRun) = r.codexStage && r.state == WorkflowRunState.CHECK &&
        r.steps.first().attempts.isNotEmpty() && r.thread != null && chat.threadKnown(r.projectId, r.thread) &&
        r.steps.first().inputs["tarefa"] == r.follow?.tarefa && authorized(r.projectId, r.follow!!.profile)

    fun recover(r: WorkflowRun) = act { recoverReadOnly(r, true); recovery[r.id] }

    private suspend fun recoverReadOnly(r: WorkflowRun, reconnect: Boolean) {
        if (!recovering.add(r.id)) return
        try {
            recovery[r.id] = fetchReceipt(r, reconnect)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { recovery[r.id] = "Consulta interrompida. Nada foi reenviado." }
        finally { recovering.remove(r.id) }
    }

    private suspend fun fetchReceipt(r: WorkflowRun, reconnect: Boolean): String {
        val stale = "Projeto, conversa, autorização ou execução mudou. Nada foi enviado."
        if (!eligible(r) || chat.workflows.run(r.id) != r) return stale
        val f = r.follow ?: return stale
        val id = r.snapshot.steps.first().tool?.serverId ?: return stale
        val before = channel(r.projectId, f.profile) ?: return stale
        if (r.id in confirmed) return "Resposta já recuperada nesta conversa. Fluxo em conferência."
        if (!before.paired || before.serverId != id) return stale
        if (reconnect) {
            if (before.via == "perfil") {
                if (link(f.profile)?.paired != true) return stale
                val note = connectProject(r.projectId, f.profile, false)
                if (link(f.profile)?.state != CodexLinkState.ONLINE) return note
            } else verifyNow(before)
        }
        val ch = channel(r.projectId,f.profile) ?: return stale
        if (!ch.usable) return ch.note ?: "Reconecte este perfil."
        val session = chat.integrations.bridgeSession(id) ?: return "Reconecte a ponte para consultar o recibo."
        val server = chat.integrations.state.server(id) ?: return stale
        if (server.serverName != CodexServerName || server.url != ch.url || !eligible(r)) return stale
        val tool = server.tool("recuperar") ?: return "Ponte sem recuperação R3. Confira no Termux. Nada foi reenviado."
        val receipt = R4CodexReceipt(r.projectId, f.profile, id, f.tarefa)
        val args = receipt.query(ch, tool) ?: return "Contrato de recuperação incompatível. Nada foi enviado."
        val ref = WorkflowToolRef(id,tool.name,tool.schemaHash,tool.outputFields)
        val outcome = chat.integrations.callTool(r.projectId,ref,args,java.util.UUID.randomUUID().toString())
        if (channel(r.projectId,f.profile) != ch || chat.integrations.bridgeSession(id) != session ||
            chat.integrations.state.server(id) != server || chat.workflows.run(r.id) != r || !eligible(r)) return stale
        if (outcome is McpCallOutcome.Failed) {
            if (outcome.kind == McpFailureKind.EXPIRED && !reconnect) return fetchReceipt(r, true)
            return "${outcome.kind.title}. Tente recuperar novamente, sem reenviar."
        }
        val result = (outcome as McpCallOutcome.Success).result
        val answer = receipt.read(result)
            ?: return "Sem resposta comprovada. Confira no Termux ou recupere mais tarde. Nada foi reenviado."
        if (answer.confirmed) {
            val accepted = chat.workflows.recoverReceipt(r, receipt, result) {
                channel(r.projectId, f.profile) == ch && chat.integrations.bridgeSession(id) == session &&
                    chat.integrations.state.server(id) == server && eligible(r)
            }
            if (accepted !is WorkflowOutcome.Ok) return accepted.message
            confirmed.add(r.id)
            if (r.steps.size == 1) return accepted.message
        }
        val label = if (answer.confirmed) "Codex · resposta recuperada, revisão pausada" else "Evidência tardia · execução incerta"
        chat.appendSkillEntries(r.projectId, r.thread, listOf(ChatEntry("$label\n\n${answer.text}", local = true,
            summary = true, officeId = "r4:${r.id}:${f.tarefa}:${answer.confirmed}", tool = label)))
        return label
    }

    fun resumeBusy(r: WorkflowRun) {
        val f = r.follow ?: return
        val ch = channel(r.projectId, f.profile) ?: return
        if (!r.codexStage || !(r.steps.first().failure == "bridge-busy") || r.id in confirmed || r.id in recovering ||
            !authorized(r.projectId,f.profile) || !ch.usable || ch.serverId != r.snapshot.steps.first().tool?.serverId ||
            ch.destino != r.steps.first().inputs["destino"] || chat.workflows.run(r.id) != r ||
            chat.project?.id != r.projectId || chat.activeThread != r.thread) {
            recovery[r.id] = "Reconfira perfil, projeto e destino original. Nada foi reenviado."
            return
        }
        if (r.steps.first().fingerprint == null || r.steps.first().attempts.isEmpty()) return
        retryProof.edit().putString(r.id, proof(r)).apply()
        chat.workflows.act({ recovery[r.id] = it.message }) {
            retryBusy(r)
        }
    }

    fun arm(projectId: String, thread: String?, profile: String?) {
        selection.select(projectId,thread,profile)
    }
    fun armedFor(projectId: String?, thread: String?): String? = selection.peek(projectId,thread)

    // ---- Chat: pedido, aprovação, consultas, cancelamento -----------------------------------------------------------

    private fun target(projectId: String, profile: String?): CodexTarget? {
        val id = profile ?: state.chosenProfile(projectId)
        val p = state.profile(id) ?: return null
        val ch = channel(projectId, id)
        val iniciar = ch?.serverId?.let { chat.integrations.state.server(it) }?.takeIf { it.status == McpServerStatus.READY }?.tool("iniciar")
        return CodexTarget(p, ch, iniciar)
    }

    // ---- 0.8.5 · Envio direto @codex (contrato com a frente visual; Codex liga o estado observavel) ----

    /** Concessao persistida e nao revogada nesta sessao. Nao e, sozinho, autorizacao de envio. */
    internal fun envioDiretoAtivo(projectId: String, profile: String): Boolean {
        if (!loaded || !state.isAuthorized(projectId, profile)) return false
        val grant = state.directGrant(projectId, profile) ?: return false
        return grant.epoch !in revokedEpochs && "$projectId/$profile" !in revokedPairs
    }

    private fun directSchema(projectId: String, profile: String): String? =
        channel(projectId, profile)?.serverId?.let { chat.integrations.state.server(it) }
            ?.takeIf { it.status == McpServerStatus.READY }?.tool("iniciar")?.schemaHash

    internal fun disponivel085(projectId: String, profile: String) =
        loaded && chat.project?.id == projectId && state.directReady(projectId, profile, directSchema(projectId, profile))

    internal fun epoch085(projectId: String, profile: String) = directGrantEligible(projectId, profile)?.epoch

    /** Elegibilidade estrutural completa; qualquer duvida = cartao manual (fail-closed). */
    private fun directGrantEligible(projectId: String, profile: String): DirectGrant? {
        if (!disponivel085(projectId, profile) || !envioDiretoAtivo(projectId, profile)) return null
        val grant = state.directGrant(projectId, profile) ?: return null
        val ch = channel(projectId, profile) ?: return null
        if (ch.via == "perfil" && link(profile)?.state != CodexLinkState.ONLINE) return null
        if (!ch.usable || ch.destino != grant.destino || ch.instance != grant.instance || ch.serverId != grant.serverId) return null
        if (directSchema(projectId, profile) != grant.schemaHash) return null
        val st = ch.status ?: return null
        if (!st.restricted || st.auth != CodexAuth.YES || st.quota == CodexQuota.LIMIT) return null
        return grant
    }

    /**
     * Ativar exige: perfil autorizado no projeto, aprovacao manual previa neste projeto+perfil,
     * canal verificado nesta sessao e executor restrito atestado pela ponte. Sem isso retorna false
     * e nada e persistido. Revogar invalida em memoria primeiro; se a gravacao falhar retorna false,
     * e o armazenamento nunca reativa uma concessao no reinicio.
     */
    internal suspend fun definirEnvioDireto(projectId: String, profile: String, ativo: Boolean): Boolean = directMutex.withLock {
        if (!ativo) {
            // Invalida em memoria primeiro, mesmo se a carga/gravacao falhar depois.
            revokedPairs["$projectId/$profile"] = true
            state.directGrant(projectId, profile)?.let { revokedEpochs += it.epoch }
        }
        runCatching { load(); chat.integrations.load() }.getOrElse { return@withLock false }
        if (!ativo) {
            val grant = state.directGrant(projectId, profile)
            grant?.let { revokedEpochs += it.epoch }
            if (grant == null) return@withLock true
            return@withLock runCatching { save(state.withoutDirect(projectId, profile)); true }.getOrDefault(false)
        }
        if (!disponivel085(projectId, profile) || state.profile(profile) == null || chat.projects.none { it.id == projectId }) return@withLock false
        if (!state.isAuthorized(projectId, profile)) return@withLock false
        if ("$projectId/$profile" !in state.manualApprovals) return@withLock false
        val ch = channel(projectId, profile) ?: return@withLock false
        val st = ch.status ?: return@withLock false
        val schema = directSchema(projectId, profile) ?: return@withLock false
        if (!ch.usable || ch.destino == null || ch.serverId == null) return@withLock false
        if (!st.restricted || st.auth != CodexAuth.YES || st.quota == CodexQuota.LIMIT) return@withLock false
        val grant = DirectGrant(projectId, profile, epochCounter.incrementAndGet(), ch.destino!!,
            ch.instance, ch.serverId!!, schema, System.currentTimeMillis())
        runCatching {
            save(state.copy(direct = state.direct.filterNot { it.projectId == projectId && it.profile == profile } + grant))
            revokedPairs.remove("$projectId/$profile")
            true
        }.getOrDefault(false)
    }

    /** Planeja o pedido ao Codex (não envia). Devolve o texto da Helena; o cartão de aprovação aparece no chat. */
    suspend fun propose(ask: CodexAsk, projectId: String, thread: String?, shownEpoch: Long? = null): String {
        load(); chat.integrations.load()
        val ctx = chat.workflows.orqContext(projectId, thread) ?: return "O projeto não está disponível. Nada foi enviado."
        val taskId = newCodexTaskId()
        val profile = ask.profile ?: state.chosenProfile(projectId)
        // 0.8.4.1 · Perfil já configurado: conecta este projeto sozinho (só desafio, ferramentas e estado da conta; nada vai ao Codex).
        val firstUse = state.profile(profile) != null && state.link(profile)?.paired == true && !state.isAuthorized(projectId, profile)
        if (state.link(profile)?.paired == true && channel(projectId, profile)?.usable != true) connectProject(projectId, profile, authorize = false)
        if (state.profile(profile) != null && state.link(profile)?.paired != true && channel(projectId, profile) == null)
            return "O Codex · ${profileOf(profile)?.nickname ?: profile} ainda não foi configurado. Configure uma vez em Integrações → Codex → Conectar Codex; " +
                "depois ele fica disponível em todos os projetos que você autorizar. Nada foi enviado."
        return when (val plan = planCodex(ask, ctx, target(projectId, ask.profile), taskId)) {
            is OrqPlanResult.Ask -> plan.question + plan.options.takeIf { it.isNotEmpty() }?.joinToString("", prefix = "\n") { "\n• $it" }.orEmpty()
            is OrqPlanResult.Plan -> {
                // 0.8.5 · Direto so: @codex explicito, etapa unica sem revisao, concessao elegivel e
                // projeto/conversa ainda os mesmos da decisao. Qualquer duvida = cartao manual.
                val grant = if (shownEpoch != null && directText085(ask) && plan.definition.steps.size == 1 &&
                    chat.project?.id == projectId && chat.activeThread == thread)
                    directGrantEligible(projectId, profile)?.takeIf { it.epoch == shownEpoch } else null
                // Tarefa reservada e gravada antes de qualquer envio (no plano, com o destino e o texto exatos).
                val outcome = chat.workflows.proposeCodex(plan, thread,
                    BridgeFollow(taskId, profile, until = 0, directEpoch = grant?.epoch))
                val run = (outcome as? WorkflowOutcome.Ok)?.run
                when {
                    outcome !is WorkflowOutcome.Ok -> outcome.message
                    run == null || run.follow?.tarefa != taskId ->
                        "Este pedido ao Codex já estava registrado; nada foi duplicado nem reenviado. " +
                            "Para enviar outro, cancele o atual ou mude o texto."
                    grant != null && run.planPending -> {
                        val preview = chat.workflows.previewTool(run, 0)
                        val hash = preview?.hash
                        if (hash == null) {
                            "Preparei o envio ao Codex (abaixo), mas a prévia exata não pôde ser conferida para envio direto. " +
                                "Confira e toque em **Aprovar e enviar** ou **Recusar**."
                        } else {
                            busy = true
                            val sent = try { approveInternal(run, hash, directEpoch = grant.epoch, thread = thread) }
                                finally { busy = false }
                            if (sent != null) sent else buildString {
                                append("Enviado direto ao Codex · ${profileOf(profile)?.nickname ?: profile} neste projeto, " +
                                    "conforme sua autorização de envio direto (revogável). Sem segundo toque; acompanho a resposta aqui.")
                                val quota = channel(projectId, profile)?.status?.quota
                                if (quota == CodexQuota.UNKNOWN) append("\n• Limite de uso da conta: desconhecido no momento do envio.")
                                plan.notes.forEach { append("\n• $it") }
                            }
                        }
                    }
                    else -> buildString {
                        append("Preparei o envio ao Codex (abaixo). Confira os dados exatos e toque em **Aprovar e enviar** ou **Recusar**.")
                        if (firstUse) append("\n• Primeiro uso de Codex · ${profileOf(profile)?.nickname ?: profile} neste projeto: ao aprovar, este projeto passa a poder usar essa conta (revogável em Integrações → Codex). Tarefas e resultados continuam separados por projeto.")
                        plan.notes.forEach { append("\n• $it") }
                    }
                }
            }
            OrqPlanResult.NotMine -> "Não entendi o pedido ao Codex. Nada foi enviado."
        }
    }

    /** Aprovar no cartão: o plano e a chamada iniciar com o hash exato mostrado. Toque duplo: a versão vista recusa. */
    fun approve(run: WorkflowRun, expectedHash: String) = act { approveInternal(run, expectedHash, directEpoch = null, thread = run.thread) }

    /**
     * Mesmo caminho auditavel para manual e direto. Retorna null em sucesso; texto = motivo sem envio.
     * Direto revalida concessao/epoch/projeto/conversa no portao, sob o mesmo mutex da revogacao:
     * revogar antes do portao bloqueia; depois de marcada a transmissao, nao desfaz o envio.
     */
    private suspend fun approveInternal(run: WorkflowRun, expectedHash: String, directEpoch: Long?, thread: String?): String? {
        val follow = run.follow ?: return "Pedido sem perfil do Codex. Nada foi enviado."
        if (run.steps.first().attempts.isNotEmpty() && (directEpoch != null ||
                run.steps.first().fingerprint != expectedHash || retryProof.getString(run.id,null) != proof(run) ||
                !authorized(run.projectId,follow.profile) || run.id in confirmed || run.id in recovering))
            return "Sem prova de BUSY para esta tentativa exata. Confira a tarefa. Nada foi reenviado."
        var ch = channel(run.projectId, follow.profile)
        // AUD-COD-03 · Só envia com verificação feita nesta sessão do app. Canal por perfil: reconecta e verifica sozinho
        // (sem enviar nada ao Codex); se a instância ou o destino mudaram desde a prévia, a prévia não vale mais.
        if (ch?.usable != true && ch?.via == "perfil") {
            connectProject(run.projectId, follow.profile, authorize = false)
            ch = channel(run.projectId, follow.profile)
        }
        if (ch == null || !ch.usable) return "O canal não está verificado agora. Nada foi enviado. ${ch?.note ?: "Abra Integrações → Codex."}"
        val planned = (run.snapshot.steps.getOrNull(run.currentIndex)?.inputs?.get("destino") as? WorkflowValue.Text)?.text
        if (planned != null && planned != ch.destino)
            return "A ponte reiniciou desde a prévia (destino novo). Nada foi enviado. Recuse este cartão e peça de novo para ver a prévia atualizada."
        if (directEpoch == null) {
            if (!state.isAuthorized(run.projectId, follow.profile)) save(authorizeProfile(state, run.projectId, follow.profile))
        } else {
            // Portao direto: concessao ainda valida, mesmo epoch, projeto/conversa atuais.
            if (!attest(ch)) return "Verificação atual do perfil indisponível ou sem autorização direta. Nada foi enviado. Confira o estado e a prévia."
            val gate = directMutex.withLock {
                val grant = directGrantEligible(run.projectId, follow.profile)
                val ok = channel(run.projectId,follow.profile)?.let(::fresh) == true && grant != null && grant.epoch == directEpoch && follow.directEpoch == directEpoch &&
                    chat.project?.id == run.projectId && chat.activeThread == thread
                if (ok) transmitting += run.id
                ok
            }
            if (!gate) return "Envio direto não autorizado agora (concessão, destino ou conversa mudou). " +
                "Nada foi enviado; o cartão manual continua disponível abaixo."
        }
        if (ch.status?.auth == CodexAuth.NO || ch.status?.quota == CodexQuota.LIMIT) {
            transmitting -= run.id
            return "Confira o login e a cota do perfil. Nada foi enviado."
        }
        val original = ch.serverId?.let { chat.integrations.bridgeSession(it) }
            ?: run { transmitting -= run.id; return "Verifique a ponte antes de aprovar." }
        live[run.id] = original
        val outcome = try {
            chat.workflows.approveCodex(run, expectedHash, guard = if (directEpoch == null) null else {
                { channel(run.projectId,follow.profile)?.let(::fresh) == true && chat.project?.id == run.projectId &&
                    directGrantEligible(run.projectId, follow.profile)?.epoch == directEpoch && chat.activeThread == thread &&
                    directEpoch !in revokedEpochs && "${run.projectId}/${follow.profile}" !in revokedPairs }
            })
        } finally { transmitting -= run.id }
        if (directEpoch == null && outcome is WorkflowOutcome.Ok && (outcome.run?.waitingCodex == true || outcome.run?.state == WorkflowRunState.DONE)) {
            // Primeiro uso manual registrado: so depois disso a concessao direta pode ser ativada.
            runCatching { save(state.copy(manualApprovals = state.manualApprovals + "${run.projectId}/${follow.profile}")) }
        }
        val after = (outcome as? WorkflowOutcome.Ok)?.run ?: chat.workflows.run(run.id)
        val session = ch.serverId?.let { chat.integrations.bridgeSession(it) }
        if (after?.steps?.firstOrNull()?.attempts != run.steps.first().attempts)
            retryProof.edit().remove(run.id).apply()
        if (after?.waitingCodex == true && original == session) follow(run.id)
        if (directEpoch == null) chat.workflows.replyFor(run, outcome.message)
        return when {
            outcome !is WorkflowOutcome.Ok -> outcome.message
            directEpoch != null && after?.waitingCodex != true && after?.state != WorkflowRunState.DONE ->
                "Confira o estado da tarefa antes de repetir. " + outcome.message
            else -> null
        }
    }

    fun refuse(run: WorkflowRun) = chat.workflows.cancelPlan(run)

    /** Nova janela de consultas (prazo vencido, mesma sessão viva). */
    fun canPoll(run: WorkflowRun): Boolean {
        if (run.id in confirmed || (run.steps.first().failure == "bridge-busy")) return false
        val f = run.follow ?: return false
        val server = channel(run.projectId, f.profile)?.serverId ?: return false
        val sid = chat.integrations.bridgeSession(server) ?: return false
        return live[run.id] == sid
    }

    fun extend(run: WorkflowRun) = act {
        if (!canPoll(run)) return@act "Consulta anterior encerrada. Use a recuperação sem reenvio."
        val f = run.follow ?: return@act "Sem tarefa do Codex."
        val ch = channel(run.projectId, f.profile)
        val session = ch?.serverId?.let { chat.integrations.bridgeSession(it) }
        if (session == null || live[run.id] != session) return@act "A sessão original da ponte não existe mais neste app. Confira no Termux; nada será reenviado."
        val outcome = chat.workflows.extendFollow(run)
        if (outcome is WorkflowOutcome.Ok) follow(run.id)
        outcome.message
    }

    /** Consulta com espera progressiva limitada, só desta tarefa, na mesma sessão. Para ao concluir, falhar ou vencer o prazo. */
    private fun follow(runId: String) {
        polls[runId]?.cancel()
        polls[runId] = scope.launch {
            try {
                while (isActive) {
                    val run = chat.workflows.run(runId) ?: break
                    val f = run.follow ?: break
                    if (!run.waitingCodex) break
                    delay(codexPollDelay(f.polls))
                    val now = chat.workflows.run(runId) ?: break
                    if (!now.waitingCodex || now.follow?.tarefa != f.tarefa) break
                    val ch = channel(now.projectId, f.profile)
                    val serverId = ch?.serverId ?: run.snapshot.steps[now.currentIndex].tool?.serverId ?: break
                    val session = chat.integrations.bridgeSession(serverId)
                    if (session == null || live[runId] != session || ch?.state != CodexChannelState.VERIFIED) {
                        chat.workflows.bridgeLost(now, "A sessão da ponte usada no envio não está mais disponível (canal ${ch?.state?.title?.lowercase() ?: "removido"}). " +
                            "Use Recuperar se a ponte oferecer R3. Confira no Termux; nada foi reenviado.")
                        break
                    }
                    val tool = chat.integrations.state.server(serverId)?.tool("consultar") ?: break
                    chat.workflows.followBridge(now, WorkflowToolRef(serverId, "consultar", tool.schemaHash, tool.outputFields))
                    val checked = chat.workflows.run(runId)
                    if (visible && checked != null && eligible(checked) && !(checked.steps.first().failure == "bridge-busy")) {
                        recoverReadOnly(checked, false)
                        break
                    }
                }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { message = "Codex: ${e.message ?: "consulta interrompida"}." }
            finally { polls.remove(runId, coroutineContext[kotlinx.coroutines.Job]!!) }
        }
    }

    /** Cancelar pedido seu: um cancelar na mesma sessão (se viva) e o pedido para aqui. Não desfaz o que o Codex já fez. */
    suspend fun cancelRemote(run: WorkflowRun): RemoteStop {
        polls.remove(run.id)?.cancel()
        val session = live.remove(run.id) ?: return RemoteStop.UNKNOWN
        val f = run.follow ?: return RemoteStop.UNKNOWN
        if (!run.codexStage) return RemoteStop.UNKNOWN
        val server = run.snapshot.steps[run.currentIndex].tool?.serverId ?: return RemoteStop.UNKNOWN
        val inputs = run.steps[run.currentIndex].inputs
        val target = inputs["destino"] ?: return RemoteStop.UNKNOWN
        if (inputs["tarefa"] != f.tarefa || chat.integrations.bridgeSession(server) != session) return RemoteStop.UNKNOWN
        val args = JSONObject().put("destino",target).put("tarefa",f.tarefa)
        return stopReceipt(f.tarefa, chat.integrations.callBridge(server,"cancelar",args,session))
    }

    private fun liveRuns(projectId: String, profile: String) = chat.workflows.runs.filter {
        it.projectId == projectId && it.follow?.profile == profile && it.waitingCodex }

    /** Canal trocado, parado ou revogado: tarefas em espera viram conferência (nunca reenvio). */
    private suspend fun lose(projectId: String, profile: String, reason: String) {
        liveRuns(projectId, profile).forEach { r -> polls.remove(r.id)?.cancel(); live.remove(r.id); chat.workflows.bridgeLost(r, reason) }
    }

    /**
     * Ao voltar ao app: tarefas aguardando sem sessão viva deste processo viram conferência; as vivas seguem consultando,
     * se o canal continua verificado com o mesmo destino.
     */
    suspend fun revalidate() {
        chat.workflows.load()
        chat.workflows.runs.filter { it.orchestrated && it.follow != null && it.waitingCodex }.forEach { r ->
            val f = r.follow!!
            val ch = channel(r.projectId, f.profile)
            val serverId = r.snapshot.steps.getOrNull(r.currentIndex)?.tool?.serverId
            val session = serverId?.let { chat.integrations.bridgeSession(it) }
            val sameDestino = ch?.destino != null && ch.destino == r.steps[r.currentIndex].inputs["destino"]
            if (session == null || live[r.id] != session || ch?.state != CodexChannelState.VERIFIED || !sameDestino) {
                polls.remove(r.id)?.cancel(); live.remove(r.id)
                chat.workflows.bridgeLost(r, "O app foi reaberto ou a ponte mudou desde o envio. A sessão original mudou. A recuperação depende da ponte R3. Confira no Termux (tarefa ${f.tarefa.takeLast(8)}); nada foi reenviado.")
            } else if (polls[r.id]?.isActive != true) follow(r.id)
        }
        for (r in chat.workflows.runs.filter { it.orchestrated && eligible(it) && it.id !in confirmed }) {
            if (!visible || busy) break
            if (!(r.steps.first().failure == "bridge-busy")) {
                val f = r.follow ?: continue
                val ch = channel(r.projectId,f.profile) ?: continue
                val reconnect = !ch.usable || ch.serverId?.let { chat.integrations.bridgeSession(it) } == null
                recoverReadOnly(r, reconnect)
            }
        }
    }
}
