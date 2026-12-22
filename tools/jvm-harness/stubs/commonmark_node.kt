// Stub de compilação do CommonMark 0.24 (o jar real não está disponível neste ambiente).
// Qualquer chamada em tempo de execução lança exceção: os testes que dependem do parser aparecem como falha "Stub!".
package org.commonmark.node
private fun stub(): Nothing = throw RuntimeException("Stub! CommonMark indisponível no harness JVM")
abstract class Node {
    open val firstChild: Node? get() = stub()
    open val lastChild: Node? get() = stub()
    open val next: Node? get() = stub()
    open val previous: Node? get() = stub()
    open val parent: Node? get() = stub()
    open val sourceSpans: List<SourceSpan> get() = stub()
    open fun accept(visitor: Visitor) { stub() }
}
open class Block : Node()
class Document : Block()
class Heading : Block() { val level: Int get() = stub() }
class ListItem : Block()
class Paragraph : Block()
class SourceSpan { val lineIndex: Int get() = stub(); val columnIndex: Int get() = stub(); val length: Int get() = stub() }
class FencedCodeBlock : Block() { val literal: String get() = stub() }
class IndentedCodeBlock : Block() { val literal: String get() = stub() }
interface Visitor
abstract class AbstractVisitor : Visitor {
    open fun visit(node: FencedCodeBlock) { stub() }
    open fun visit(node: IndentedCodeBlock) { stub() }
    open fun visit(node: Heading) { stub() }
    open fun visit(node: Document) { stub() }
    open fun visit(node: Paragraph) { stub() }
    open fun visit(node: ListItem) { stub() }
    protected open fun visitChildren(parent: Node) { stub() }
}
