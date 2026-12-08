package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageVideoJobTest {
    @Test
    fun detectsTheTwoTabCommandWithoutInterceptingAGeneralQuestion() {
        assertTrue(requestsImageVideo(
            "Helena na primeira aba do GPT me gere uma imagem de um frango assado e na segunda aba " +
                "pegue essa imagem e faça um vídeo curto de propaganda de 10 segundos do frango assado"
        ))
        assertFalse(requestsImageVideo("Como fazer uma imagem e um vídeo em duas abas?"))
        assertFalse(requestsImageVideo("Abra a aba de vídeo"))
    }

    @Test
    fun plannerCanOnlySelectKnownDistinctTabs() {
        val tabs = listOf("tab-a", "tab-b")
        val plan = imageVideoPlan(
            """{"source":2,"destination":1,"image":"Foto do frango","video":"Anúncio de 10 segundos"}""",
            tabs
        )
        assertEquals(ImageVideoPlan("tab-b", "tab-a", "Foto do frango", "Anúncio de 10 segundos"), plan)

        assertThrows(ApiFailure::class.java) {
            imageVideoPlan("""{"source":1,"destination":1,"image":"Foto","video":"Vídeo"}""", tabs)
        }
        assertThrows(ApiFailure::class.java) {
            imageVideoPlan("""{"source":1,"destination":99,"image":"Foto","video":"Vídeo"}""", tabs)
        }
        assertThrows(ApiFailure::class.java) {
            imageVideoPlan("""{"source":"1","destination":2,"image":"Foto","video":"Vídeo"}""", tabs)
        }
    }

    @Test
    fun resumesAtThePersistedStepAfterSavingAnImage() {
        val job = ImageVideoJob(
            plan = ImageVideoPlan("tab-a", "tab-b", "Foto", "Vídeo"),
            step = ImageVideoStep.VIDEO_REQUEST,
            imageType = "image/png"
        )
        assertEquals(job, ImageVideoJob.read(job.toJson()))
        assertEquals("Gere uma imagem. Foto", job.plan.promptFor(video = false))
        assertEquals("Gere um vídeo usando a imagem anexada como referência. Vídeo", job.plan.promptFor(video = true))
    }

    @Test
    fun userTextRemainsAQuotedStringInTheComposerScript() {
        val prompt = """Foto ");location.href="https://example.com"; //"""
        val script = MediaScripts.send(prompt)
        assertTrue(script.contains(org.json.JSONObject.quote(prompt)))
        assertTrue(script.contains("location.hostname"))
        assertTrue(script.contains("if (!false) return 'ready'"))
    }
}
