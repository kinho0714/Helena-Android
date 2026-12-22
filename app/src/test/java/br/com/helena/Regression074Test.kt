package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.time.ZoneOffset

/** 0.7.6 · Regressões por ID do relatório físico da 0.7.4, verificadas contra o código da 0.7.5. */
class Regression074Test {
    @get:Rule val temp = TemporaryFolder()

    // ---- 074-01 · importação por lote e parte ---------------------------------------------------------

    @Test fun reimportAndResumeDoNotDuplicateProposalsOrDocuments() {
        val body = "# Dossiê\n## Jogo de animais\n\n- Tipo: projeto de jogo.\n- Estado: pausado.\n- Referência criativa: Naruto Card Game.\n" +
            "## Vila Sônia\n\n- Tipo: projeto de jogo.\n- Nome anterior do mesmo projeto: Sandbox3D."
        val md = inspectBrainMarkdown(body.toByteArray())
        val graph = BrainGraph().addBrainDocument(md, "dossie.md", null, null, 10, extract = false)
        assertEquals(graph.documents, graph.addBrainDocument(md, "copia.md", null, null, 11, extract = false).documents)
        val doc = graph.documents.single()
        val first = sectionFacts(graph, doc, body, 12)
        // Projeto, nome anterior e referência ficam separados.
        val project = first.filter { it.to?.kind == BrainKind.PROJECT }.map { it.to!!.title }
        assertTrue(project.any { "Jogo de animais" in it })
        assertTrue(first.any { it.to?.kind == BrainKind.REFERENCE && "Naruto" in it.to!!.title })
        assertFalse(project.any { "Naruto" in it })
        assertTrue(first.flatMap { listOfNotNull(it.to) }.any { "sandbox3d" in brainAliases(it) })
        // A mesma análise depois de reabrir o app não duplica a fila, e itens decididos não voltam.
        val again = sectionFacts(graph, doc, body, 99)
        val queue = mergeReview(emptyList(), first, emptySet())
        val reopened = mergeReview(queue, again, emptySet())
        assertEquals(queue.map { it.id }, reopened.map { it.id })
        assertEquals(queue.map { it.to?.id }, reopened.map { it.to?.id })
        val decided = queue.first().id
        assertTrue(mergeReview(queue.drop(1), again, setOf(decided)).none { it.id == decided })
        // Ledger: 503 na quinta parte de oito, retomada só do que falta após reabrir.
        var ledger = PartLedger()
        repeat(4) { ledger = ledger.mark(it, "OK · Nativo") }
        ledger = PartLedger.decode(ledger.mark(4, partFailure(HelenaApi.statusFailure(Engine.GEMINI, 503))).encode())
        assertEquals(listOf(4, 5, 6, 7), ledger.missing(8))
    }

    // ---- 074-02 · versão exata ------------------------------------------------------------------------

    @Test fun versionAnswerNeedsTheExactApprovedLine() {
        val q = "Qual é o próximo objetivo da versão 0.7.5 do laCreme?"
        val general = BrainNode("g", "laCreme", "Objetivo geral: integrar Android, Windows, Helena, zEric e G14.", BrainKind.KNOWLEDGE, BrainOrigin.USER, "Manual", 1, 1)
        val onlyGeneral = recallMemory(BrainGraph(nodes = listOf(general)), q)
        assertTrue(onlyGeneral.found.isEmpty())
        assertTrue(memoryAnswer(onlyGeneral).contains("Falta uma fonte aprovada"))
        // Duas versões do documento: vale a linha da 0.7.5, mesmo com a vizinha 0.7.6 aprovada.
        val v1 = BrainNode("v1", "laCreme roadmap", "0.7.5 Workspace\n0.7.6 Skills Engine", BrainKind.GOAL, BrainOrigin.USER, "Documento v2", 2, 2)
        val v0 = BrainNode("v0", "laCreme roadmap antigo", "0.7.4 Delegação assistida", BrainKind.GOAL, BrainOrigin.USER, "Documento v1", 1, 1)
        val answer = recallMemory(BrainGraph(nodes = listOf(general, v0, v1)), q)
        assertEquals("v1", answer.found.single().node.id)
        assertTrue("Workspace" in answer.found.single().node.body && "Skills" !in answer.found.single().node.body)
        assertEquals("v1", recallSources(answer).single().nodeId)
    }

    // ---- 074-03 · protocolo de ferramentas ------------------------------------------------------------

    @Test fun toolProtocolIsNeverShownAndRunsOnce() {
        val call = """{"ferramenta":"memoria.consultar","argumentos":{"consulta":"Vila Sônia e Sandbox3D"}}"""
        assertEquals("memoria.consultar", parseToolCall(call)!!.name)
        assertEquals("memoria.consultar", parseToolCall("```json\n$call\n```")!!.name)
        // Repetido ou embrulhado em texto: não executa e não aparece como resposta.
        assertNull(parseToolCall(call + call))
        assertNull(parseToolCall("Claro! $call"))
        for (bad in listOf("Claro! $call", call.take(30), "$call$call", """{"tool_calls":[{"function":"x"}]}""", """{"ferram"""))
            assertFalse(bad, safeAnswer("Vila Sônia e Sandbox3D são o mesmo projeto?", bad).contains("ferramenta"))
        assertEquals(ToolOutcome.REJECTED, executeTool(ToolCall("sistema.apagar"), ToolWorld(), fromModel = true).outcome)
        assertEquals(ToolOutcome.REJECTED, executeTool(ToolCall(HelenaTools.MemoryReorganize), ToolWorld(), fromModel = true).outcome)
        assertEquals(ToolOutcome.REJECTED, executeTool(ToolCall(HelenaTools.MemoryQuery, mapOf("consulta" to "x", "extra" to 1)), ToolWorld(), true).outcome)
        var calls = 0
        val world = ToolWorld(memory = { calls++; MemoryRecall(it, emptyList()) })
        executeTool(parseToolCall(call)!!, world, fromModel = true)
        assertEquals(1, calls)
        // JSON pedido explicitamente pelo usuário é preservado.
        assertEquals(call, safeAnswer("Responda em JSON com a ferramenta", call))
    }

    // ---- 074-04 · prontos no escritório e no chat ----------------------------------------------------

    @Test fun officeAndChatCountTheSameReadyEmployees() {
        val zTab = AccountTab(brainId("tab-zeric"), Provider.CHATGPT, "zEric", Provider.CHATGPT.home)
        val kTab = AccountTab(brainId("tab-kiin"), Provider.CLAUDE, "kiin", Provider.CLAUDE.home)
        val text = setOf(OfficePermission.OFFICE_TEXT)
        val zeric = Employee(brainId("zeric"), OfficeLink(OfficeKind.WEB, zTab.id), "zEric", enabled = true, permissions = text)
        val kiin = Employee(brainId("kiin"), OfficeLink(OfficeKind.WEB, kTab.id), "kiin", enabled = true, permissions = text)
        val router = Employee(brainId("router"), OfficeLink(OfficeKind.API, Engine.OPENROUTER.name), "Router", enabled = true, permissions = text)
        val gemini = Employee(brainId("gemini"), OfficeLink(OfficeKind.API, Engine.GEMINI.name), "Gemini", enabled = true, permissions = text)
        val registered = listOf(zeric, kiin, router)
        val available = OfficeStatus(OfficeAvailability.AVAILABLE)
        val candidates = listOf(
            WorkerCandidate(zeric, officeWebSource(zTab, false), available),
            WorkerCandidate(kiin, officeWebSource(kTab, false), OfficeStatus(OfficeAvailability.UNKNOWN)),
            // API cadastrada, disponível na rede, mas sem autorização de uso (política de custo): não está pronta.
            WorkerCandidate(router, officeApiSource(Engine.OPENROUTER), available, "modelo", allowsApi = false),
            WorkerCandidate(gemini, officeApiSource(Engine.GEMINI), available, "modelo", allowsApi = true))
        val members = teamMembers(withTaskActivity(candidates, emptyList()), registered, listOf(zTab, kTab))
        val ready = readyEmployeeIds(members)
        assertEquals(setOf(zeric.id), ready)
        val listing = executeTool(ToolCall(HelenaTools.ListTeam), ToolWorld(team = members)).text
        assertTrue(listing, listing.startsWith("**Equipe · 1 de 3 pronto(s) para texto**"))
        assertTrue(listing.contains("**Não verificados**") && listing.contains("kiin"))
        assertTrue(listing.contains("**Conexões sem cadastro na equipe**") && listing.contains("Gemini"))
        // A regra antiga do painel (sem allowsApi) contava 2: era a divergência do 074-04.
        val legacy = registered.count { e -> val c = candidates.first { it.employee == e }
            textReady(true, e.enabled, e.permissions, if (e.link.kind == OfficeKind.WEB) OfficeCapability.WEB_CONVERSATION in c.source.capabilities
                else OfficeCapability.TEXT in c.source.capabilities, c.status.availability, c.status.activity) }
        assertEquals(2, legacy)
        // Uma tarefa em execução deixa zEric ocupado nos dois lugares.
        val task = draftDelegation("Escreva", null, 1).let { t ->
            t.copy(approved = true, stages = listOf(t.stages.single().copy(attempt = Attempt.DISPATCHED,
                route = WorkerRoute(zeric.id, "zEric", zeric.link, null, true, false, "Teste"))))
        }
        val busy = teamMembers(withTaskActivity(candidates, listOf(task)), registered, listOf(zTab, kTab))
        assertTrue(readyEmployeeIds(busy).isEmpty())
    }

    // ---- 074-05 · modo, executor e pausa -------------------------------------------------------------

    @Test fun modeExecutorAndThermalPauseAreSeparate() {
        val thermal = "temperatura elevada (nível Android 4)"
        val status = executionStatus(RouteMode.LOCAL, true, "LFM3 1.7B", null, false, thermal)
        assertEquals(RouteMode.LOCAL.title, status.mode)
        assertNull(status.executor)
        assertTrue(status.pause!!.startsWith("Pausa térmica"))
        assertTrue(status.pause!!.contains("nada foi enviado à nuvem"))
        assertEquals("Helena Local · LFM3 1.7B", executionStatus(RouteMode.AUTO, true, "LFM3 1.7B", null, true, null).executor)
        assertEquals(PauseKind.PROVIDER, pauseKind("Gemini está indisponível (HTTP 503)."))
        assertEquals(PauseKind.MEMORY, pauseKind("Android sinalizou pouca RAM"))
        assertEquals(PauseKind.NONE, pauseKind(null))
        // Modo local nunca libera consulta externa, com ou sem consentimento.
        assertFalse(allowRemoteRecall(RouteMode.LOCAL, true, true, true))
        assertFalse(allowRemoteRecall(RouteMode.AUTO, true, true, true))
    }

    // ---- 074-06 · 503, 429 e espera ------------------------------------------------------------------

    @Test fun unavailableAndRateLimitAreDistinctAndShowTheWait() {
        val now = 1_800_000_000_000L
        val unavailable = HelenaApi.statusFailure(Engine.GEMINI, 503, retryAt("120", now))
        val limited = HelenaApi.statusFailure(Engine.GEMINI, 429, retryAt("30", now))
        val auth = HelenaApi.statusFailure(Engine.GEMINI, 401)
        assertEquals(ApiIssue.SERVER, unavailable.issue)
        assertEquals(ApiIssue.RATE, limited.issue)
        assertEquals(now + 120_000, unavailable.retryAfter)
        assertEquals(now + 30_000, limited.retryAfter)
        val zone = ZoneOffset.UTC
        val m503 = providerWaitMessage(Engine.GEMINI, unavailable, unavailable.retryAfter, now, zone)
        val m429 = providerWaitMessage(Engine.GEMINI, limited, limited.retryAfter, now, zone)
        assertTrue(m503.contains("HTTP 503") && m503.contains("não indica cota") && m503.contains("Retome a partir de"))
        assertTrue(m429.contains("HTTP 429") && !m429.contains("503"))
        assertTrue(providerWaitMessage(Engine.GEMINI, auth, null, now, zone).contains("autenticação"))
        assertTrue(m503.contains("nada é trocado de conta ou provedor"))
        // Espera local (nada enviado) mantém a causa.
        val local = ApiFailure("Gemini pediu uma pausa. Nada foi enviado agora.", ApiIssue.SERVER, now + 60_000, httpStatus = 503)
        assertTrue(providerWaitMessage(Engine.GEMINI, local, local.retryAfter, now, zone).contains("HTTP 503"))
        assertTrue(failureLabel(unavailable, now).startsWith("Serviço indisponível"))
        assertTrue(failureLabel(limited, now).startsWith("Limite de uso"))
        assertNotEquals(partFailure(unavailable), partFailure(limited))
        // Troca automática só com autorização explícita; timeout ambíguo nunca troca sozinho.
        assertFalse(autoSwitchAllowed(ApiIssue.SERVER, false))
        assertFalse(autoSwitchAllowed(ApiIssue.TIMEOUT, true))
    }

    // ---- Backup versionado (lacuna da 0.7.5) ------------------------------------------------------------

    private val p1 = "1b531c28-67c2-4237-b34d-aba926479151"
    private val p2 = "2c642d39-78d3-4348-a45e-bcb037580262"

    @Test fun backupV4KeepsSpacesAndSkillsWithoutSecrets() {
        val doc = temp.newFile().apply { writeText("# Aurora\n\n") }
        val node = brainId("nebulosa")
        val spaces = mapOf(p1 to SpaceLinks("Aplicativo com paleta Nebulosa.", "Testar contraste", setOf(node), emptySet()))
        val custom = (parseSkillMarkdown(java.io.File("../docs/skills/exemplo/SKILL.md").readText()) as SkillParse.Valid).skill
        val briefing = BuiltinSkills.first { it.id == BriefingSkillId }
        val skills = SkillLibraryState(listOf(custom), mapOf(p1 to listOf(activationFor(custom), activationFor(briefing))))
        val bytes = ByteArrayOutputStream().also {
            BackupArchive.write(it, PortableBackup(listOf(PortableProject(p1, "Aurora", doc)), emptyList(), spaces = spaces, skills = skills))
        }.toByteArray()
        val text = buildString { java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) { val e = zip.nextEntry ?: break; append(e.name).append('\n').append(zip.readBytes().toString(Charsets.UTF_8)) } } }
        assertTrue(text.contains("workspace/spaces.json") && text.contains("skills/library.json") && text.contains("Nebulosa"))
        for (secret in listOf("space-consent", "memoryToApi", "intelligence-", "cookie")) assertFalse(secret, text.contains(secret))
        val restored = BackupArchive.read(bytes.inputStream(), temp.newFolder())
        assertEquals(spaces, restored.spaces)
        assertEquals(skills, restored.skills)
        // Restauração em outro aparelho com o projeto já existente sob outro ID.
        val (merged, report) = mergeSpaceLinks(emptyMap(), restored.spaces, mapOf(p1 to p2), setOf(node))
        assertEquals("Testar contraste", merged.getValue(p2).next)
        assertEquals(1, report.spaces)
        val (lib, skillReport) = mergeSkillLibrary(SkillLibraryState(), restored.skills!!, mapOf(p1 to p2))
        assertEquals(listOf(custom), lib.custom)
        // Autorização de envio externo não volta sozinha: a briefing pede revisão; a skill local segue ativa.
        assertTrue(lib.activation(p2, custom.id)!!.covers(custom))
        assertFalse(lib.activation(p2, briefing.id)!!.covers(briefing))
        assertEquals(1, skillReport.needsReview)
    }

    @Test fun oldBackupsStillRestoreAndNewDataIsKept() {
        val doc = temp.newFile().apply { writeText("# Projeto\n\ntexto") }
        val v2 = ByteArrayOutputStream().also { BackupArchive.write(it, PortableBackup(listOf(PortableProject(p1, "Projeto", doc)), emptyList())) }.toByteArray()
        val old = BackupArchive.read(v2.inputStream(), temp.newFolder())
        assertTrue(old.spaces.isEmpty() && old.skills == null)
        java.util.zip.ZipInputStream(v2.inputStream()).use { zip ->
            assertEquals("manifest.json", zip.nextEntry!!.name)
            assertEquals(2, org.json.JSONObject(zip.readBytes().toString(Charsets.UTF_8)).getInt("version"))
        }
        val local = mapOf(p2 to SpaceLinks("Resumo novo", "", setOf(brainId("a")), setOf(brainId("b"))))
        val (unchanged, _) = mergeSpaceLinks(local, old.spaces, mapOf(p1 to p2), emptySet())
        assertEquals(local, unchanged)
        // Backup com dados antigos: o resumo local vence, vínculos se somam, referências inexistentes caem.
        val incoming = mapOf(p1 to SpaceLinks("Resumo antigo", "Próxima antiga", setOf(brainId("c"), brainId("fantasma"), brainId("b")), setOf(brainId("a"))))
        val (merged, report) = mergeSpaceLinks(local, incoming, mapOf(p1 to p2), setOf(brainId("a"), brainId("b"), brainId("c")))
        val result = merged.getValue(p2)
        assertEquals("Resumo novo", result.summary)
        assertEquals("Próxima antiga", result.next)
        assertEquals(setOf(brainId("a"), brainId("c")), result.linked)
        assertEquals(setOf(brainId("b")), result.excluded)
        assertEquals(1, report.droppedLinks)
        assertEquals(1, report.keptLocal)
        // Projeto sem correspondência não recebe vínculos.
        assertEquals(1, mergeSpaceLinks(emptyMap(), incoming, emptyMap(), emptySet()).second.skipped)
        // Raiz de projeto remapeada.
        val rooted = mapOf(p1 to SpaceLinks("", "", setOf(brainProjectId(p1)), emptySet()))
        assertEquals(setOf(brainProjectId(p2)), mergeSpaceLinks(emptyMap(), rooted, mapOf(p1 to p2), setOf(brainProjectId(p2))).first.getValue(p2).linked)
    }

    @Test fun skillRestoreNeverOverwritesLocalVersions() {
        val custom = (parseSkillMarkdown(java.io.File("../docs/skills/exemplo/SKILL.md").readText()) as SkillParse.Valid).skill
        val local = SkillLibraryState(listOf(custom.copy(version = "2.0.0", instructions = "Versão local")), mapOf(p2 to listOf(activationFor(custom).copy(enabled = false))))
        val incoming = SkillLibraryState(listOf(custom), mapOf(p1 to listOf(activationFor(custom)), p2 to listOf(activationFor(custom))))
        val (merged, report) = mergeSkillLibrary(local, incoming, mapOf(p1 to p2))
        assertEquals("Versão local", merged.custom.single().instructions)
        assertEquals(1, report.keptLocal)
        assertFalse(merged.activation(p2, custom.id)!!.enabled)
        assertEquals(1, report.dropped)
        assertEquals(0, report.activations)
        val (again, r2) = mergeSkillLibrary(merged, SkillLibraryState(listOf(merged.custom.single())), emptyMap())
        assertEquals(merged, again)
        assertEquals(1, r2.identical)
    }

    @Test fun tamperedBackupIsRejected() {
        val doc = temp.newFile().apply { writeText("# P\n\nx") }
        val bad = SpaceLinks("senha: hunter22", "", emptySet(), emptySet())
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.write(ByteArrayOutputStream(), PortableBackup(listOf(PortableProject(p1, "P", doc)), emptyList(), spaces = mapOf(p1 to bad)))
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.write(ByteArrayOutputStream(), PortableBackup(listOf(PortableProject(p1, "P", doc)), emptyList(), spaces = mapOf(p2 to SpaceLinks("a"))))
        }
    }
}
