package br.com.helena

import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.InputStream
import kotlin.coroutines.coroutineContext

internal fun acceptsDelegationMime(kind: Deliverable, mime: String): Boolean = when (kind) {
    Deliverable.IMAGE -> mime in ImageFormats
    Deliverable.VIDEO -> mime in VideoFormats
    Deliverable.TEXT -> false
}

internal fun delegationFileLimit(mime: String): Long = (if (mime in ImageFormats) 20L else 48L) * 1024 * 1024

internal fun DelegationArtifact.displayName() =
    "helena-${id.take(8)}.${(ImageFormats + VideoFormats).getValue(mime)}"

internal suspend fun importDelegationArtifact(
    directory: File, stage: DelegationStage, mime: String, open: () -> InputStream
): DelegationArtifact {
    require(acceptsDelegationMime(stage.kind, mime)) { "Escolha um arquivo do tipo solicitado pela etapa." }
    check(directory.isDirectory || directory.mkdirs())
    val id = delegationId()
    val staging = File.createTempFile("entrada-", ".partial", directory)
    val destination = File(directory, id)
    val limit = delegationFileLimit(mime)
    try {
        open().use { input ->
            staging.outputStream().buffered().use { output ->
                val buffer = ByteArray(48 * 1024)
                var size = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    size += count
                    require(size <= limit) { "O arquivo excede o tamanho permitido para esta etapa." }
                    output.write(buffer, 0, count)
                }
            }
        }
        val digest = verifyTaskFile(staging, mime, limit)
        check(staging.renameTo(destination))
        return DelegationArtifact(id, stage.id, mime, destination.length(), digest)
    } finally {
        staging.delete()
    }
}

internal fun resolveDelegationArtifact(directory: File, artifact: DelegationArtifact): File {
    requireOfficeId(artifact.id)
    val file = File(directory, artifact.id)
    verifyTaskFile(file, artifact.mime, delegationFileLimit(artifact.mime), artifact.digest)
    require(file.length() == artifact.bytes) { "O tamanho do arquivo mudou." }
    return file
}

internal fun copyVerifiedImage(source:File,target:File,artifact:DelegationArtifact) {
    require(artifact.mime in ImageFormats && source.length()==artifact.bytes && !target.exists())
    val limit=delegationFileLimit(artifact.mime)
    verifyTaskFile(source,artifact.mime,limit,artifact.digest)
    target.parentFile?.mkdirs()
    val partial=File(target.parentFile,target.name+".partial")
    try {
        source.copyTo(partial,overwrite=true)
        verifyTaskFile(partial,artifact.mime,limit,artifact.digest)
        check(partial.renameTo(target))
    } finally { partial.delete() }
}
