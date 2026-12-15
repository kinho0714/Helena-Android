package br.com.helena

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DelegationTest {
    @get:Rule val directory = TemporaryFolder()
    private val now = 1_000_000L

    private fun api(
        engine: Engine = Engine.GEMINI,
        name: String = engine.title,
        allowed: Boolean = true,
        paid: Boolean = false,
        specialties: List<String> = listOf("revisão"),
        availability: OfficeAvailability = OfficeAvailability.AVAILABLE,
        availableAt: Long = 0,
        permissions: Set<OfficePermission> = setOf(OfficePermission.OFFICE_TEXT)
    ): WorkerCandidate {
        val source = officeApiSource(engine)
        val person = Employee(delegationId(), source.link, name, specialties, enabled = true, permissions = permissions)
        return WorkerCandidate(person, source, OfficeStatus(availability), engine.defaultModel, allowed, paid, availableAt)
    }

    private fun web(label: String = "Arte", media: Boolean = true): WorkerCandidate {
        val source = officeWebSource(newTab(Provider.CHATGPT, label), media)
        return WorkerCandidate(Employee(delegationId(), source.link, label, enabled = true,
            permissions = setOf(OfficePermission.OFFICE_FILES)), source, OfficeStatus(OfficeAvailability.UNKNOWN))
    }

    private fun planned(request: String, candidates: List<WorkerCandidate>): DelegationTask {
        val task = draftDelegation(request, delegationId(), now)
        return task.copy(approved = true, stages = task.stages.map {
            it.copy(route = routesFor(it, candidates, now).first())
        })
    }

    @Test fun plainTextCreatesOneStageAndSelectsOneWorker() {
        val specialty = api(specialties = listOf("revisão"))
        val generic = api(Engine.OPENROUTER, specialties = emptyList())
        val task = planned("Faça a revisão do lançamento.", listOf(generic, specialty))
        assertEquals(1, task.stages.size)
        assertEquals(specialty.employee.id, task.current?.route?.employeeId)
        assertTrue(task.current?.route?.reason.orEmpty().contains("revisão"))
    }

    @Test fun preservesLegacyChatUnlessUserEntersDelegation() {
        assertNull(delegatedRequest("Faça a revisão"))
        assertEquals("Escreva a legenda", delegatedRequest("/equipe Escreva a legenda"))
        assertEquals("Monte a campanha", delegatedRequest("Delegue à equipe: Monte a campanha"))
    }

    @Test fun compoundPlanUsesImageDependencyAndKeepsTaskTextScoped() {
        val task = planned("Imagem: arte da lata roxa\nLegenda: frase curta para o anúncio\nVídeo: aproxime a câmera",
            listOf(web(), api()))
        val (image, text, video) = task.stages
        assertEquals(Deliverable.IMAGE, image.kind)
        assertEquals(Deliverable.TEXT, text.kind)
        assertEquals(listOf(image.id), video.dependsOn)
        assertEquals(DelegationState.DEPENDENCY, task.stageState(video))
        assertEquals("frase curta para o anúncio", text.instruction)
        assertTrue(video.route?.assisted == true)
    }

    @Test fun naturalCompoundRequestSplitsExplicitActions() {
        val plan = draftDelegation("Gere uma imagem de uma lata e escreva uma legenda; depois transforme a imagem em vídeo.", null, now)
        assertEquals(listOf(Deliverable.IMAGE, Deliverable.TEXT, Deliverable.VIDEO), plan.stages.map { it.kind })
        assertEquals(listOf(plan.stages.first().id), plan.stages.last().dependsOn)
    }

    @Test fun filtersDisabledMissingPermissionAndUnsupportedWorkers() {
        val stage = draftDelegation("Resuma o material", null, now).current!!
        val noPermission = api(permissions = emptySet())
        val denied = api(Engine.OPENAI, allowed = false)
        val disabled = api().let { it.copy(employee = it.employee.copy(enabled = false)) }
        assertTrue(routesFor(stage, listOf(noPermission, denied, disabled, web()), now).isEmpty())
        val file = draftDelegation("Gere um vídeo para a campanha", null, now).current!!
        assertTrue(routesFor(file, listOf(api(), web(media = false)), now).isEmpty())
        assertTrue(routesFor(file, listOf(web()), now).single().assisted)
    }

    @Test fun knownCooldownAvailabilityCostAndHistoryAffectRanking() {
        val cooldown = api(name = "pausa", availableAt = now + 5000)
        val paid = api(name = "pago", paid = true)
        val fast = api(name = "rápido").copy(recentSuccesses = 2, typicalMs = 100)
        val slow = api(name = "lento").copy(recentSuccesses = 2, typicalMs = 500)
        val stage = draftDelegation("revisão", null, now).current!!
        val order = routesFor(stage, listOf(cooldown, paid, slow, fast), now)
        assertEquals(listOf("rápido", "lento", "pago", "pausa"), order.map { it.name })
    }

    @Test fun durableSendRecoversAsUncertainAndCannotRunAgain() {
        val task = planned("Escreva uma legenda", listOf(api()))
        val store = DelegationStore(directory.newFolder())
        store.save(task)
        val dispatch = prepareDelegationDispatch(store.load().single(), now)
        store.save(dispatch)
        val read = store.load().single()
        assertEquals(DelegationState.RUNNING, read.state)
        assertNotNull(read.current!!.submissionId)
        assertNull(read.ready(now))
        val recovered = read.afterRestart()
        store.save(recovered)
        assertEquals(DelegationState.MANUAL, store.load().single().state)
        assertNull(recovered.ready(now + 10_000))
        assertEquals(read.current!!.submissionId, recovered.current!!.submissionId)
        assertEquals(task.projectId, recovered.projectId)
    }

    @Test fun completedStepIsNotRepeatedAndJournalPreservesResult() {
        val task = planned("Escreva a legenda", listOf(api()))
        val dispatch = prepareDelegationDispatch(task, now)
        val done = dispatch.change(dispatch.current!!.copy(attempt = Attempt.DONE, text = "Ficou pronto."))
        val store = DelegationStore(directory.newFolder())
        store.save(dispatch)
        store.save(done)
        assertEquals(done, store.load().single())
        assertNull(store.load().single().ready(now))
    }

    @Test fun provider429WaitsAndCanRetryAfterKnownDeadline() {
        val task = prepareDelegationDispatch(planned("Revise", listOf(api())), now)
        val retryAt = now + 30_000
        val failed = task.change(failedStage(task.current!!, ApiFailure("limite", ApiIssue.RATE, retryAt), now))
        assertNull(failed.ready(retryAt - 1))
        val retry = prepareDelegationDispatch(failed, retryAt)
        assertNotEquals(task.current!!.submissionId, retry.current!!.submissionId)
    }

    @Test fun connectivityTimeoutServerAndInvalidResponsesRequireIntervention() {
        val task = prepareDelegationDispatch(planned("Resuma", listOf(api())), now)
        val paused = listOf(ApiIssue.OFFLINE, ApiIssue.TIMEOUT, ApiIssue.SERVER, ApiIssue.INVALID_RESPONSE)
        for (issue in paused) {
            val changed = task.change(failedStage(task.current!!, ApiFailure("falha", issue), now))
            assertEquals(DelegationState.MANUAL, changed.state)
            assertNull(changed.ready(now + 150_000))
        }
    }

    @Test fun pauseCancelAndManualAreNeverDispatched() {
        val task = planned("Escreva", listOf(api()))
        assertNull(task.copy(paused = true).ready(now))
        assertNull(task.copy(cancelled = true).ready(now))
        val manual = task.change(task.current!!.copy(attempt = Attempt.MANUAL))
        assertThrows(IllegalArgumentException::class.java) { prepareDelegationDispatch(manual, now) }
        assertThrows(IllegalArgumentException::class.java) {
            prepareDelegationDispatch(planned("Gere uma imagem", listOf(web())), now)
        }
    }

    @Test fun artifactIsLinkedToProducerAndCheckedAfterTransfer() = runBlocking {
        val task = planned("Imagem: produto\nVídeo: mostre o produto", listOf(web()))
        val (image, video) = task.stages
        val folder = directory.newFolder()
        val png = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 0, 10)
        val artifact = importDelegationArtifact(folder, image, "image/png") { png.inputStream() }
        assertEquals(image.id, artifact.producerId)
        assertArrayEquals(png, resolveDelegationArtifact(folder, artifact).readBytes())
        assertEquals(video.id, task.change(image.copy(attempt = Attempt.DONE, artifact = artifact)).ready(now)?.id)
        resolveDelegationArtifact(folder, artifact).appendBytes(byteArrayOf(7))
        assertThrows(ApiFailure::class.java) { resolveDelegationArtifact(folder, artifact) }
        Unit
    }

    @Test fun refusesInvalidDependencyGraphAndBinding() {
        val task = planned("Imagem: produto\nVídeo: mostre o produto", listOf(web()))
        val (image, video) = task.stages
        assertThrows(IllegalArgumentException::class.java) {
            validateDelegation(task.copy(stages = listOf(image.copy(dependsOn = listOf(video.id)), video)))
        }
        val first = api()
        val altered = first.copy(model = "other")
        val stage = draftDelegation("Escreva", null, now).current!!
        val before = routesFor(stage, listOf(first), now).single()
        val after = routesFor(stage, listOf(altered), now).single()
        assertFalse(before.sameTarget(after))
    }

    @Test fun credentialsAreRejectedBeforePersistingThePlan() {
        assertThrows(IllegalArgumentException::class.java) {
            draftDelegation("Minha senha: segredo123", null, now)
        }
    }
}
