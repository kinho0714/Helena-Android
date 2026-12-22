package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Visual086Test {
    @Test fun contagemNoLimiteNaoFingeExatidao() {
        assertEquals("3", visual086Count(3, 8))
        assertEquals("8+", visual086Count(8, 8))
        assertEquals("12", visual086Count(12, null))
        assertEquals("Nada esperando você", visual086NeedsHeadline(0, 8))
        assertEquals("1 coisa precisa de você", visual086NeedsHeadline(1, 8))
        assertEquals("8+ coisas precisam de você", visual086NeedsHeadline(8, 8))
    }

    @Test fun estadosTemPalavraEIconeProprios() {
        // Cor nunca é o único sinal: cada tom tem rótulo e ícone distintos.
        assertEquals(Visual086Tone.entries.size, Visual086Tone.entries.map { it.label }.toSet().size)
        assertEquals(Visual086Tone.entries.size, Visual086Tone.entries.map { it.icon }.toSet().size)
        // Falha, revisão, andamento e conclusão nunca se confundem.
        val core = listOf(WorkStatus.FAILED, WorkStatus.MANUAL, WorkStatus.RUNNING, WorkStatus.DONE).map(::visual086Tone)
        assertEquals(4, core.toSet().size)
        assertEquals(Visual086Tone.FAILED, visual086Tone(DelegationState.FAILED))
        assertEquals(Visual086Tone.REVIEW, visual086Tone(WorkflowRunState.APPROVAL))
        assertEquals(Visual086Tone.DONE, visual086Tone(SkillRunState.DONE))
        assertNotEquals(visual086Tone(OsItemKind.FAILED), visual086Tone(OsItemKind.APPROVAL))
    }

    @Test fun todosOsEstadosTemTom() {
        OsItemKind.entries.forEach { visual086Tone(it); assertTrue(visual086OpenVerb(it).isNotBlank()) }
        WorkStatus.entries.forEach { visual086Tone(it); visual086WorkRank(it) }
        DelegationState.entries.forEach { visual086Tone(it); visual086TaskRank(it) }
        WorkflowRunState.entries.forEach { visual086Tone(it) }
        SkillRunState.entries.forEach { visual086Tone(it) }
    }

    @Test fun ordemPoeOQueEsperaVoceAntes() {
        assertTrue(visual086WorkRank(WorkStatus.MANUAL) < visual086WorkRank(WorkStatus.RUNNING))
        assertTrue(visual086WorkRank(WorkStatus.FAILED) < visual086WorkRank(WorkStatus.DONE))
        assertTrue(visual086TaskRank(DelegationState.MANUAL) < visual086TaskRank(DelegationState.RUNNING))
        assertTrue(visual086RunNeedsYou(WorkflowRunState.FAILED))
        assertFalse(visual086RunNeedsYou(WorkflowRunState.RUNNING))
        assertFalse(visual086RunNeedsYou(WorkflowRunState.DONE))
    }

    @Test fun equipeAgrupadaPorEstado() {
        assertEquals(Visual086TeamGroup.WORKING, visual086TeamGroup(OfficeStatus(OfficeAvailability.AVAILABLE, OfficeActivity.WORKING)))
        assertEquals(Visual086TeamGroup.WAITING, visual086TeamGroup(OfficeStatus(OfficeAvailability.AVAILABLE, OfficeActivity.WAITING)))
        assertEquals(Visual086TeamGroup.ATTENTION, visual086TeamGroup(OfficeStatus(OfficeAvailability.UNKNOWN)))
        assertEquals(Visual086TeamGroup.READY, visual086TeamGroup(OfficeStatus(OfficeAvailability.CONFIGURED)))
        assertEquals("Não verificado", visual086TeamTag(OfficeStatus(OfficeAvailability.UNKNOWN)).second)
    }

    @Test fun maisMantemGruposEDestinos() {
        val go = LaCremeTargets({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
        val items = laCremeHubItems(LaCremeCounts(1, 0, 0, 0, 0, 0, 0, null, true, true), go)
        items.forEach { assertTrue(moreGroupTitle(it.group).isNotBlank()) }
        assertEquals(setOf("Trabalho", "Conhecimento", "Inteligência", "Preferências"), items.map { it.group }.toSet())
        assertEquals("Aparelho e preferências", moreGroupTitle("Preferências"))
        assertEquals("Outro", moreGroupTitle("Outro"))
    }
}
