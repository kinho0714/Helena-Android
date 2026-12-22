package br.com.helena

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// 0.7.9 · Ponte Android da Central de integrações. Vive no ViewModel da Helena (como Skills, Terminal e Fluxos).
// Tokens de servidores MCP ficam cifrados com uma chave do Android Keystore que nunca sai do aparelho; não entram em
// registros, comandos, backups nem no ZIP. Nada é ativado por padrão: servidor novo fica inativo e não verificado,
// o canal da CLI começa desligado e desliga sozinho após 15 minutos sem uso ou quando o app é encerrado.

/** Cofre de tokens por servidor. Mesmo desenho do ConnectionVault, com chave própria. */
internal class IntegrationSecrets(context: Context) {
    private val settings = context.getSharedPreferences("helena_integration_secrets", Context.MODE_PRIVATE)

    fun save(serverId: String, secret: String) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(create = true))
        c.updateAAD("mcp:$serverId".toByteArray())
        val encoded = listOf(c.iv, c.doFinal(secret.toByteArray())).joinToString(".") { Base64.encodeToString(it, Base64.NO_WRAP) }
        check(settings.edit().putString(serverId, encoded).commit())
    }

    fun read(serverId: String): String? {
        val record = settings.getString(serverId, null) ?: return null
        return runCatching {
            val (iv, data) = record.split('.', limit = 2).map { Base64.decode(it, Base64.NO_WRAP) }
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, iv))
            c.updateAAD("mcp:$serverId".toByteArray())
            c.doFinal(data).toString(Charsets.UTF_8)
        }.getOrNull()
    }

    /** Gravação síncrona de propósito: a revogação precisa estar no disco antes de a tela dizer que o token saiu. */
    @android.annotation.SuppressLint("ApplySharedPref")
    fun remove(serverId: String) { settings.edit().remove(serverId).commit() }

    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(Alias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }

    private companion object { const val Alias = "helena.integrations.v1" }
}

private const val ProfileSecretPrefix = "codex-perfil:"

internal class IntegrationsRunner(private val directory: File, private val context: Context, private val chat: HelenaChat,
    private val scope: CoroutineScope) {
    private val store = IntegrationsStore(directory)
    private val secrets by lazy { IntegrationSecrets(context) }
    private val clients = ConcurrentHashMap<String, McpClient>()
    private val calls = ConcurrentHashMap<String, McpClient>()

    var state by mutableStateOf(IntegrationsState())
        private set
    var loaded by mutableStateOf(false)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var visible by mutableStateOf(false)
    /** Funcionários do escritório com estado atual (copiados na thread principal; o canal da CLI lê esta cópia). */
    @Volatile var candidates: List<WorkerCandidate> = emptyList()
        private set

    // ---- Servidor de demonstração --------------------------------------------------------------------------------
    private var demo: McpDemoServer? = null
    var demoRunning by mutableStateOf(false)
        private set
    var demoCalls by mutableIntStateOf(0)
        private set

    // ---- Canal da CLI --------------------------------------------------------------------------------------------
    private var bridgeServer: LoopbackServer? = null
    private var bridgeWatch: Job? = null
    private var bridgeOpened = 0L
    var bridgeOn by mutableStateOf(false)
        private set
    var bridgePort by mutableIntStateOf(-1)
        private set
    var pairingCode by mutableStateOf<String?>(null)
        private set
    var pairingExpires by mutableLongStateOf(0L)
        private set
    /** Cresce a cada mudança do canal (proposta nova, revogação): a tela relê pareamentos e propostas. */
    var bridgeVersion by mutableIntStateOf(0)
        private set

    private val bridgePort0 = object : BridgePort {
        override fun now() = System.currentTimeMillis()
        override fun projectTitle(projectId: String) = chat.projects.firstOrNull { it.id == projectId }?.title
        override fun agents(projectId: String) = integrationEntries(candidates, state, projectId)
        override fun integrations() = state
        override fun workflows(projectId: String) = chat.workflows.definitionsFor(projectId)
        override fun runs(projectId: String) = chat.workflows.runsFor(projectId)
        override fun changed() { scope.launch(Dispatchers.Main) { bridgeVersion++ } }
    }
    val bridge by lazy { AgentBridge(BridgeStore(directory), bridgePort0) }

    fun refreshCandidates() { candidates = chat.skills.candidates?.invoke().orEmpty() }

    suspend fun load() {
        if (loaded) return
        val s = withContext(Dispatchers.IO) { store.load() }
        // Um registro de demonstração antigo aponta para uma porta que não existe mais: fica não verificado.
        state = s.copy(servers = s.servers.map { if (it.demo) it.copy(status = McpServerStatus.UNVERIFIED, lastResult = "Inicie o servidor de demonstração.") else it })
        loaded = true
    }

    private suspend fun save(next: IntegrationsState) {
        withContext(Dispatchers.IO) { store.save(next) }
        state = next
    }

    private fun act(block: suspend () -> String?) {
        if (busy) { message = "Outra ação de integração está em andamento."; return }
        busy = true
        scope.launch {
            try { load(); block()?.let { message = it } }
            catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) { message = e.message ?: "Falha na integração." }
            finally { busy = false }
        }
    }

    fun entries(projectId: String?): List<IntegrationEntry> = integrationEntries(candidates, state, projectId)

    // ---- Servidores MCP -------------------------------------------------------------------------------------------

    fun addServer(name: String, url: String, token: String, done: (Boolean) -> Unit = {}) = act {
        val (record, issue) = newMcpServer(state, name, url, token.isNotBlank(), System.currentTimeMillis())
        if (record == null) { done(false); return@act issue }
        if (token.isNotBlank()) withContext(Dispatchers.IO) { secrets.save(record.id, token.trim()) }
        save(state.copy(servers = state.servers + record))
        done(true)
        "“${record.name}” registrado, inativo em todos os projetos. Toque em Testar para verificar de verdade."
    }

    @Synchronized private fun client(server: McpServerRecord): McpClient = clients[server.id]?.takeIf { it.url == server.url }
        ?: McpClient(server.url, { if (server.hasToken) secrets.read(server.id) else null }, clientVersion = "0.7.9").also { clients[server.id] = it }

    /** Teste real: initialize + notifications/initialized + tools/list. Só assim o servidor conta como verificado. */
    fun test(serverId: String) = act {
        val server = state.server(serverId) ?: return@act "Servidor não encontrado."
        if (server.demo && !demoRunning) return@act "Inicie o servidor de demonstração antes de testar."
        val now = System.currentTimeMillis()
        val updated = withContext(Dispatchers.IO) {
            try {
                val c = client(server)
                val session = c.connect()
                server.verified(session, c.listTools(renewExpired = false), now)
            } catch (e: Exception) { server.failed(e, now) }
        }
        save(state.copy(servers = state.servers.map { if (it.id == serverId) updated else it }))
        if (updated.status == McpServerStatus.READY) "“${server.name}”: ${updated.lastResult}." else "“${server.name}”: ${updated.lastResult}"
    }

    /** Ativação por projeto, por escolha explícita. Desativar invalida aprovações pendentes (a etapa confere de novo). */
    fun setActive(serverId: String, projectId: String, on: Boolean) = act {
        val server = state.server(serverId) ?: return@act "Servidor não encontrado."
        if (on && server.serverName == "helena-bridge" && server.activeProjects.any { it != projectId })
            return@act "Esta ponte já está ativa em outro projeto. Use uma instância separada."
        save(state.copy(servers = state.servers.map { if (it.id == serverId) it.copy(activeProjects = if (on) it.activeProjects + projectId else it.activeProjects - projectId) else it }))
        if (on) "“${server.name}” ativo neste projeto. Cada chamada ainda pede a sua aprovação." else "“${server.name}” desativado neste projeto. Aprovações pendentes deixam de valer."
    }

    /** Revoga: apaga o token do cofre e desativa em todos os projetos. O registro e os resultados continuam. */
    fun revoke(serverId: String) = act {
        val server = state.server(serverId) ?: return@act "Servidor não encontrado."
        withContext(Dispatchers.IO) { clients.remove(serverId)?.close(); secrets.remove(serverId) }
        save(state.copy(servers = state.servers.map { if (it.id == serverId) it.copy(hasToken = false, activeProjects = emptySet(),
            status = McpServerStatus.UNVERIFIED, lastResult = "Acesso revogado por você.") else it }))
        "Acesso a “${server.name}” revogado: token apagado e desativado em todos os projetos. Resultados anteriores foram mantidos."
    }

    /** Remove o servidor (encerra a sessão com DELETE). Resultados de fluxos e tarefas continuam onde estão. */
    fun remove(serverId: String) = act {
        val server = state.server(serverId) ?: return@act "Servidor não encontrado."
        withContext(Dispatchers.IO) { clients.remove(serverId)?.close(); secrets.remove(serverId) }
        save(state.copy(servers = state.servers.filterNot { it.id == serverId }))
        "“${server.name}” removido. Resultados já registrados em fluxos e tarefas foram mantidos."
    }

    // ---- Demonstração no aparelho -------------------------------------------------------------------------------------

    fun startDemo() = act {
        val d = demo ?: McpDemoServer().also { demo = it }
        val url = withContext(Dispatchers.IO) { d.start() }
        demoRunning = true
        val existing = state.servers.firstOrNull { it.demo }
        val next = if (existing != null) state.copy(servers = state.servers.map { if (it.id == existing.id) it.copy(url = url, status = McpServerStatus.UNVERIFIED,
            lastResult = "Servidor de demonstração em ${mcpDestination(url)}.") else it })
            else state.copy(servers = state.servers + newMcpServer(state, "Demonstração · contador de palavras", url, false, System.currentTimeMillis(), demo = true).first!!)
        save(next)
        "Servidor de demonstração ativo em ${mcpDestination(url)} (só neste aparelho). Teste e ative no projeto para usar."
    }

    fun stopDemo() = act {
        withContext(Dispatchers.IO) { demo?.stop() }
        demoRunning = false
        state.servers.firstOrNull { it.demo }?.let { s -> clients.remove(s.id)
            save(state.copy(servers = state.servers.map { if (it.id == s.id) it.copy(status = McpServerStatus.UNVERIFIED, lastResult = "Demonstração parada.") else it })) }
        "Servidor de demonstração parado."
    }

    fun refreshDemoCalls() { demoCalls = demo?.calls?.get() ?: 0 }

    // ---- Porta dos fluxos ----------------------------------------------------------------------------------------------

    fun tool(projectId: String, ref: WorkflowToolRef): McpToolCheck = checkTool(state, projectId, ref)

    suspend fun callTool(projectId: String, ref: WorkflowToolRef, arguments: JSONObject, callId: String): McpCallOutcome {
        if (unsafePayload(arguments)) return McpCallOutcome.Failed(McpFailureKind.REFUSED, "Argumentos sensíveis bloqueados.", false)
        val server = state.server(ref.serverId) ?: return McpCallOutcome.Failed(McpFailureKind.UNSUPPORTED, "Servidor removido.", false)
        checkTool(state, projectId, ref).reason?.let { return McpCallOutcome.Failed(McpFailureKind.REFUSED, it, false) }
        val c = client(server)
        calls[callId] = c
        return try {
            withContext(Dispatchers.IO) { McpCallOutcome.Success(c.call(ref.tool, arguments, callId)) }
        } catch (e: McpException) {
            McpCallOutcome.Failed(e.kind, e.message ?: e.kind.title, e.sent, e.retryAfter)
        } finally {
            calls.remove(callId)
            refreshDemoCalls()
        }
    }

    fun abortTool(callId: String) { calls[callId]?.abort() }

    // ---- 0.8.3 · Ponte do Codex (canal por projeto e perfil) ------------------------------------------------------------
    // Um servidor MCP próprio por canal. O endereço muda a cada início da ponte (porta e instância); o segredo do par
    // continua no cofre até você revogar. Nada aqui inicia a ponte: isso é o controlador do Termux, a partir da tela.

    /** Cria ou atualiza o servidor do canal com o endereço validado (loopback) e ativa só no projeto do canal. */
    suspend fun upsertBridgeServer(serverId: String?, name: String, url: String, projectId: String): McpServerRecord {
        load()
        require(bridgeUrlIssue(url) == null) { "Endereço da ponte recusado." }
        val existing = serverId?.let { state.server(it) }
        val record = if (existing != null) {
            if (existing.url != url) withContext(Dispatchers.IO) { clients.remove(existing.id) }
            existing.copy(name = name.take(60), url = url, activeProjects = setOf(projectId), status = McpServerStatus.UNVERIFIED,
                lastResult = "Ponte iniciada em ${mcpDestination(url)}; falta verificar.")
        } else {
            val (created, issue) = newMcpServer(state.copy(servers = state.servers.filterNot { mcpDestination(it.url) == mcpDestination(url) }),
                name, url, false, System.currentTimeMillis())
            (created ?: throw IllegalStateException(issue ?: "Não foi possível registrar a ponte.")).copy(activeProjects = setOf(projectId))
        }
        // Outro cadastro no mesmo endereço (instância antiga) sai de todos os projetos: uma ponte, um projeto.
        save(state.copy(servers = state.servers.filterNot { it.id == record.id }.map {
            if (mcpDestination(it.url) == mcpDestination(url)) it.copy(activeProjects = emptySet(), status = McpServerStatus.UNVERIFIED) else it } + record))
        return record
    }

    /** Pareamento manual: guarda o segredo do par no cofre (cifrado). Nunca em registro, log, backup ou ZIP. */
    suspend fun pairBridge(serverId: String, secret: String) {
        val server = state.server(serverId) ?: throw IllegalStateException("Conecte a ponte antes de parear.")
        withContext(Dispatchers.IO) { clients.remove(serverId)?.close(); secrets.save(serverId, secret.trim()) }
        save(state.copy(servers = state.servers.map { if (it.id == server.id) it.copy(hasToken = true, status = McpServerStatus.UNVERIFIED) else it }))
    }

    // 0.8.4.1 · Chave do serviço de um perfil do Codex (configurada uma vez). Cofre do Keystore, nunca em registro ou log.
    suspend fun profileSecret(profile: String): String? = withContext(Dispatchers.IO) { secrets.read(ProfileSecretPrefix + profile) }
    suspend fun saveProfileSecret(profile: String, master: String) = withContext(Dispatchers.IO) { secrets.save(ProfileSecretPrefix + profile, master) }
    suspend fun removeProfileSecret(profile: String) = withContext(Dispatchers.IO) { secrets.remove(ProfileSecretPrefix + profile) }
    /** Token derivado do projeto: grava sem derrubar a sessão quando já é o mesmo (tarefas em andamento seguem). */
    suspend fun pairBridgeIfChanged(serverId: String, secret: String): Boolean {
        val same = withContext(Dispatchers.IO) { secrets.read(serverId) } == secret && state.server(serverId)?.hasToken == true
        if (!same) pairBridge(serverId, secret)
        return !same
    }

    /** Sessão MCP atual do canal (a mesma das consultas). null: nenhuma sessão viva neste processo. */
    fun bridgeSession(serverId: String): String? = clients[serverId]?.session?.id

    /**
     * Verificação do par: usa a sessão existente (sem re-inicializar e sem perder tarefas em andamento); só abre sessão se
     * não houver. Lista as ferramentas e lê estado_codex (somente leitura) com o destino anunciado pela ponte.
     */
    suspend fun probeBridge(serverId: String, destino: String): Triple<McpSession, List<McpTool>, McpToolResult?> = withContext(Dispatchers.IO) {
        val server = state.server(serverId) ?: throw IllegalStateException("Servidor da ponte removido.")
        val c = client(server)
        val session = c.session ?: c.connect()
        val tools = c.listTools(renewExpired = false)
        val status = if (tools.any { it.name == "estado_codex" }) runCatching {
            c.call("estado_codex", org.json.JSONObject().put("destino", destino), java.util.UUID.randomUUID().toString())
        }.getOrNull() else null
        Triple(c.session ?: session, tools, status)
    }

    suspend fun markBridge(serverId: String, session: McpSession?, tools: List<McpTool>, failure: Exception?) {
        val now = System.currentTimeMillis()
        save(state.copy(servers = state.servers.map { s -> if (s.id != serverId) s
            else if (failure != null || session == null) s.failed(failure ?: Exception("sem sessão"), now) else s.verified(session, tools, now) }))
    }

    /** Chamada direta à ponte fora de um fluxo: só cancelar (pedido seu) e estado_codex (leitura). */
    suspend fun callBridge(serverId: String, tool: String, arguments: org.json.JSONObject, expectedSession: String? = null): McpCallOutcome {
        require(tool in setOf("cancelar", "estado_codex")) { "Chamada direta não permitida." }
        val server = state.server(serverId) ?: return McpCallOutcome.Failed(McpFailureKind.UNSUPPORTED, "Servidor removido.", false)
        val c = clients[server.id] ?: return McpCallOutcome.Failed(McpFailureKind.EXPIRED, "Sem sessão viva da ponte neste processo.", false)
        return try { withContext(Dispatchers.IO) { McpCallOutcome.Success(c.call(tool, arguments, java.util.UUID.randomUUID().toString(), expectedSession = expectedSession)) } }
        catch (e: McpException) { McpCallOutcome.Failed(e.kind, e.message ?: e.kind.title, e.sent, e.retryAfter) }
    }

    /** Ponte parada ou trocada: encerra a sessão (DELETE) e volta a não verificado. */
    suspend fun closeBridge(serverId: String, note: String) {
        withContext(Dispatchers.IO) { clients.remove(serverId)?.close() }
        save(state.copy(servers = state.servers.map { if (it.id == serverId) it.copy(status = McpServerStatus.UNVERIFIED, lastResult = note) else it }))
    }

    /** Revogar o canal: apaga o segredo do cofre e desativa em todos os projetos. */
    suspend fun revokeBridge(serverId: String) {
        withContext(Dispatchers.IO) { clients.remove(serverId)?.close(); secrets.remove(serverId) }
        save(state.copy(servers = state.servers.map { if (it.id == serverId) it.copy(hasToken = false, activeProjects = emptySet(),
            status = McpServerStatus.UNVERIFIED, lastResult = "Pareamento revogado por você.") else it }))
    }

    // ---- Canal da CLI ----------------------------------------------------------------------------------------------------

    fun enableBridge() = act {
        val server = bridgeServer ?: LoopbackServer("cli", bridge::handle, maxBody = 16 * 1024).also { bridgeServer = it }
        val port = withContext(Dispatchers.IO) { server.start(BridgeDefaultPort) }
        bridge.boundPort = port
        bridgePort = port
        bridgeOn = true
        bridgeOpened = System.currentTimeMillis()
        bridgeWatch?.cancel()
        bridgeWatch = scope.launch {
            while (isActive && bridgeOn) {
                delay(30_000)
                val last = maxOf(bridge.lastRequest, bridgeOpened)
                if (System.currentTimeMillis() - last > BridgeIdleOff) { disableBridgeNow("Canal da CLI desligado após 15 minutos sem uso."); break }
                pairingCode?.let { if (System.currentTimeMillis() > pairingExpires) { pairingCode = null } }
            }
        }
        "Canal da CLI ligado em 127.0.0.1:$port (só neste aparelho). Gere um código para parear."
    }

    private fun disableBridgeNow(note: String?) {
        bridgeServer?.stop()
        bridgeServer = null
        bridge.cancelCode()
        bridgeOn = false
        bridgePort = -1
        pairingCode = null
        bridgeWatch?.cancel()
        note?.let { message = it }
    }

    fun disableBridge() = disableBridgeNow("Canal da CLI desligado. Pareamentos continuam válidos até você revogar.")

    fun newPairingCode(projectId: String, title: String) {
        if (!bridgeOn) { message = "Ligue o canal da CLI primeiro."; return }
        pairingCode = bridge.newCode(projectId, title)
        pairingExpires = System.currentTimeMillis() + BridgeCodeTtl
        bridgeOpened = System.currentTimeMillis()
    }

    fun revokePairing(id: String) {
        scope.launch(Dispatchers.IO) { bridge.revoke(id) }
        message = "Pareamento revogado. A CLI perde o acesso imediatamente."
    }

    fun decide(proposal: BridgeProposal, approve: Boolean) = act {
        bridge.decide(proposal.id, proposal.projectId, approve) { p -> chat.workflows.startNow(p.projectId, p.definitionId, WorkflowOrigin.CLI) }
    }

    fun shutdown() {
        disableBridgeNow(null)
        demo?.stop()
        clients.values.forEach { c -> runCatching { Thread { c.close() }.start() } }
    }
}
