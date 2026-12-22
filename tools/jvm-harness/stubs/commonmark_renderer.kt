package org.commonmark.renderer.text
private fun stub(): Nothing = throw RuntimeException("Stub! CommonMark indisponível no harness JVM")
class TextContentRenderer {
    fun render(node: org.commonmark.node.Node): String = stub()
    class Builder { fun extensions(value: Iterable<org.commonmark.Extension>): Builder = stub(); fun build(): TextContentRenderer = stub() }
    companion object { @JvmStatic fun builder(): Builder = stub() }
}
