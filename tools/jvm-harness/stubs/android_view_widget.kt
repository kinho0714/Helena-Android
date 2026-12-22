package android.view
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
open class View(context: android.content.Context?) {
    open var layoutParams: ViewGroup.LayoutParams? get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    open val parent: Any? get() = stub()
    open fun post(action: Runnable): Boolean = stub()
}
open class ViewGroup(context: android.content.Context?) : View(context) {
    open fun removeView(v: View?) { stub() }
    open fun addView(v: View?) { stub() }
    open fun removeAllViews() { stub() }
    open class LayoutParams(w: Int, h: Int) { companion object { const val MATCH_PARENT = -1; const val WRAP_CONTENT = -2 } }
}
