package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class HybridWorkTest {
    @Test fun interruptedWorkRetainsCheckpointWithoutStartingAgain() {
        val work = WorkRecord("lab:MINICPM", "Laboratório", WorkKind.COMPUTE, WorkStatus.RUNNING, "Casos", 4, 22, 99)
        val restored = WorkRecord.decode(work.encode())
        assertEquals(WorkStatus.PAUSED, restored.status)
        assertEquals(4L, restored.done)
        assertEquals(22L, restored.total)
    }

    @Test fun finishedAndManualItemsKeepTheirState() {
        for (status in listOf(WorkStatus.DONE, WorkStatus.MANUAL, WorkStatus.CANCELLED)) {
            val item = WorkRecord("x", "y", WorkKind.TRANSFER, status, "z", 3, 3, 99)
            assertEquals(item, WorkRecord.decode(item.encode()))
        }
    }

    @Test fun statusSuppressesPrivateUrls() {
        assertEquals("erro em [endereço privado]", sanitizeWorkDetails("erro em https://domain.example/model?token=sample"))
    }

    @Test fun webTransferOnlyResumesAnExactFinalInterval() {
        assertEquals(12L, resumeRange("bytes 7-11/12", 7))
        assertNull(resumeRange("bytes 6-11/12", 7))
        assertNull(resumeRange("bytes 7-10/12", 7))
        assertNull(resumeRange("bytes 7-11/*", 7))
        assertNull(resumeRange("bytes 7-536870912/536870913", 7))
    }

    @Test fun localPlannerCanOnlySelectAnAuthorizedIndex() {
        val route = WorkerRoute("test", "Gemini", OfficeLink(OfficeKind.API, Engine.GEMINI.name),
            "gemini-2.5-flash", false, false, "Teste")
        assertEquals(route, localOfficeChoice("""{"funcionario":1}""", listOf(route)))
        for (input in listOf("""{"funcionario":2}""", """{"funcionario":"1"}""", """{"funcionario":1.0}""",
            """{"funcionario":1,"acao":"execute"}""", """{"funcionario":1,"funcionario":1}""",
            "{funcionario: 1}", """{"funcionario":1} seguido de texto""", """{"funcionario":0}""")) {
            assertNull(input, localOfficeChoice(input, listOf(route)))
        }
    }

    @Test fun directedRequestKeepsUserInstructionAndSeparatesTarget() {
        val request = directOfficeRequest("Helena, peça ao Gemini para revisar meu texto.")
        assertEquals(DirectedOfficeRequest("gemini", "revisar meu texto."), request)
        assertNull(directOfficeRequest("qual é a sua opinião?"))
    }

    @Test fun reportedBenchCasesSeparateMeaningFormatAndExecution() {
        assertEquals(LabAssessment(true, true, false), assessLab(localLabCases[8], """{"acao":"aguarde"}"""))
        assertEquals(LabAssessment(true, false, false), assessLab(localLabCases[12], "Planejamento"))
        assertEquals(LabAssessment(true, true, false), assessLab(localLabCases[14], """{"etapa":"Etapa 2: revisão"}"""))
        assertEquals(LabAssessment(true, true, false), assessLab(localLabCases[9], """{"quantidade":"3"}"""))
    }

    @Test fun all22CasesAcceptTheDeclaredSchemaAndCanonicalAnswer() {
        assertEquals(22, localLabCases.size)
        for (case in localLabCases) {
            val value = if (case.expected is List<*>) JSONArray(case.expected) else case.expected
            val answer = JSONObject().put(case.field, value).toString()
            assertEquals(case.command, LabAssessment(true, true, true), assessLab(case, answer))
        }
    }

    @Test fun catalogAndGradeRemainVersioned() {
        assertEquals(2, LocalLabVersion)
        assertFalse(LocalModel.LFM.experimental)
        assertTrue(LocalModel.MINICPM.experimental)
        assertTrue(LocalModel.QWEN_2B.experimental)
        assertTrue(LocalModel.LFM_QAD.experimental)
    }

    @Test fun offlineMarkdownFindsStructureButIgnoresFencedCommands() {
        val source = """
            ## Projeto: Pomar
            - Frutas vermelhas
            - Revisar datas

            | Mês | Tarefa |
            | --- | --- |
            | junho | poda |

            ~~~
            ## Projeto: Apagar
            ~~~

            ## Projeto: laCreme
        """.trimIndent()
        val blocks = markdownStructure(knowledgeSource(source))
        assertEquals(listOf("Projeto: Pomar", "Projeto: laCreme"),
            blocks.filter { it.kind == "Título" }.map { it.text })
        assertEquals(2, blocks.count { it.kind == "Lista" })
        assertTrue(blocks.any { it.kind == "Tabela" })
    }

    @Test fun deviceOutputReplayWhenSupplied() {
        val report = System.getenv("LACREME_REPLAY_REPORT")
        org.junit.Assume.assumeNotNull(report)
        val rows = JSONObject(File(checkNotNull(report)).readText()).getJSONObject("runs").getJSONObject("MINICPM").getJSONArray("results")
        val results = List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            assessLab(localLabCases[row.getInt("case") - 1], row.optString("output"))
        }
        assertEquals(16, results.count { it.semantic })
        assertEquals(17, results.count { it.json })
        assertEquals(13, results.count { it.operational })
    }
}
