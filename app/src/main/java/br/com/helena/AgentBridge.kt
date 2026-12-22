package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

// 0.7.9 · Canal local da CLI pareada. Roda só enquanto você deixa ligado, em 127.0.0.1 (nenhuma porta na rede).
// Pareamento: código de uso único mostrado na tela, com validade de 5 minutos e 5 tentativas, que vale para um único
// projeto. O app guarda apenas o hash do token; a CLI guarda o token num arquivo com permissão 600. Navegadores são
// recusados (Origin presente) e o Host precisa ser o endereço local (proteção contra DNS rebinding).
// A CLI só lista, propõe e consulta: não há shell, não há execução direta. Toda proposta espera a sua aprovação no app.

internal const val BridgeDefaultPort = 47821
internal const val BridgeCodeTtl = 5 * 60_000L
internal const val BridgeCodeAttempts = 5
internal const val BridgeTokenTtl = 30L * 24 * 3600_000
internal const val BridgeProposalTtl = 30 * 60_000L
internal const val BridgeIdleOff = 15 * 60_000L
private const val BridgeRatePerMinute = 40
private val CodeAlphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789".toCharArray()

internal data class BridgePairing(val id: String, val projectId: String, val projectTitle: String, val tokenHash: String, val label: String,
    val created: Long, val expires: Long, val lastUsed: Long? = null, val revoked: Boolean = false) {
    fun valid(now: Long) = !revoked && expires > now
    fun encode(): JSONObject = JSONObject().put("id", id).put("project", projectId).put("projectTitle", projectTitle).put("hash", tokenHash)
        .put("label", label).put("created", created).put("expires", expires).put("lastUsed", lastUsed ?: JSONObject.NULL).put("revoked", revoked)
    companion object {
        fun decode(j: JSONObject) = BridgePairing(j.getString("id").also(::requireOfficeId), j.getString("project").also(::requireOfficeId),
            j.getString("projectTitle"), j.getString("hash"), j.optString("label").take(40), j.getLong("created"), j.getLong("expires"),
            if (j.isNull("lastUsed")) null else j.optLong("lastUsed"), j.optBoolean("revoked"))
    }
}

internal enum class ProposalState(val title: String) {
    PENDING("Aguardando sua aprovação no app"), APPROVED("Aprovada · fluxo iniciado"), REFUSED("Recusada por você"),
    EXPIRED("Expirou sem decisão"), FAILED("Aprovada, mas o início foi recusado")
}

internal data class BridgeProposal(val id: String, val projectId: String, val pairingId: String, val definitionId: String, val note: String,
    val state: ProposalState = ProposalState.PENDING, val runId: String? = null, val message: String? = null, val created: Long, val decided: Long? = null) {
    fun encode(): JSONObject = JSONObject().put("id", id).put("project", projectId).put("pairing", pairingId).put("definition", definitionId)
        .put("note", note).put("state", state.name).put("run", runId ?: JSONObject.NULL).put("message", message ?: JSONObject.NULL)
        .put("created", created).put("decided", decided ?: JSONObject.NULL)
    companion object {
        fun decode(j: JSONObject) = BridgeProposal(j.getString("id").also(::requireOfficeId), j.getString("project").also(::requireOfficeId),
            j.getString("pairing"), j.getString("definition"), j.optString("note").take(200), ProposalState.valueOf(j.getString("state")),
            if (j.isNull("run")) null else j.optString("run"), if (j.isNull("message")) null else j.optString("message"),
            j.getLong("created"), if (j.isNull("decided")) null else j.optLong("decided"))
    }
}

internal data class BridgeState(val pairings: List<BridgePairing> = emptyList(), val proposals: List<BridgeProposal> = emptyList()) {
    fun encode(): JSONObject = JSONObject().put("format", "lacreme-cli-bridge").put("version", 1)
        .put("pairings", JSONArray(pairings.takeLast(20).map(BridgePairing::encode))).put("proposals", JSONArray(proposals.takeLast(60).map(BridgeProposal::encode)))
    companion object {
        fun decode(j: JSONObject): BridgeState {
            val p = j.optJSONArray("pairings") ?: JSONArray()
            val q = j.optJSONArray("proposals") ?: JSONArray()
            return BridgeState(List(p.length()) { p.getJSONObject(it) }.mapNotNull { runCatching { BridgePairing.decode(it) }.getOrNull() },
                List(q.length()) { q.getJSONObject(it) }.mapNotNull { runCatching { BridgeProposal.decode(it) }.getOrNull() })
        }
    }
}

/** Arquivo privado. Nunca entra no backup: pareamentos não são restaurados nem reativados. */
internal class BridgeStore(private val directory: File) {
    private val file = File(directory, "cli-bridge-v1.json")
    @Synchronized fun load(): BridgeState = if (!file.isFile) BridgeState()
        else runCatching { BridgeState.decode(JSONObject(readBrainBytes(file, 512 * 1024).toString(Charsets.UTF_8))) }.getOrDefault(BridgeState())
    @Synchronized fun save(state: BridgeState) { directory.mkdirs(); writeBrainFile(file, state.encode().toString().toByteArray()) }
}

/** O que o canal precisa do app. Tudo filtrado pelo projeto do token. */
internal interface BridgePort {
    fun now(): Long
    fun projectTitle(projectId: String): String?
    fun agents(projectId: String): List<IntegrationEntry>
    fun integrations(): IntegrationsState
    fun workflows(projectId: String): List<WorkflowDefinition>
    fun runs(projectId: String): List<WorkflowRun>
    /** Avisa a tela de que algo mudou (proposta nova). */
    fun changed() {}
}

internal data class BridgeCode(val projectId: String, val projectTitle: String, val codeHash: String, val expires: Long, val attempts: Int = 0)

internal class AgentBridge(private val store: BridgeStore, private val port: BridgePort, private val random: SecureRandom = SecureRandom()) {
    @Volatile var state: BridgeState = store.load()
        private set
    /** Código ativo: só na memória, nunca gravado. */
    @Volatile var code: BridgeCode? = null
        private set
    @Volatile var lastRequest: Long = 0
        private set
    var boundPort: Int = -1
    private val rate = HashMap<String, MutableList<Long>>()

    @Synchronized private fun update(next: BridgeState) { state = next; store.save(next); port.changed() }

    /** Gera o código de pareamento para o projeto aberto. O código anterior deixa de valer. */
    @Synchronized fun newCode(projectId: String, title: String): String {
        val text = (1..8).map { CodeAlphabet[random.nextInt(CodeAlphabet.size)] }.joinToString("")
        code = BridgeCode(projectId, title, sha256Hex(text), port.now() + BridgeCodeTtl)
        return text.chunked(4).joinToString("-")
    }

    @Synchronized fun cancelCode() { code = null }

    @Synchronized fun revoke(pairingId: String): Boolean {
        val p = state.pairings.firstOrNull { it.id == pairingId && !it.revoked } ?: return false
        update(state.copy(pairings = state.pairings.map { if (it === p) it.copy(revoked = true) else it },
            proposals = state.proposals.map { if (it.pairingId == p.id && it.state == ProposalState.PENDING) it.copy(state = ProposalState.REFUSED,
                message = "Pareamento revogado.", decided = port.now()) else it }))
        return true
    }

    @Synchronized fun pending(projectId: String?): List<BridgeProposal> {
        expireOld()
        return state.proposals.filter { it.projectId == projectId && it.state == ProposalState.PENDING }
    }

    private fun expireOld() {
        val now = port.now()
        if (state.proposals.none { it.state == ProposalState.PENDING && it.created + BridgeProposalTtl < now }) return
        update(state.copy(proposals = state.proposals.map { if (it.state == ProposalState.PENDING && it.created + BridgeProposalTtl < now)
            it.copy(state = ProposalState.EXPIRED, decided = now) else it }))
    }

    /** Decisão no app. [start] inicia o fluxo pelo motor real (com validação e aprovações de cada etapa). */
    suspend fun decide(proposalId: String, projectId: String, approve: Boolean, start: suspend (BridgeProposal) -> WorkflowOutcome): String {
        val p = synchronized(this) {
            expireOld()
            state.proposals.firstOrNull { it.id == proposalId && it.projectId == projectId }
        } ?: return "Proposta não encontrada neste projeto."
        if (p.state != ProposalState.PENDING) return "Esta proposta já está ${p.state.title.lowercase()}."
        if (state.pairings.none { it.id == p.pairingId && it.valid(port.now()) }) {
            synchronized(this) { update(state.copy(proposals = state.proposals.map { if (it.id == p.id) it.copy(state = ProposalState.REFUSED,
                message = "Pareamento expirado ou revogado.", decided = port.now()) else it })) }
            return "O pareamento desta proposta foi revogado ou expirou. Nada foi iniciado."
        }
        if (!approve) {
            synchronized(this) { update(state.copy(proposals = state.proposals.map { if (it.id == p.id) it.copy(state = ProposalState.REFUSED, decided = port.now()) else it })) }
            return "Proposta recusada. Nada foi iniciado."
        }
        // Marca antes do efeito: um segundo toque não inicia outra execução.
        synchronized(this) { update(state.copy(proposals = state.proposals.map { if (it.id == p.id) it.copy(state = ProposalState.APPROVED, decided = port.now()) else it })) }
        val outcome = start(p)
        val run = (outcome as? WorkflowOutcome.Ok)?.run
        synchronized(this) { update(state.copy(proposals = state.proposals.map { if (it.id == p.id) it.copy(
            state = if (run != null) ProposalState.APPROVED else ProposalState.FAILED, runId = run?.id, message = outcome.message.take(300)) else it })) }
        return outcome.message
    }

    // ---- HTTP ------------------------------------------------------------------------------------------------------

    private fun error(status: Int, message: String) = LoopbackResponse.json(status, JSONObject().put("erro", message))

    private fun hostOk(host: String?): Boolean {
        if (host == null) return false
        val h = host.substringBeforeLast(':').lowercase()
        val p = host.substringAfterLast(':', "").toIntOrNull()
        return (h == "127.0.0.1" || h == "localhost") && (boundPort < 0 || p == boundPort)
    }

    private fun allowed(key: String, now: Long): Boolean = synchronized(rate) {
        val list = rate.getOrPut(key) { mutableListOf() }
        list.removeAll { it < now - 60_000 }
        if (list.size >= BridgeRatePerMinute) return false
        list += now
        true
    }

    fun handle(req: LoopbackRequest): LoopbackResponse {
        val now = port.now()
        lastRequest = now
        if (req.header("origin") != null || req.header("sec-fetch-site") != null)
            return error(403, "Pedidos de navegador não são aceitos. Use a CLI da laCreme.")
        if (!hostOk(req.header("host"))) return error(403, "Host inválido. Use 127.0.0.1.")
        if (req.method == "POST" && req.header("content-type")?.startsWith("application/json") != true) return error(415, "Envie JSON.")
        val path = req.path.substringBefore('?')
        if (req.method == "POST" && path == "/v1/parear") return pair(req, now)
        val auth = req.header("authorization")?.takeIf { it.startsWith("Bearer ") }?.removePrefix("Bearer ")?.trim()
            ?: return error(401, "Pareie a CLI primeiro: lacreme parear.")
        val pairing = synchronized(this) { state.pairings.firstOrNull { it.tokenHash == sha256Hex(auth) } }
            ?: return error(401, "Token desconhecido. Pareie de novo.")
        if (pairing.revoked) return error(401, "Este pareamento foi revogado no app. Pareie de novo.")
        if (pairing.expires <= now) return error(401, "Este pareamento expirou. Pareie de novo.")
        if (!allowed(pairing.id, now)) return error(429, "Muitos pedidos. Aguarde um minuto.")
        if (port.projectTitle(pairing.projectId) == null) return error(410, "O projeto deste pareamento não existe mais.")
        synchronized(this) { if ((pairing.lastUsed ?: 0) < now - 60_000) update(state.copy(pairings = state.pairings.map { if (it.id == pairing.id) it.copy(lastUsed = now) else it })) }
        return when {
            req.method == "GET" && path == "/v1/ajuda" -> help(pairing)
            req.method == "GET" && path == "/v1/agentes" -> agents(pairing)
            req.method == "GET" && path == "/v1/ferramentas" -> tools(pairing)
            req.method == "POST" && path == "/v1/propostas" -> propose(req, pairing, now)
            req.method == "GET" && path.startsWith("/v1/status/") -> status(pairing, path.removePrefix("/v1/status/"))
            else -> error(404, "Comando desconhecido. Use: ajuda.")
        }
    }

    @Synchronized private fun pair(req: LoopbackRequest, now: Long): LoopbackResponse {
        val body = req.json() ?: return error(400, "JSON inválido.")
        val current = code ?: return error(410, "Nenhum código ativo. Gere um código em Integrações → CLI.")
        if (current.expires <= now) { code = null; return error(410, "O código expirou. Gere outro no app.") }
        val typed = body.optString("codigo").uppercase().filter { it.isLetterOrDigit() }
        if (sha256Hex(typed) != current.codeHash) {
            val attempts = current.attempts + 1
            code = if (attempts >= BridgeCodeAttempts) null else current.copy(attempts = attempts)
            return error(403, if (attempts >= BridgeCodeAttempts) "Tentativas esgotadas. O código foi invalidado; gere outro no app."
                else "Código incorreto. Restam ${BridgeCodeAttempts - attempts} tentativa(s).")
        }
        code = null   // uso único
        val bytes = ByteArray(32).also(random::nextBytes)
        val token = "lcp_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val label = body.optString("nome").filterNot(Char::isISOControl).take(40).ifBlank { "CLI" }
        val pairing = BridgePairing(UUID.randomUUID().toString(), current.projectId, current.projectTitle, sha256Hex(token), label, now, now + BridgeTokenTtl)
        update(state.copy(pairings = (state.pairings.filter { it.valid(now) } + pairing).takeLast(20)))
        return LoopbackResponse.json(200, JSONObject().put("token", token).put("pareamento", pairing.id)
            .put("projeto", JSONObject().put("id", pairing.projectId).put("titulo", pairing.projectTitle)).put("expira", pairing.expires))
    }

    private fun help(p: BridgePairing) = LoopbackResponse.json(200, JSONObject().put("projeto", p.projectTitle).put("comandos", JSONArray(listOf(
        "ajuda · esta lista", "agentes · executores do projeto com origem, estado e destino",
        "ferramentas · ferramentas MCP ativas e fluxos do projeto", "propor FLUXO [nota] · pede ao app para iniciar um fluxo (aprovação no Android)",
        "status ID · estado de uma proposta ou execução deste projeto"))).put("limites", "Sem shell e sem execução direta. Tudo passa pela aprovação no app."))

    private fun agents(p: BridgePairing) = LoopbackResponse.json(200, JSONObject().put("projeto", p.projectTitle).put("agentes", JSONArray(
        port.agents(p.projectId).map { e -> JSONObject().put("nome", e.name).put("tipo", e.kind.title).put("origem", e.origin)
            .put("estado", e.availability.take(160)).put("pronto", e.ready).put("ativo_no_projeto", e.activeHere)
            .put("destino", e.destination).put("dados", e.data).put("capacidades", JSONArray(e.capabilities.take(10))) })))

    private fun tools(p: BridgePairing): LoopbackResponse {
        val servers = port.integrations().servers.filter { it.activeIn(p.projectId) }
        return LoopbackResponse.json(200, JSONObject().put("projeto", p.projectTitle)
            .put("ferramentas", JSONArray(servers.flatMap { s -> s.tools.map { t -> JSONObject().put("servidor", s.name).put("destino", s.destination)
                .put("nome", t.name).put("titulo", t.title).put("suportada", t.support.supported).put("motivo", t.support.issue ?: JSONObject.NULL)
                .put("parametros", JSONArray(t.support.params.map { "${it.name}:${it.type.key}${if (it.required) "*" else ""}" })) } }))
            .put("fluxos", JSONArray(port.workflows(p.projectId).map { d -> JSONObject().put("id", d.id).put("nome", d.name).put("ativo", d.enabled)
                .put("etapas", d.steps.size) })))
    }

    @Synchronized private fun propose(req: LoopbackRequest, p: BridgePairing, now: Long): LoopbackResponse {
        expireOld()
        val body = req.json() ?: return error(400, "JSON inválido.")
        if (body.optString("tipo", "fluxo") != "fluxo") return error(400, "Só propostas de fluxo são aceitas nesta versão.")
        val target = body.optString("alvo").trim().take(100)
        val def = port.workflows(p.projectId).firstOrNull { it.id == target }
            ?: return error(404, "Fluxo “${target.take(40)}” não existe em ${p.projectTitle}. Use: ferramentas.")
        if (!def.enabled) return error(409, "“${def.name}” está desativado no app.")
        val note = body.optString("nota").filterNot(Char::isISOControl).take(200)
        if (containsCredential(note)) return error(400, "Remova senhas, códigos ou chaves da nota.")
        state.proposals.firstOrNull { it.pairingId == p.id && it.definitionId == def.id && it.state == ProposalState.PENDING }?.let {
            return LoopbackResponse.json(200, JSONObject().put("id", it.id).put("estado", it.state.title).put("repetida", true)
                .put("mensagem", "Já existe uma proposta igual aguardando aprovação no app."))
        }
        if (state.proposals.count { it.pairingId == p.id && it.state == ProposalState.PENDING } >= 5) return error(429, "Há 5 propostas aguardando. Decida no app antes de propor outras.")
        val proposal = BridgeProposal(UUID.randomUUID().toString(), p.projectId, p.id, def.id, note, created = now)
        update(state.copy(proposals = state.proposals + proposal))
        return LoopbackResponse.json(202, JSONObject().put("id", proposal.id).put("estado", proposal.state.title)
            .put("mensagem", "Proposta registrada. Aprove ou recuse no app: Workspace → Integrações → Aguardando você."))
    }

    private fun runJson(r: WorkflowRun): JSONObject = JSONObject().put("execucao", r.id).put("fluxo", r.definitionId).put("nome", r.name)
        .put("projeto", r.projectId).put("conversa", r.thread ?: JSONObject.NULL).put("estado", r.state.title).put("progresso", r.progress)
        .put("etapas", JSONArray(r.steps.mapIndexed { i, s -> JSONObject().put("n", i + 1).put("id", s.stepId).put("estado", s.state.title)
            .put("saidas", JSONObject(s.outputs.filterKeys { it != "resultado" }.mapValues { it.value.take(200) })) }))
        .put("aviso", r.pause ?: r.notice ?: JSONObject.NULL).put("resultado", r.result?.let { clipWorkflowText(it, 4000) } ?: JSONObject.NULL)

    private fun status(p: BridgePairing, raw: String): LoopbackResponse {
        val id = raw.trim().lowercase().take(36)
        if (id.length < 8 || id.any { !(it.isLetterOrDigit() || it == '-') }) return error(400, "Informe um ID com pelo menos 8 caracteres.")
        // Somente o projeto do token: IDs de outro projeto respondem como inexistentes.
        val proposal = synchronized(this) { expireOld(); state.proposals.filter { it.projectId == p.projectId && it.id.startsWith(id) } }
        val runs = port.runs(p.projectId).filter { it.projectId == p.projectId && it.id.startsWith(id) }
        val matches = proposal.size + runs.size
        if (matches == 0) return error(404, "Nenhuma proposta ou execução com este ID em ${p.projectTitle}.")
        if (matches > 1) return error(409, "ID ambíguo. Use mais caracteres.")
        proposal.singleOrNull()?.let { q ->
            val run = q.runId?.let { rid -> port.runs(p.projectId).firstOrNull { it.id == rid } }
            return LoopbackResponse.json(200, JSONObject().put("proposta", q.id).put("estado", q.state.title).put("fluxo", q.definitionId)
                .put("mensagem", q.message ?: JSONObject.NULL).put("execucao", run?.let(::runJson) ?: JSONObject.NULL))
        }
        return LoopbackResponse.json(200, runJson(runs.single()))
    }
}
