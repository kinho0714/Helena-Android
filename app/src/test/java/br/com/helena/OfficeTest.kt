package br.com.helena

import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class OfficeTest {
    @get:Rule val temp = TemporaryFolder()

    private fun employee(link: OfficeLink, name: String = "Pesquisa") =
        Employee(UUID.randomUUID().toString(), link, name)

    @Test fun candidatesFollowConfiguredTabsApisAndLocalModels() {
        val chatgpt = officeWebSource(newTab(Provider.CHATGPT), true)
        val claude = officeWebSource(newTab(Provider.CLAUDE), false)
        val qwen = officeLocalSource(LocalModel.QWEN)
        val team = listOf(employee(chatgpt.link))
        assertEquals(listOf(claude, qwen), officeCandidates(listOf(chatgpt, claude, qwen), team))
        val gemini = officeApiSource(Engine.GEMINI)
        assertEquals(listOf(claude, qwen, gemini), officeCandidates(listOf(chatgpt, claude, qwen, gemini), team))
    }

    @Test fun twoTabsFromSameProviderHaveDifferentLinksAndProfiles() {
        val first = newTab(Provider.CHATGPT, "Trabalho")
        val second = newTab(Provider.CHATGPT, "Pessoal")
        assertNotEquals(officeWebSource(first, true).link, officeWebSource(second, true).link)
        assertNotEquals(officeWebSource(first, true).profile, officeWebSource(second, true).profile)
        assertEquals(officeWebSource(first, true).link, officeWebSource(first.copy(label = "Novo nome"), true).link)
    }

    @Test fun profileIsResolvedFromExistingTabWithoutRestoringAnEmail() {
        val tab = newTab(Provider.CLAUDE, "Trabalho", email = "private@example.org")
        val office = employee(officeWebSource(tab, false).link)
        val plan = planOfficeTabRestore(listOf(tab), listOf(tab.toPortableTab(true)!!)) { null }
        assertEquals(listOf(tab), plan.tabs)
        assertEquals(tab.id, mergeOffice(emptyList(), listOf(office), plan.bindings).single().link.target)
        val newPlan = planOfficeTabRestore(emptyList(), listOf(tab.toPortableTab(true)!!)) { null }
        assertNull(newPlan.tabs.single().email)
        assertNotEquals(tab.profile, newPlan.tabs.single().profile)
    }

    @Test fun removingEmployeeLeavesOriginalTabAndMakesItACandidateAgain() {
        val tab = newTab(Provider.CHATGPT)
        val source = officeWebSource(tab, true)
        val member = employee(source.link)
        assertTrue(officeCandidates(listOf(source), listOf(member)).isEmpty())
        assertEquals(listOf(source), officeCandidates(listOf(source), listOf(member).filterNot { it.id == member.id }))
        assertEquals(tab.id, source.link.target)
    }

    @Test fun editingAndSerializingKeepsIdentityHistoryAndPermissions() {
        val member = employee(officeApiSource(Engine.GEMINI).link).record(OfficeEvent.ADDED, 1)
        val edited = member.copy(name = "Minha pesquisa", specialties = officeSpecialties("Revisão, busca, revisão, "),
            permissions = setOf(OfficePermission.OFFICE_TEXT), enabled = true, preference = OfficePreference.PREFERRED)
            .record(OfficeEvent.UPDATED, 2)
        val read = decodeOffice(JSONArray(encodeOffice(listOf(edited)).toString())).single()
        assertEquals(edited, read)
        assertEquals(member.id, read.id)
        assertEquals(listOf("Revisão", "busca"), read.specialties)
    }

    @Test fun historyIsBoundedAndTracksOnlyTransitions() {
        var member = employee(officeApiSource(Engine.GEMINI).link)
        repeat(45) { member = member.record(OfficeEvent.WORK_ENDED, it.toLong()) }
        assertEquals(30, member.history.size)
        assertEquals(15L, member.history.first().at)
        assertNull(officeActivityEvent(OfficeActivity.WAITING, OfficeActivity.WAITING))
        assertEquals(OfficeEvent.WORK_STARTED, officeActivityEvent(OfficeActivity.WAITING, OfficeActivity.WORKING))
        assertEquals(OfficeEvent.WORK_ENDED, officeActivityEvent(OfficeActivity.WORKING, OfficeActivity.IDLE))
    }

    @Test fun webStatusNeedsEvidenceAndNeverTreatsUnknownAsAuthenticated() {
        assertEquals(OfficeAvailability.UNKNOWN, officeWebStatus(true, true, false, false,
            false, null, OfficeActivity.IDLE).availability)
        assertEquals(OfficeAvailability.AVAILABLE, officeWebStatus(true, true, false, false,
            false, TabSession.ACTIVE, OfficeActivity.IDLE).availability)
        assertEquals(OfficeActivity.WAITING, officeWebStatus(true, true, false, true,
            false, TabSession.ACTIVE, OfficeActivity.IDLE).activity)
        assertEquals(OfficeAvailability.UNAVAILABLE, officeWebStatus(true, false, false, false,
            false, TabSession.WEBVIEW_REQUIRED, OfficeActivity.IDLE).availability)
    }

    @Test fun apiStatusSeparatesConfigurationAvailabilityAndWork() {
        assertEquals(OfficeAvailability.CONFIGURED, officeApiStatus(true, true, false, false, null).availability)
        assertEquals(OfficeAvailability.UNAVAILABLE, officeApiStatus(false, true, false, false,
            "Última geração respondeu").availability)
        assertEquals(OfficeActivity.WORKING, officeApiStatus(true, true, true, false, null).activity)
        assertEquals(OfficeAvailability.AVAILABLE, officeApiStatus(true, true, false, false,
            "API acessível no último teste").availability)
        assertEquals(OfficeAvailability.CONFIGURED, officeApiStatus(true, false, false, false,
            "API acessível no último teste").availability)
    }

    @Test fun sameNameDifferentAccountIsNeverBoundOnRestore() {
        val existing = newTab(Provider.CHATGPT, "Conta 1", email = "someone@example.org")
        val foreign = newTab(Provider.CHATGPT, "Conta 1")
        val member = employee(officeWebSource(foreign, true).link)
        val plan = planOfficeTabRestore(listOf(existing), listOf(foreign.toPortableTab(true)!!)) { null }
        assertEquals(listOf(existing), plan.tabs)
        assertTrue(mergeOffice(emptyList(), listOf(member), plan.bindings).isEmpty())
    }

    @Test fun repeatedRestoreDoesNotDuplicateOrOverwriteExistingTeam() {
        val original = newTab(Provider.CLAUDE, "Pesquisa")
        val member = employee(officeWebSource(original, false).link)
        val entries = listOf(original.toPortableTab(true)!!)
        val first = planOfficeTabRestore(emptyList(), entries) { null }
        val restored = mergeOffice(emptyList(), listOf(member), first.bindings).map { it.copy(name = "Nome editado") }
        val next = planOfficeTabRestore(first.tabs.map { it.copy(label = "Aba editada") }, entries, first.bindings::get)
        assertEquals(first.bindings, next.bindings)
        assertEquals(1, next.tabs.size)
        assertEquals(restored, mergeOffice(restored, listOf(member), next.bindings))
    }

    @Test fun portableBackupRestoresTeamWithoutPermissionsOrActivity() {
        val tab = newTab(Provider.CUSTOM, "Qwen", "https://example.org/chat?token=private-token", "private@example.org")
        val member = employee(officeWebSource(tab, false).link).copy(
            enabled = true, permissions = setOf(OfficePermission.OFFICE_FILES),
            specialties = listOf("Pesquisa"), preference = OfficePreference.RESERVE
        ).record(OfficeEvent.WORK_STARTED, 1)
        val snapshot = PortableBackup(emptyList(), listOf(tab.toPortableTab(true)!!), listOf(member))
        val bytes = ByteArrayOutputStream().also { BackupArchive.write(it, snapshot) }.toByteArray()
        val manifest = ZipInputStream(bytes.inputStream()).use {
            assertEquals("manifest.json", it.nextEntry.name)
            it.readBytes().toString(Charsets.UTF_8)
        }
        for (excluded in listOf("private-token", "private@example.org", "permissions", "history", "enabled")) {
            assertFalse(manifest.contains(excluded))
        }
        val decoded = BackupArchive.read(bytes.inputStream(), temp.newFolder())
        assertEquals(member.portable(), decoded.employees.single())
        val plan = planOfficeTabRestore(emptyList(), decoded.tabs) { null }
        val merged = mergeOffice(emptyList(), decoded.employees, plan.bindings).single()
        assertEquals(plan.tabs.single().id, merged.link.target)
        assertEquals(OfficeEvent.RESTORED, merged.history.single().event)
        assertFalse(merged.enabled)
    }

    @Test fun v1BackupStillRestoresWithoutAnOffice() {
        val bytes = ByteArrayOutputStream().also { buffer ->
            ZipOutputStream(buffer).use {
                it.putNextEntry(ZipEntry("manifest.json"))
                it.write("""{"format":"lacreme-portable","version":1,"projects":[],"tabs":[{"provider":"CLAUDE","label":"Conta antiga"}]}""".toByteArray())
            }
        }.toByteArray()
        val decoded = BackupArchive.read(bytes.inputStream(), temp.newFolder())
        assertEquals(listOf(PortableTab(Provider.CLAUDE, "Conta antiga")), decoded.tabs)
        assertTrue(decoded.employees.isEmpty())
    }

    @Test fun rejectsDuplicateEmployeeLinks() {
        val source = officeApiSource(Engine.GEMINI)
        assertThrows(IllegalArgumentException::class.java) {
            decodeOffice(encodeOffice(listOf(employee(source.link), employee(source.link))))
        }
    }
}
