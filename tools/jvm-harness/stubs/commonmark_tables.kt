package org.commonmark.ext.gfm.tables
private fun stub(): Nothing = throw RuntimeException("Stub! CommonMark indisponível no harness JVM")
class TablesExtension : org.commonmark.Extension { companion object { @JvmStatic fun create(): org.commonmark.Extension = stub() } }
class TableRow : org.commonmark.node.Node()
