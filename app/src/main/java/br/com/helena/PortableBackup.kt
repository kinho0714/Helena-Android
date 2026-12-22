package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal data class PortableProject(val id: String, val title: String, val file: File)
internal data class PortableTab(val provider: Provider, val label: String, val origin: String? = null, val sourceId: String? = null)
internal data class PortableBackup(
    val projects: List<PortableProject>,
    val tabs: List<PortableTab>,
    val employees: List<Employee> = emptyList(),
    val brain: BrainBundle? = null,
    // 0.7.6 · Formato 4: resumo, próxima ação e vínculos por projeto (space-links-v1) e configuração de skills.
    val spaces: Map<String, SpaceLinks> = emptyMap(),
    val skills: SkillLibraryState? = null,
    // 0.7.8 · Formato 5: definições de fluxos (lacreme-workflows v1). Execuções e sugestões não entram no backup.
    val workflows: WorkflowLibraryState? = null
)
internal const val MaxProjectDocuments = 30
internal const val MaxProjectBytes = 512 * 1024
internal const val MaxPortableTabs = 100
private const val MaxManifest = 256 * 1024

internal fun portableOrigin(value: String): String? = try {
    val uri = URI(value)
    val host = uri.host
    if (!uri.scheme.equals("https", true) || host.isNullOrBlank() || uri.rawUserInfo != null ||
        (uri.port != -1 && uri.port !in 1..65535)) null
    else URI("https", null, host.lowercase(Locale.ROOT), uri.port, null, null, null).toASCIIString()
} catch (_: java.net.URISyntaxException) {
    null
}

internal fun AccountTab.toPortableTab(includeId: Boolean = false): PortableTab? {
    val origin = if (provider == Provider.CUSTOM) portableOrigin(home) ?: return null else null
    return PortableTab(provider, label, origin, id.takeIf { includeId })
}

internal fun mergePortableTabs(current: List<AccountTab>, restored: List<PortableTab>): List<AccountTab> {
    val merged = current.toMutableList()
    val storedKeys = current.mapNotNull { it.toPortableTab() }.map { it.key }.toMutableSet()
    for (entry in restored) {
        if (!storedKeys.add(entry.key)) continue
        val home = if (entry.provider == Provider.CUSTOM) checkNotNull(entry.origin) else entry.provider.home
        if (merged.any { normalizedLabel(it.label) == normalizedLabel(entry.label) }) continue
        merged += newTab(entry.provider, entry.label, home)
    }
    return merged
}

private val PortableTab.key: Triple<Provider, String, String?>
    get() = Triple(provider, normalizedLabel(label), origin)

internal object BackupArchive {
    fun write(output: OutputStream, backup: PortableBackup) {
        validate(backup.projects, backup.tabs, backup.employees)
        val flows = backup.workflows?.takeIf { it.definitions.isNotEmpty() }
        val modern = backup.spaces.isNotEmpty() || backup.skills != null || flows != null
        val version = if (flows != null) 5 else if (modern) 4 else if (backup.brain == null) 2 else 3
        val ids = backup.projects.map { it.id }.toSet()
        require(flows == null || flows.definitions.all { it.projectId in ids }) { "Fluxos de um projeto ausente no backup." }
        require(backup.spaces.keys.all { it in ids } && backup.spaces.values.all(::validSpaceLinks)) { "Vínculos de projeto inválidos." }
        val header = JSONObject().put("format", "lacreme-portable").put("version", version)
            .put("projects", JSONArray(backup.projects.map {
                JSONObject().put("id", it.id).put("title", it.title)
            })).put("tabs", JSONArray(backup.tabs.map {
                JSONObject().put("provider", it.provider.name).put("label", it.label).put("origin", it.origin).put("sourceId", it.sourceId)
            })).put("employees", encodeOffice(backup.employees, portable = true))
        if (modern) header.put("brain", backup.brain != null).put("spaces", backup.spaces.size).put("skills", backup.skills != null)
        if (flows != null) header.put("workflows", flows.definitions.size)
        val manifest = header.toString().toByteArray()
        require(manifest.size <= MaxManifest) { "A lista de itens do backup é grande demais." }
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("manifest.json"))
            zip.write(manifest)
            zip.closeEntry()
            for (document in backup.projects) {
                val bytes = document.file.inputStream().use { readBounded(it, MaxProjectBytes) }
                validateMarkdown(bytes)
                zip.putNextEntry(ZipEntry("documents/${document.id}.md"))
                zip.write(bytes)
                zip.closeEntry()
            }
            if (backup.spaces.isNotEmpty()) {
                zip.putNextEntry(ZipEntry("workspace/spaces.json"))
                zip.write(JSONObject().apply { backup.spaces.toSortedMap().forEach { (id, links) -> put(id, JSONObject(links.encode())) } }
                    .toString().toByteArray())
                zip.closeEntry()
            }
            backup.skills?.let {
                zip.putNextEntry(ZipEntry("skills/library.json"))
                zip.write(it.encode().toString().toByteArray())
                zip.closeEntry()
            }
            flows?.let {
                zip.putNextEntry(ZipEntry("workflows/definitions.json"))
                zip.write(it.encode().toString().toByteArray())
                zip.closeEntry()
            }
            backup.brain?.let { BrainArchive.writeEntries(zip, "brain/", it) }
        }
    }

    fun read(input: InputStream, staging: File): PortableBackup {
        require(staging.isDirectory && staging.list().orEmpty().isEmpty()) { "Área temporária indisponível." }
        try {
            ZipInputStream(input.buffered()).use { zip ->
                require(zip.nextEntry?.name == "manifest.json") { "Escolha um ZIP de backup da laCreme." }
                val header = JSONObject(decodeUtf8(readBounded(zip, MaxManifest)))
                val version = header.opt("version")
                require(header.optString("format") == "lacreme-portable" && (version == 1 || version == 2 || version == 3 || version == 4 || version == 5)) {
                    "Formato de backup incompatível."
                }
                val entries = header.getJSONArray("projects")
                val tabEntries = header.getJSONArray("tabs")
                require(entries.length() <= MaxProjectDocuments && tabEntries.length() <= MaxPortableTabs) {
                    "O backup excede o limite de projetos ou abas."
                }
                val projects = List(entries.length()) { index ->
                    val item = entries.getJSONObject(index)
                    val id = canonicalId(item.getString("id"))
                    PortableProject(id, item.getString("title"), File(staging, "$id.md"))
                }
                val tabs = List(tabEntries.length()) { index ->
                    val item = tabEntries.getJSONObject(index)
                    val provider = Provider.valueOf(item.getString("provider"))
                    val origin = if (provider == Provider.CUSTOM) {
                        val url = item.getString("origin")
                        require(portableOrigin(url) == url) { "A origem de uma aba é inválida." }
                        url
                    } else null
                    val sourceId = if (version != 1 && !item.isNull("sourceId")) item.getString("sourceId") else null
                    PortableTab(provider, item.getString("label"), origin, sourceId)
                }
                val employees = if (version != 1) decodeOffice(header.getJSONArray("employees"), portable = true)
                    else emptyList()
                validate(projects, tabs, employees)
                zip.closeEntry()
                val remaining = projects.associateBy(PortableProject::id).toMutableMap()
                var brain: BrainBundle? = null
                var spaces: Map<String, SpaceLinks> = emptyMap()
                var skills: SkillLibraryState? = null
                var workflows: WorkflowLibraryState? = null
                val modern = version == 4 || version == 5
                val projectIds = projects.map { it.id }.toSet()
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (modern && entry.name == "workspace/spaces.json" && spaces.isEmpty()) {
                        val json = JSONObject(decodeUtf8(readBounded(zip, MaxManifest)))
                        spaces = json.keys().asSequence().associateWith { id ->
                            require(id in projectIds) { "Vínculos de um projeto ausente no backup." }
                            SpaceLinks.read(json.getJSONObject(id).toString()).also { require(validSpaceLinks(it)) { "Vínculos de projeto inválidos." } }
                        }
                        zip.closeEntry()
                        continue
                    }
                    if (modern && entry.name == "skills/library.json" && skills == null) {
                        skills = SkillLibraryState.decode(JSONObject(decodeUtf8(readBounded(zip, 2 * 1024 * 1024)))).first
                        zip.closeEntry()
                        continue
                    }
                    if (version == 5 && entry.name == "workflows/definitions.json" && workflows == null) {
                        workflows = WorkflowLibraryState.decode(JSONObject(decodeUtf8(readBounded(zip, 2 * 1024 * 1024)))).first
                        require(workflows!!.definitions.all { it.projectId in projectIds }) { "Fluxos de um projeto ausente no backup." }
                        zip.closeEntry()
                        continue
                    }
                    if ((version == 3 || modern) && entry.name == "brain/manifest.json") {
                        val area = File(staging, "brain").apply { check(mkdir()) }
                        brain = BrainArchive.readEntries(zip, "brain/", entry.name, area)
                        break
                    }
                    val id = entry.name.takeIf { it.startsWith("documents/") && it.endsWith(".md") }
                        ?.removePrefix("documents/")?.removeSuffix(".md")
                    val target = remaining.remove(id) ?: throw IllegalArgumentException("Arquivo inesperado no backup.")
                    val bytes = readBounded(zip, MaxProjectBytes)
                    validateMarkdown(bytes)
                    target.file.writeBytes(bytes)
                    zip.closeEntry()
                }
                require(remaining.isEmpty()) { "Faltam documentos no backup." }
                require(version != 3 || brain != null) { "Falta a memória no backup." }
                if (version == 5) require(header.optInt("workflows") > 0 == (workflows != null)) { "Faltam fluxos no backup." }
                if (modern) {
                    require(!header.optBoolean("brain") || brain != null) { "Falta a memória no backup." }
                    require(header.optInt("spaces") == spaces.size) { "Faltam vínculos de projeto no backup." }
                    require(header.optBoolean("skills") == (skills != null)) { "Falta a configuração de skills no backup." }
                }
                return PortableBackup(projects, tabs, employees, brain, spaces, skills, workflows)
            }
        } catch (error: Exception) {
            staging.listFiles().orEmpty().forEach(File::deleteRecursively)
            throw error
        }
    }

    private fun validate(projects: List<PortableProject>, tabs: List<PortableTab>, employees: List<Employee>) {
        val ids = tabs.mapNotNull(PortableTab::sourceId)
        ids.forEach(::requireOfficeId)
        require(ids.distinct().size == ids.size) { "Identificadores de aba duplicados." }
        require(employees.size <= MaxOfficeStaff && employees.distinctBy(Employee::id).size == employees.size &&
            employees.distinctBy(Employee::link).size == employees.size) { "Lista de funcionários inválida." }
        val sourceIds = ids.toSet()
        require(employees.all { it.link.kind != OfficeKind.WEB || it.link.target in sourceIds }) {
            "Um funcionário Web está sem aba no backup."
        }
        require(projects.size <= MaxProjectDocuments && tabs.size <= MaxPortableTabs) {
            "O backup excede o limite de projetos ou abas."
        }
        require(projects.map { canonicalId(it.id) }.toSet().size == projects.size) { "Projetos duplicados no backup." }
        require(projects.all { validTitle(it.title, 110) } && tabs.all { validTitle(it.label, 48) }) {
            "Um título ou apelido de aba é inválido."
        }
        require(tabs.all {
            if (it.provider == Provider.CUSTOM) it.origin != null && portableOrigin(it.origin) == it.origin else it.origin == null
        }) { "A origem de uma aba é inválida." }
    }
}

internal fun sha256File(file: File): List<Byte> {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val bytes = ByteArray(8192)
        while (true) {
            val count = input.read(bytes)
            if (count < 0) break
            digest.update(bytes, 0, count)
        }
    }
    return digest.digest().toList()
}

private fun validTitle(value: String, max: Int): Boolean =
    value.isNotBlank() && value.length <= max && value.none(Char::isISOControl)

private fun canonicalId(value: String): String {
    require(UUID.fromString(value).toString() == value) { "Identificador de projeto inválido." }
    return value
}

private fun decodeUtf8(bytes: ByteArray): String =
    Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()

private fun validateMarkdown(bytes: ByteArray) {
    val text = decodeUtf8(bytes)
    require(text.removePrefix("\uFEFF").isNotBlank() && '\u0000' !in text) { "Documento Markdown inválido." }
}

private fun readBounded(input: InputStream, limit: Int): ByteArray {
    val result = ByteArrayOutputStream()
    val bytes = ByteArray(8192)
    while (true) {
        val count = input.read(bytes)
        if (count < 0) return result.toByteArray()
        require(result.size() + count <= limit) { "Um arquivo do backup ultrapassa o limite." }
        result.write(bytes, 0, count)
    }
}
