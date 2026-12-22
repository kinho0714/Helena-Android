package br.com.helena

import java.io.File
import org.json.JSONArray

/** Serialize queue commits with destructive transitions. No network under this lock. */
internal object ProjectFence086 {
    fun admit(directory: File, id: String?) {
        if (id == null) return
        val docs = File(directory.parentFile, "project-documents")
        if (docs.exists()) check(File(docs, "$id.md").isFile) { "O projeto não está mais disponível." }
    }

    fun idle(root: File, ids: Set<String>, all: Boolean) {
        fun matches(id: String?) = all || id in ids
        val busy = try {
            val workflows = File(root, "workflows/runs-v1.json")
            val skills = File(root, "skills/runs-v1.json")
            for (dir in listOf(workflows.parentFile!!, skills.parentFile!!))
                check(!dir.exists() || dir.isDirectory && dir.canRead())
            val list = if (skills.exists()) JSONArray(readBrainBytes(skills, 16*1024*1024).toString(Charsets.UTF_8)) else JSONArray()
            RunSnapshot(workflows).inspect().any { it.state.open && matches(it.projectId) } ||
                (0 until list.length()).any { index ->
                    val run = SkillRun.decode(list.getJSONObject(index))
                    run.state.open && matches(run.projectId)
                } || DelegationStore(File(root, "office-tasks")).load().any {
                    matches(it.projectId) && it.state !in setOf(DelegationState.DONE, DelegationState.CANCELLED)
                }
        } catch (e: Exception) {
            throw IllegalStateException("Não foi possível verificar as execuções. Limpeza bloqueada.", e)
        }
        check(!busy) { "Conclua ou cancele as execuções pendentes antes de alterar o projeto." }
    }
}
