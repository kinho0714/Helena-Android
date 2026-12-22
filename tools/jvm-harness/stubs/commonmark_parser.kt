package org.commonmark.parser
private fun stub(): Nothing = throw RuntimeException("Stub! CommonMark indisponível no harness JVM")
enum class IncludeSourceSpans { NONE, BLOCKS, BLOCKS_AND_INLINES }
class Parser {
    fun parse(input: String): org.commonmark.node.Node = stub()
    class Builder {
        fun includeSourceSpans(value: IncludeSourceSpans): Builder = stub()
        fun extensions(value: Iterable<org.commonmark.Extension>): Builder = stub()
        fun build(): Parser = stub()
    }
    companion object { @JvmStatic fun builder(): Builder = stub() }
}
