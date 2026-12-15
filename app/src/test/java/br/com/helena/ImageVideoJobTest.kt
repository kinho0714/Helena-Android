package br.com.helena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ImageVideoJobTest {
    @Test fun directImageGoesToAnUniqueNamedTabWithoutPlanningAVideo() {
        val tab = newTab(Provider.CHATGPT, "CanvasLab gpt")
        val plan = checkNotNull(singleImagePlan("gere uma imagem de um café na aba CanvasLab gpt", listOf(tab)))
        assertEquals(tab.id, plan.source)
        assertTrue(plan.imageOnly)
        assertTrue(ImageVideoJob.read(ImageVideoJob(plan).toJson()).plan.imageOnly)
        assertThrows(ApiFailure::class.java) {
            singleImagePlan("gere uma imagem de um café na aba CanvasLab gpt", listOf(tab, tab.copy(id = "other")))
        }
        assertThrows(ApiFailure::class.java) {
            singleImagePlan("gere uma imagem na aba CanvasLab gpt", listOf(tab))
        }
    }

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
    fun directWanRequestNeedsOnlyTheImageTab() {
        val prompt = "Na aba CanvasLab, gere uma imagem da lata e depois use o Wan 2.2 para fazer um vídeo."
        assertTrue(requestsImageVideo(prompt))
        assertTrue(requestsWan(prompt))
        val plan = imageVideoPlan(
            """{"source":1,"destination":0,"image":"Lata roxa","video":"Zoom suave"}""",
            listOf("canvaslab"), wan = true
        )
        assertEquals(ImageVideoPlan("canvaslab", "", "Lata roxa", "Zoom suave", wan = true), plan)
        val sent = ImageVideoJob(plan, submittedImagePrompt = plan.promptFor(false))
        assertEquals(sent, ImageVideoJob.read(sent.toJson()))
    }

    @Test
    fun screenshotRequestPlansLocallyAndKeepsOnlyCreativeDirections() {
        val prompt = "Helena, na aba CanvasLab, gere uma imagem vertical de uma lata roxa de energético Exemplo, " +
            "com o nome bem legível, fundo escuro e luz neon. Salve a imagem no laCreme e depois " +
            "use essa mesma imagem no Wan 2.2 grátis para criar um anúncio com zoom suave na lata. " +
            "Se o clipe for mais curto, complete os 10 segundos com a imagem da lata na tela final. " +
            "Me avise aqui quando o vídeo estiver pronto."
        val tabs = listOf(
            AccountTab("another", Provider.CHATGPT, "Pessoal", Provider.CHATGPT.home),
            AccountTab("canvaslab", Provider.CHATGPT, "CanvasLab", Provider.CHATGPT.home)
        )
        assertTrue(requestsImageVideo(prompt))
        assertTrue(requestsWan(prompt))
        assertEquals(
            ImageVideoPlan("canvaslab", "",
                "vertical de uma lata roxa de energético Exemplo, com o nome bem legível, fundo escuro e luz neon",
                "criar um anúncio com zoom suave na lata", wan = true),
            localWanPlan(prompt, tabs)
        )
        assertThrows(ApiFailure::class.java) { localWanPlan(prompt, tabs.take(1)) }
        assertThrows(ApiFailure::class.java) { localWanPlan(prompt, tabs + tabs.last().copy(id = "duplicate")) }
        assertEquals(null, localWanPlan(prompt.replace("use essa mesma imagem no Wan", "não use essa mesma imagem no Wan"), tabs))
    }

    @Test
    fun geminiPlanAcceptsFencedJsonAndRejectsIncompleteResponses() {
        val fenced = "```json\n{\"source\":1,\"image\":\"lata\",\"video\":\"zoom\"}\n```"
        assertEquals(ImageVideoPlan("canvaslab", "", "lata", "zoom", wan = true),
            imageVideoPlan(fenced, listOf("canvaslab"), wan = true))
        assertThrows(ApiFailure::class.java) {
            imageVideoPlan("""{"source":1,"image":"lata" """, listOf("canvaslab"), wan = true)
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
        assertEquals(
            "Gere uma imagem estática em um arquivo de imagem. Foto Mostre apenas a arte, sem interface de aplicativo, botões ou controles de vídeo.",
            job.plan.promptFor(video = false)
        )
        assertEquals("Gere um vídeo usando a imagem anexada como referência. Vídeo", job.plan.promptFor(video = true))
    }

    @Test
    fun wanAndUnconfirmedSendSurviveRestart() {
        val plan = ImageVideoPlan("canvaslab", "", "Foto", "Vídeo", wan = true)
        val pending = ImageVideoJob(plan = plan, step = ImageVideoStep.IMAGE_SUBMIT)
        assertEquals(pending, ImageVideoJob.read(pending.toJson()))
        val waiting = pending.copy(step = ImageVideoStep.VIDEO_WAIT, imageType = "image/png", wanEvent = "job-1234")
        assertEquals(waiting, ImageVideoJob.read(waiting.toJson()))
    }

    @Test
    fun savedConversationRemainsBoundToTheImageStep() {
        val plan = ImageVideoPlan("canvaslab", "", "Foto", "Vídeo", wan = true)
        val waiting = ImageVideoJob(plan, step = ImageVideoStep.IMAGE_WAIT,
            imageConversation = "https://chatgpt.com/c/test-thread")
        assertEquals(waiting, ImageVideoJob.read(waiting.toJson()))
        val legacy = org.json.JSONObject(waiting.toJson()).apply { remove("imageConversation") }
        assertEquals(waiting.copy(imageConversation = null), ImageVideoJob.read(legacy.toString()))
    }

    @Test
    fun limitsNativeDownloadToTheMediaOrigin() {
        val url = java.net.URL("https://chatgpt.com/backend-api/estuary/content?id=generated")
        assertTrue(scopedChatGptMedia(url, "chatgpt.com"))
        assertFalse(scopedChatGptMedia(url, "www.chatgpt.com"))
        assertFalse(scopedChatGptMedia(java.net.URL("https://chatgpt.com/backend-api/accounts/check"), "chatgpt.com"))
        assertTrue(trustedMediaCdn(java.net.URL("https://files.oaiusercontent.com/generated.png")))
        assertFalse(trustedMediaCdn(java.net.URL("https://oaiusercontent.com.example.net/generated.png")))
        assertFalse(trustedMediaCdn(java.net.URL("http://files.oaiusercontent.com/generated.png")))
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
