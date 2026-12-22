package br.com.helena
import org.junit.Test
import org.junit.Assert.*

class BridgeIntegrationTest {
    private val answer = mapOf("tarefa" to "a", "situacao" to "concluido", "pronto" to "true", "resultado" to "ok")
    @Test fun complete() = assertNull(bridgeCheck("a", answer))
    @Test fun mismatched() = assertNotNull(bridgeCheck("b", answer))
    @Test fun pending() = assertNotNull(bridgeCheck("a", answer + ("situacao" to "fila")))
    @Test fun missingResult() = assertNotNull(bridgeCheck("a", answer - "resultado"))
    @Test fun notReady() = assertNotNull(bridgeCheck("a", answer + ("pronto" to "false")))
}
