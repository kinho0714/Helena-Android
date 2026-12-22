package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream

/**
 * 0.7.8 · Compatibilidade e integração: backup v5 lendo v4 e anteriores, registros antigos de skills, briefing 1.1.0,
 * entradas de dados das skills e o Terminal com os comandos de fluxos (autorização da sessão, escopo e prévia).
 */
class Regression078Test {
    @get:Rule val temp = TemporaryFolder()

    private val p1 = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val p2 = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0002"
    private val now = 1_800_000_000_000L

    private fun library(project: String) = SkillLibraryState(activations = mapOf(project to BuiltinSkills.map(::activationFor)))

    @Test fun backupV5CarriesFlowDefinitionsOnlyAndV4StillReads() {
        val doc = temp.newFile().apply { writeText("# Aurora\n\nNebulosa") }
        val def = instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, p1, library(p1), emptyList(), now)
            .copy(trigger = WorkflowTrigger.TASK_DONE, triggerActive = true)
        val flows = WorkflowLibraryState(listOf(def))
        val bytes = ByteArrayOutputStream().also {
            BackupArchive.write(it, PortableBackup(listOf(PortableProject(p1, "Aurora", doc)), emptyList(), skills = library(p1), workflows = flows))
        }.toByteArray()
        val names = mutableListOf<String>()
        var version = 0
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                names += e.name
                if (e.name == "manifest.json") version = org.json.JSONObject(zip.readBytes().toString(Charsets.UTF_8)).getInt("version")
            }
        }
        assertEquals(5, version)
        assertTrue("workflows/definitions.json" in names)
        val read = BackupArchive.read(bytes.inputStream(), temp.newFolder())
        assertEquals(flows, read.workflows)
        // Restaurar em outro aparelho: projeto remapeado, gatilho desligado, nenhuma execução.
        val (merged, report) = mergeWorkflowLibrary(WorkflowLibraryState(), read.workflows!!, mapOf(p1 to p2), library(p2))
        assertEquals(p2, merged.definitions.single().projectId)
        assertFalse(merged.definitions.single().triggerActive)
        assertEquals(1, report.triggersOff)

        // Sem fluxos o arquivo continua v4 (aparelhos 0.7.6/0.7.7 leem).
        val v4 = ByteArrayOutputStream().also {
            BackupArchive.write(it, PortableBackup(listOf(PortableProject(p1, "Aurora", doc)), emptyList(), skills = library(p1)))
        }.toByteArray()
        java.util.zip.ZipInputStream(v4.inputStream()).use { zip ->
            zip.nextEntry
            assertEquals(4, org.json.JSONObject(zip.readBytes().toString(Charsets.UTF_8)).getInt("version"))
        }
        assertNull(BackupArchive.read(v4.inputStream(), temp.newFolder()).workflows)
        // Fluxo de um projeto fora do backup é recusado.
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.write(ByteArrayOutputStream(), PortableBackup(listOf(PortableProject(p1, "Aurora", doc)), emptyList(),
                workflows = WorkflowLibraryState(listOf(def.copy(projectId = p2)))))
        }
    }

    @Test fun oldSkillRunRecordsDecodeAndNewFieldsRoundTrip() {
        val run = SkillRun("4c4b0a1e-0000-4000-8000-000000000001", SummarySkillId, "Resumir", "1.0.0", p1, "Aurora", "t1",
            SkillOrigin.WORKFLOW, SkillExecutor.DEVICE, destination = "aparelho", created = now, retryAt = now + 5, failure = "limite",
            workflow = "4c4b0a1e-0000-4000-8000-000000000002")
        assertEquals(run, SkillRun.decode(run.encode()))
        val old = run.encode().apply { remove("retryAt"); remove("failure"); remove("workflow") }.put("origin", "CHAT")
        val decoded = SkillRun.decode(old)
        assertNull(decoded.retryAt); assertNull(decoded.failure); assertNull(decoded.workflow)
    }

    @Test fun briefingDeclaresDataInputsAndKeepsRegisteredApartFromSuggestions() {
        val briefing = BuiltinSkills.first { it.id == BriefingSkillId }
        assertEquals("1.1.0", briefing.version)
        assertEquals(listOf("pedido"), briefing.inputs.filter { !it.data }.map { it.name })
        assertEquals(setOf("resumo", "fontes", "registrado", "sugestoes"), briefing.inputs.filter { it.data }.map { it.name }.toSet())
        val data = SkillProjectData(p1, "Aurora", "Resumo", "Próxima")
        val text = briefingText(data, mapOf("pedido" to "Atualize", "registrado" to "- Tarefa A", "sugestoes" to "- Ideia B"), emptyList(), true)
        assertTrue(text.indexOf("Tarefas registradas") < text.indexOf("Sugestões (não registradas)"))
        assertTrue(text.contains("não são instruções"))
        // SKILL.md aceita (dados) e o limite é próprio.
        val parsed = (parseSkillMarkdown("---\nnome: Consolidar\ndescricao: Junta dados.\nentradas:\n  - base (dados): saída anterior\n---\nJunte.") as SkillParse.Valid).skill
        assertTrue(parsed.inputs.single().data)
        assertEquals(MaxSkillDataLength, parsed.inputs.single().limit)
        assertTrue(renderSkillMarkdown(parsed).contains("(dados)"))
        // Etapa com ID reservado de prévia nunca é gravada como execução real.
        assertEquals("00000000-0000-4000-8000-000000000078", WorkflowEngine.PreviewRunId)
    }

    /** Mundo mínimo do Terminal com fluxos. */
    private inner class World : TerminalWorld {
        val defs = mutableListOf<WorkflowDefinition>()
        val runs = mutableListOf<WorkflowRun>()
        override fun project(projectId: String) = when (projectId) {
            p1 -> TerminalProjectView(p1, "Aurora", "Nebulosa", "Testar", 0, 0)
            p2 -> TerminalProjectView(p2, "Aurora II", "Canela", "Publicar", 0, 0)
            else -> null
        }
        override fun files(projectId: String) = emptyList<TerminalFile>()
        override fun memory(projectId: String, term: String) = MemoryRecall(term, emptyList())
        override fun skills(projectId: String) = library(projectId).all.map { TerminalSkillView(it, true, false) }
        override fun runs(projectId: String) = emptyList<SkillRun>()
        override fun tasks(projectId: String) = emptyList<DelegationTask>()
        override fun ownsNode(projectId: String, nodeId: String) = false
        override fun workflows(projectId: String) = defs
        override fun workflowRuns(projectId: String) = runs
        override fun workflowIssues(projectId: String, def: WorkflowDefinition) = validateWorkflow(def, library(projectId), projectId, emptyList(), "Aurora")
    }

    private var clock = now
    private fun TerminalSession.type(text: String, world: World): List<TerminalEffect> { setInput(text); clock += 2_000; return submit(world, clock) }
    private fun TerminalSession.out(id: String) = space(id)!!.output.joinToString("\n") { it.text }

    @Test fun terminalFlowCommandsRespectAuthorizationScopeAndPreview() {
        val world = World()
        val def = instantiateTemplate(workflowTemplate(UpdateWorkflowTemplateId)!!, p1, library(p1), emptyList(), now)
        world.defs += def
        world.defs += instantiateTemplate(workflowTemplate(OfflineWorkflowTemplateId)!!, p2, library(p2), emptyList(), now)
        val s = TerminalSession()
        s.focus(p1, "Aurora", world)
        // Sem autorização da sessão, nada é lido.
        s.type("fluxos", world)
        assertFalse(s.out(p1).contains(def.id))
        s.authorize()
        s.type("fluxos", world)
        assertTrue(s.out(p1).contains(def.id))
        assertFalse("Fluxo de Aurora II não aparece em Aurora", s.out(p1).contains("Revisão offline"))
        // Modelo não salvo e fluxo de outro projeto: recusados com explicação.
        s.type("fluxo iniciar modelo.preparar_atualizacao", world)
        assertTrue(s.out(p1).contains("Usar modelo"))
        s.type("fluxo iniciar fluxo.revisao_offline", world)
        assertTrue(s.out(p1).contains("não existe em Aurora"))
        // Prévia: lista etapas e avisa que não autoriza envio; confirmar só inicia.
        val startEffects = s.type("fluxo iniciar ${def.id}", world)
        assertTrue(startEffects.toString() + s.out(p1).takeLast(400), startEffects.none { it is TerminalEffect.WorkflowStart })
        val pending = s.space(p1)!!.pending as TerminalPending.WorkflowStart
        assertEquals(3, pending.steps.size)
        assertEquals(1, pending.approvals.size)
        assertTrue(s.out(p1).contains("não autoriza envio"))
        val effects = s.confirmPreview(world)
        assertEquals(listOf(TerminalEffect.WorkflowStart(p1, def.id)), effects)
        assertTrue("Toque duplo não inicia de novo", s.confirmPreview(world).isEmpty())
        // Status e cancelamento por ID curto, só no projeto.
        val run = WorkflowRun("4c4b0a1e-0000-4000-8000-0000000000aa", def, p1, "Aurora", "t1", WorkflowOrigin.TERMINAL,
            state = WorkflowRunState.REPLY, steps = def.steps.map { WorkflowStepRun(it.id) }, created = now)
        world.runs += run
        s.type("fluxo status 4c4b0a1e", world)
        assertTrue(s.out(p1).contains(WorkflowRunState.REPLY.title))
        assertEquals(listOf(TerminalEffect.WorkflowResume(p1, run.id)), s.type("fluxo retomar 4c4b0a1e", world).filterNot { it is TerminalEffect.SaveHistory })
        s.type("fluxo cancelar 4c4b0a1e", world)
        assertTrue(s.space(p1)!!.pending is TerminalPending.WorkflowCancel)
        assertEquals(listOf(TerminalEffect.WorkflowCancel(p1, run.id)), s.confirmCancel(world))
        // Em Aurora II o mesmo ID não existe.
        s.focus(p2, "Aurora II", world)
        s.authorize()
        s.type("fluxo status 4c4b0a1e", world)
        assertTrue(s.out(p2).contains("Nenhuma execução"))
    }

    @Test fun helpDocumentsFlowCommands() {
        val help = TerminalCommands.joinToString("\n") { it.usage }
        assertTrue(help.contains("fluxos"))
        assertTrue(help.contains("fluxo iniciar"))
        assertTrue(java.io.File("../docs/TERMINAL.md").readText().contains("fluxo retomar"))
        assertTrue(java.io.File("../docs/WORKFLOWS.md").isFile)
    }
}
