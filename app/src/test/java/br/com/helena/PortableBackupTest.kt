package br.com.helena

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PortableBackupTest {
    @get:Rule val temp = TemporaryFolder()
    private val id = "1b531c28-67c2-4237-b34d-aba926479151"

    @Test fun roundTripKeepsOriginalDocumentBytesAndSanitizedTabs() {
        val source = temp.newFile().apply { writeBytes("# Projetão\r\n\r\n**Texto**\n".toByteArray()) }
        val entry = AccountTab(id, Provider.CUSTOM, "Wiki", "https://wiki.example/dev?token=secret#test", "a@example.com")
        val snapshot = PortableBackup(listOf(PortableProject(id, "Projeto", source)), listOf(entry.toPortableTab()!!))
        val zipped = ByteArrayOutputStream().also { BackupArchive.write(it, snapshot) }.toByteArray()
        val restored = BackupArchive.read(zipped.inputStream(), temp.newFolder())
        assertEquals(listOf(PortableTab(Provider.CUSTOM, "Wiki", "https://wiki.example")), restored.tabs)
        assertArrayEquals(source.readBytes(), restored.projects.single().file.readBytes())
        assertEquals("Projeto", restored.projects.single().title)
    }

    @Test fun refusesTraversalAndLeavesNoFiles() {
        val directory = temp.newFolder()
        val zipped = archive("documents/../../danger.md", "data".toByteArray())
        assertThrows(IllegalArgumentException::class.java) { BackupArchive.read(zipped.inputStream(), directory) }
        assertTrue(directory.list().orEmpty().isEmpty())
    }

    @Test fun capsExpandedContentAndRejectsMissingDocuments() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.read(archive("documents/$id.md", ByteArray(MaxProjectBytes + 1)).inputStream(), temp.newFolder())
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.read(archive(null, ByteArray(0)).inputStream(), temp.newFolder())
        }
    }

    @Test fun mergeKeepsExistingSessionsAndCreatesNewTabOnlyOnce() {
        val active = AccountTab(id, Provider.CHATGPT, "Minha conta", Provider.CHATGPT.home, "a@example.com")
        val additions = listOf(PortableTab(Provider.CHATGPT, "Minha conta"), PortableTab(Provider.CLAUDE, "Segunda aba"))
        val updated = mergePortableTabs(listOf(active), additions)
        assertEquals(active, updated.first())
        assertEquals(2, updated.size)
        assertNull(updated.last().email)
        assertNotEquals(id, updated.last().id)
        assertEquals(updated.last().id, UUID.fromString(updated.last().id).toString())
        assertEquals(updated, mergePortableTabs(updated, additions))
    }

    @Test fun stripsQueriesPathsAndFragmentsButRejectsCredentialsAndCleartext() {
        assertEquals("https://example.org:8443", portableOrigin("https://example.org:8443/path?secret=42#ref"))
        assertNull(portableOrigin("https://login:secret@example.org/"))
        assertNull(portableOrigin("http://example.org/"))
    }

    private fun archive(name: String?, bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write("""{"format":"lacreme-portable","version":1,"projects":[{"id":"$id","title":"T"}],"tabs":[]}""".toByteArray())
            zip.closeEntry()
            if (name != null) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }
}
