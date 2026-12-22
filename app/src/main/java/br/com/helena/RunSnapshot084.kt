package br.com.helena

import com.google.gson.JsonParser
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*
import org.json.JSONObject

// Keep v1 (UTF-8 array). Bound the complete file, materialize just one JSON tree at a time.
internal const val RunBytes084 = 24L * 1024 * 1024
internal fun runBudget(bytes: Long) = bytes in 2..RunBytes084

internal class RunSnapshot(private val file: File) {
    private val mirror = File(file.parentFile, file.name + ".safe")
    private var checked = false
    private fun parse(f: File):List<WorkflowRun> {
        require(runBudget(f.length())) { "Arquivo de execuções fora do limite. Original preservado." }
        val result = mutableListOf<WorkflowRun>()
        val ids = hashSetOf<String>()
        JsonReader(f.inputStream().reader(Charsets.UTF_8)).use { r ->
            r.beginArray()
            while (r.hasNext()) {
                val obj = JSONObject(JsonParser.parseReader(r).asJsonObject.toString())
                val run = WorkflowRun.decode(obj)
                require(ids.add(run.id) && run.steps.map { it.stepId } == run.snapshot.steps.map { it.id })
                require(!obj.has("follow") || obj.isNull("follow") || run.follow != null)
                result += run
            }
            r.endArray()
            require(r.peek() == JsonToken.END_DOCUMENT)
        }
        return result
    }
    fun inspect(): List<WorkflowRun> {
        if (file.exists()) return parse(file)
        check(!mirror.exists())
        return emptyList()
    }
    fun read():List<WorkflowRun> {
        checked = false
        if (!file.exists() && !mirror.exists()) { checked = true; return emptyList() }
        val list = try { parse(file) } catch (error: Exception) {
            val backup = try { parse(mirror) } catch (_: Exception) {
                throw java.io.IOException("Não foi possível validar as execuções. Gravação bloqueada e originais preservados.", error)
            }
            if (file.exists()) Files.move(file.toPath(), File(file.parentFile, file.name + ".invalid-" + System.nanoTime()).toPath(), ATOMIC_MOVE)
            copyAtomic(mirror, file)
            backup
        }
        checked = true
        return list
    }
    private fun copyAtomic(from:File, to:File) {
        val tmp = File.createTempFile("copy-", ".tmp", file.parentFile)
        try {
            FileOutputStream(tmp).use { out -> from.inputStream().use { it.copyTo(out) }; out.fd.sync() }
            Files.move(tmp.toPath(), to.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { tmp.delete() }
    }
    fun save(list:List<WorkflowRun>) {
        if (!checked) read()
        val tmp = File.createTempFile("runs-", ".tmp", file.parentFile)
        try {
            FileOutputStream(tmp).use { out ->
                out.write(91)
                var size = 2L
                for ((i, run) in list.withIndex()) {
                    val bytes = run.encode().toString().toByteArray()
                    size += bytes.size + (if (i == 0) 0 else 1)
                    require(runBudget(size)) { "Limite de 24 MiB nas execuções. Gravação recusada e arquivo anterior mantido." }
                    if (i > 0) out.write(44)
                    out.write(bytes)
                }
                out.write(93)
                out.fd.sync()
            }
            require(parse(tmp).map { it.id } == list.map { it.id })
            // No stale backup may silently revive an old authorization.
            Files.deleteIfExists(mirror.toPath())
            Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            try { copyAtomic(file, mirror) } catch (_: java.io.IOException) { /* primary committed; no stale rollback */ }
        } finally { tmp.delete() }
    }
}
