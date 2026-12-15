package br.com.helena

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class HelenaThreadsTest {
    @Test fun legacyKeysRemainAndNewThreadsAreSeparate() {
        assertEquals("conversation", helenaThreadKey("conversation", null, LegacyHelenaThread))
        assertEquals("conversation-project", helenaThreadKey("conversation", "project", LegacyHelenaThread))
        assertNotEquals(helenaThreadKey("conversation", "project", "one"),
            helenaThreadKey("conversation", "project", "two"))
        assertNotEquals(helenaThreadKey("conversation", "project", "one"),
            helenaThreadKey("conversation", "another", "one"))
    }

    @Test fun archivedThreadKeepsTitleAndEmptyHistoryDoesNotRestoreDeletedLegacy() {
        val record = HelenaThread("one", "Plano de viagem", archived = true)
        assertEquals(listOf(record), readHelenaThreads(JSONArray().put(record.encode()).toString()))
        assertEquals(LegacyHelenaThread, readHelenaThreads(null).single().id)
        assertEquals(emptyList<HelenaThread>(), readHelenaThreads("[]"))
        assertEquals("Plano de viagem", helenaThreadTitle(" Plano\n de   viagem "))
    }
}
