package br.com.helena

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

internal const val MaxDelegationTasks = 48
private const val MaxTaskRecord = 1_048_576

private fun JSONObject.stringOrNull(key: String) = optString(key).takeIf { !isNull(key) }
private fun JSONObject.longOrNull(key: String) = optLong(key).takeIf { !isNull(key) }
private fun <T> JSONArray.mapObjects(parse: (JSONObject) -> T) = List(length()) { parse(getJSONObject(it)) }

internal fun DelegationTask.encode(): String = JSONObject()
    .put("version", 1).put("id", id).put("request", request).put("projectId", projectId).put("created", created)
    .put("approved", approved).put("allowPaid", allowPaid).put("paused", paused).put("cancelled", cancelled)
    .put("steps", JSONArray(stages.map { stage ->
        JSONObject().put("id", stage.id).put("kind", stage.kind.name).put("instruction", stage.instruction)
            .put("dependsOn", JSONArray(stage.dependsOn)).put("attempt", stage.attempt.name)
            .put("submissionId", stage.submissionId).put("text", stage.text).put("issue", stage.issue)
            .put("retryAt", stage.retryAt).put("elapsedMs", stage.elapsedMs).put("executed", stage.executed)
            .put("route", stage.route?.let { route ->
                JSONObject().put("employeeId", route.employeeId).put("name", route.name)
                    .put("kind", route.link.kind.name).put("target", route.link.target)
                    .put("model", route.model).put("assisted", route.assisted).put("possiblyPaid", route.possiblyPaid)
                    .put("reason", route.reason)
            }).put("artifact", stage.artifact?.let { artifact ->
                JSONObject().put("id", artifact.id).put("producerId", artifact.producerId)
                    .put("mime", artifact.mime).put("bytes", artifact.bytes).put("digest", artifact.digest)
            })
    })).put("history", JSONArray(history.map {
        JSONObject().put("at", it.at).put("description", it.description).put("stageId", it.stageId)
    })).toString()

internal fun decodeDelegation(raw: String): DelegationTask {
    val data = JSONObject(raw)
    require(data.getInt("version") == 1)
    val stages = data.getJSONArray("steps").apply { require(length() in 1..8) }.mapObjects { stage ->
        val route = stage.optJSONObject("route")?.let {
            WorkerRoute(it.getString("employeeId"), it.getString("name"),
                OfficeLink(OfficeKind.valueOf(it.getString("kind")), it.getString("target")),
                it.stringOrNull("model"), it.getBoolean("assisted"), it.getBoolean("possiblyPaid"), it.getString("reason"))
        }
        val artifact = stage.optJSONObject("artifact")?.let {
            DelegationArtifact(it.getString("id"), it.getString("producerId"), it.getString("mime"),
                it.getLong("bytes"), it.getString("digest"))
        }
        val dependencies = stage.getJSONArray("dependsOn")
        DelegationStage(stage.getString("id"), Deliverable.valueOf(stage.getString("kind")), stage.getString("instruction"),
            List(dependencies.length()) { dependencies.getString(it) }, route, Attempt.valueOf(stage.getString("attempt")),
            stage.stringOrNull("submissionId"), stage.stringOrNull("text"), artifact, stage.stringOrNull("issue"),
            stage.longOrNull("retryAt"), stage.longOrNull("elapsedMs"), stage.optBoolean("executed"))
    }
    val history = data.getJSONArray("history").apply { require(length() <= 48) }.mapObjects {
        DelegationEvent(it.getLong("at"), it.getString("description"), it.stringOrNull("stageId"))
    }
    return DelegationTask(data.getString("id"), data.getString("request"), data.stringOrNull("projectId"),
        data.getLong("created"), stages, data.getBoolean("approved"), data.getBoolean("allowPaid"),
        data.getBoolean("paused"), data.getBoolean("cancelled"), history).also(::validateDelegation)
}

internal fun validateDelegation(task: DelegationTask) {
    requireOfficeId(task.id)
    task.projectId?.let(::requireOfficeId)
    require(task.request.length in 1..MaxDelegationRequest && !containsCredential(task.request))
    require(task.stages.size in 1..8 && task.history.size <= 48)
    var running = false
    val seen = mutableSetOf<String>()
    for (stage in task.stages) {
        requireOfficeId(stage.id)
        require(stage.instruction.length in 1..MaxDelegationRequest && !containsCredential(stage.instruction))
        require(stage.dependsOn.distinct() == stage.dependsOn && stage.dependsOn.all(seen::contains) && seen.add(stage.id))
        require(stage.text == null || stage.text.length in 1..MaxDelegationText)
        require(stage.attempt != Attempt.DONE || (if (stage.kind == Deliverable.TEXT) stage.text != null else stage.artifact != null))
        require(stage.attempt != Attempt.RETRY || stage.retryAt != null)
        if (stage.attempt == Attempt.DISPATCHED) {
            require(!running && stage.submissionId != null && stage.route?.assisted == false && task.approved)
            running = true
        }
        stage.submissionId?.let(::requireOfficeId)
        stage.route?.let {
            requireOfficeId(it.employeeId)
            require(it.assisted == (it.link.kind == OfficeKind.WEB) && (it.assisted || stage.kind == Deliverable.TEXT))
        }
        stage.artifact?.let {
            requireOfficeId(it.id)
            require(it.producerId == stage.id && acceptsDelegationMime(stage.kind, it.mime) &&
                it.bytes in 12..delegationFileLimit(it.mime) && Regex("[0-9a-f]{64}").matches(it.digest))
        }
    }
}

internal class DelegationStore(private val directory: File) {
    fun load(): List<DelegationTask> {
        if (!directory.exists()) return emptyList()
        val names = checkNotNull(directory.list()) { "Não foi possível ler a fila." }
            .filter { it.endsWith(".json") }
        require(names.size <= MaxDelegationTasks)
        return names.map { name ->
            val record = File(directory, name)
            require(record.length() in 1..MaxTaskRecord.toLong())
            val bytes = record.readBytes()
            require(bytes.size <= MaxTaskRecord)
            decodeDelegation(bytes.toString(Charsets.UTF_8)).also { require(name == "${it.id}.json") }
        }.sortedByDescending(DelegationTask::created)
    }

    fun save(task: DelegationTask): Unit = synchronized(ProjectFence086) {
        if (task.state !in setOf(DelegationState.DONE, DelegationState.CANCELLED))
            ProjectFence086.admit(directory, task.projectId)
        validateDelegation(task)
        val bytes = task.encode().toByteArray()
        require(bytes.size <= MaxTaskRecord)
        check(directory.isDirectory || directory.mkdirs())
        val temporary = File.createTempFile(task.id, ".pending", directory)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.fd.sync()
            }
            Files.move(temporary.toPath(), File(directory, "${task.id}.json").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
        Unit
    }

    fun delete(taskId: String) {
        requireOfficeId(taskId)
        val file = File(directory, "$taskId.json")
        Files.deleteIfExists(file.toPath())
    }
}
