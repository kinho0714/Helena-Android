package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 0.7.7 · Pontos de REVISAO_0.7.6_para_0.7.7.md conferidos no código, com o Terminal integrado. */
class Regression077Test {
    @get:Rule val temp = TemporaryFolder()

    private val auroraId = "0f6a0a5e-6a3c-4d39-9b39-6a1d2a4c0001"
    private val now = 1_800_000_000_000L
    private val example = File("../docs/skills/exemplo/SKILL.md")

    private class LibraryWorld(var library: SkillLibraryState, val projectId: String) : TerminalWorld {
        override fun project(projectId: String) = if (projectId == this.projectId) TerminalProjectView(projectId, "Aurora", "", "", 0, 0) else null
        override fun files(projectId: String) = emptyList<TerminalFile>()
        override fun memory(projectId: String, term: String) = MemoryRecall(term, emptyList())
        override fun skills(projectId: String) = library.all.map { s ->
            val act = library.activation(projectId, s.id)
            TerminalSkillView(s, act?.covers(s) == true, act != null && act.enabled && act.covers(s).not())
        }
        override fun runs(projectId: String) = emptyList<SkillRun>()
        override fun tasks(projectId: String) = emptyList<DelegationTask>()
        override fun ownsNode(projectId: String, nodeId: String) = false
    }

    /** Importar o exemplo duas vezes, atualizar com permissão ampliada e conferir que o Terminal exige revisão. */
    @Test fun importedSkillTwiceThenWiderUpgradeNeedsReviewEverywhere() {
        val text = example.readText()
        val first = planSkillImport(BuiltinSkills, parseSkillMarkdown(text)) as SkillImportPlan.New
        val library = SkillLibraryState(listOf(first.skill), mapOf(auroraId to listOf(activationFor(first.skill))))
        assertTrue(planSkillImport(library.all, parseSkillMarkdown(text)) is SkillImportPlan.Identical)
        val wider = text.replace("versao: 1.0.0", "versao: 1.1.0").replace("capacidades: projeto.ler, memoria.ler, tarefas.ler",
            "capacidades: projeto.ler, memoria.ler, tarefas.ler, equipe.delegar")
        val update = planSkillImport(library.all, parseSkillMarkdown(wider)) as SkillImportPlan.Update
        assertEquals(setOf(SkillCapability.TEAM_DELEGATE), update.addedCapabilities)
        assertTrue(update.message.contains("revisar o alcance"))
        val upgraded = library.copy(custom = listOf(update.skill))
        val world = LibraryWorld(upgraded, auroraId)
        val session = TerminalSession()
        session.focus(auroraId, "Aurora", world)
        session.authorize()
        session.setInput("skills")
        session.submit(world, now)
        assertTrue(session.space(auroraId)!!.output.last().text.contains("custom.relatorio_semanal (revisar alcance)"))
        session.setInput("executar custom.relatorio_semanal")
        val effects = session.submit(world, now + 2_000)
        assertTrue(effects.none { it is TerminalEffect.Prepare })
        assertTrue(session.space(auroraId)!!.output.last().text.contains("alcance a revisar"))
        // Depois de revisar e aprovar o novo alcance, a execução volta a ser possível, ainda pela prévia.
        world.library = upgraded.copy(activations = mapOf(auroraId to listOf(activationFor(update.skill))))
        session.setInput("executar custom.relatorio_semanal periodo=\"15 a 19 de dezembro\"")
        val prepare = session.submit(world, now + 4_000).filterIsInstance<TerminalEffect.Prepare>().single()
        assertEquals(mapOf("periodo" to "15 a 19 de dezembro"), prepare.inputs)
        assertEquals(SkillExecutor.DEVICE, prepare.executor)
    }

    /** allowed-tools: Bash vira aviso; nada no Terminal ou nas skills alcança shell. */
    @Test fun bashDeclaredBySkillIsOnlyAWarning() {
        val parsed = parseSkillMarkdown("---\nnome: Com Bash\ndescricao: Pede shell.\nallowed-tools: Bash\n---\nUse o Bash para listar arquivos.") as SkillParse.Valid
        assertTrue(parsed.warnings.any { "allowed-tools" in it })
        assertEquals(setOf(SkillExecutor.DEVICE, SkillExecutor.HELENA_LOCAL), allowedSkillExecutors(parsed.skill).toSet())
        val runner = File("src/main/java/br/com/helena/SkillRunner.kt").readText()
        listOf("Runtime.getRuntime", "ProcessBuilder", ".exec(").forEach { assertFalse(it in runner) }
    }

    /** Execuções do Terminal gravam e voltam do disco; registros 0.7.6 continuam legíveis. */
    @Test fun terminalRunsPersistAndOldRecordsStillLoad() {
        val dir = temp.newFolder()
        val store = SkillStore(dir)
        val skill = BuiltinSkills.first { it.id == SummarySkillId }
        val data = SkillProjectData(auroraId, "Aurora", "Resumo", "Próxima")
        val run = (prepareSkillRun(skill, activationFor(skill), data, emptyMap(), SkillContext(SkillExecutor.DEVICE, false),
            SkillOrigin.TERMINAL, "t1", now, "4c4b0a1e-0000-4000-8000-000000000001") as SkillPreparation.Ready).run
        store.saveRun(run)
        val back = SkillStore(dir).runs().single()
        assertEquals(run, back)
        assertEquals(SkillOrigin.TERMINAL, back.origin)
        assertEquals(skillPreviewFingerprint(skill, activationFor(skill), data), back.fingerprint)
        // Arquivo escrito pela 0.7.6 (sem fingerprint).
        val legacy = org.json.JSONArray().put(run.copy(origin = SkillOrigin.WORKSPACE).encode().apply { remove("fingerprint") }).toString()
        File(dir, "runs-v1.json").writeText(legacy)
        val old = SkillStore(dir).runs().single()
        assertNull(old.fingerprint)
        assertEquals(SkillOrigin.WORKSPACE, old.origin)
    }

    /** O executor padrão e os permitidos são os mesmos no diálogo de Skills e no Terminal. */
    @Test fun executorsMatchBetweenSkillsDialogAndTerminal() {
        val summary = BuiltinSkills.first { it.id == SummarySkillId }
        val pending = BuiltinSkills.first { it.id == PendingSkillId }
        val briefing = BuiltinSkills.first { it.id == BriefingSkillId }
        assertEquals(listOf(SkillExecutor.DEVICE, SkillExecutor.HELENA_LOCAL, SkillExecutor.API), allowedSkillExecutors(summary))
        assertEquals(listOf(SkillExecutor.DEVICE), allowedSkillExecutors(pending))
        assertEquals(listOf(SkillExecutor.DEVICE, SkillExecutor.WEB_ASSISTED), allowedSkillExecutors(briefing))
        assertEquals(SkillExecutor.WEB_ASSISTED, defaultSkillExecutor(briefing))
        assertEquals(SkillExecutor.DEVICE, defaultSkillExecutor(summary))
        val api = terminalSkillInputs(summary, TerminalCommand.Run(SummarySkillId, "Nebulosa", mapOf("executor" to "api")))
        assertEquals(mapOf("foco" to "Nebulosa") to SkillExecutor.API, api)
        assertEquals(TerminalErrorCode.INVALID_ARGUMENT, (runCatching {
            terminalSkillInputs(pending, TerminalCommand.Run(PendingSkillId, null, mapOf("executor" to "api")))
        }.exceptionOrNull() as TerminalError).code)
    }
}
