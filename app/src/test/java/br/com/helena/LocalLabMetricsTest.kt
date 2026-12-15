package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalLabMetricsTest {
    private fun row(case: Int, output: String?, error: String?, operational: Boolean, failed: Boolean,
        first: Long?, tps: Double?, total: Long, rss: Long?): JSONObject = JSONObject()
        .put("case", case)
        .put("area", localLabCases[case - 1].group)
        .put("command", localLabCases[case - 1].command)
        .put("output", output ?: JSONObject.NULL)
        .put("error", error ?: JSONObject.NULL)
        .put("operational", operational)
        .put("executionFailed", failed)
        .put("firstTokenMs", first ?: JSONObject.NULL)
        .put("tokensPerSecond", tps ?: JSONObject.NULL)
        .put("totalMs", total)
        .put("sampledProcessPeakRssKiB", rss ?: JSONObject.NULL)

    private fun report(vararg rows: JSONObject): JSONObject = JSONObject()
        .put("suite", 2).put("state", "concluído").put("started", 1000L)
        .put("selection", JSONArray(listOf(1, 2)))
        .put("results", JSONArray().apply { rows.forEach { put(it) } })

    @Test
    fun classifiesRowsAndComputesRatesFromSavedData() {
        val ok = row(1, """{"acao":"abrir"}""", null, operational = true, failed = false, first = 100, tps = 10.0, total = 2000, rss = 204800)
        val timeout = row(2, null, "O modelo local demorou mais que o limite. Tente uma solicitação mais curta.",
            operational = false, failed = true, first = null, tps = null, total = 500, rss = null)
        val run = parseLabRun("LFM_QAD", "LFM3 1.7B QAD Q4_0", report(ok, timeout))

        assertEquals(2, run.executed)
        assertEquals(1, run.operationalHits)
        assertEquals(1, run.timeouts)
        assertEquals(1, run.errors)
        assertEquals(LabOutcome.OPERATIONAL, run.rows[0].outcome)
        assertEquals(LabOutcome.TIMEOUT, run.rows[1].outcome)
        assertEquals(0.5, run.stability!!, 1e-9)
        assertEquals(0.5, run.rate(run.operationalHits)!!, 1e-9)
        assertEquals(100.0, run.firstTokenAvgMs!!, 1e-9)
        assertEquals(10.0, run.tokensPerSecondAvg!!, 1e-9)
        assertEquals(2500L, run.totalMsSum)
        assertEquals(204800L, run.peakRssKiB)
        assertEquals(LabAreaCount(1, 2), run.area["Intenção"])
    }

    @Test
    fun emptyRunReturnsNullsInsteadOfInventedValues() {
        val run = parseLabRun("MiniCPM", "MiniCPM5-2B", JSONObject().put("state", "interrompido").put("results", JSONArray()))
        assertEquals(0, run.executed)
        assertNull(run.rate(run.operationalHits))
        assertNull(run.stability)
        assertNull(run.firstTokenAvgMs)
        assertNull(run.peakRssKiB)
    }
    @Test
    fun preservesLegacyOperationalResultsAndFailures() {
        val ok = JSONObject().put("case", 1).put("output", """{"acao":"abrir"}""").put("correct", true)
        val timeout = JSONObject().put("case", 2).put("output", JSONObject.NULL).put("correct", false)
            .put("error", "O modelo local demorou mais que o limite.")
        val run = parseLabRun("legacy", "Relatório legado", report(ok, timeout).put("suite", 1))

        assertEquals(1, run.operationalHits)
        assertEquals(LabOutcome.OPERATIONAL, run.rows[0].outcome)
        assertEquals(1, run.timeouts)
        assertEquals(0.5, run.stability!!, 1e-9)
    }
}
