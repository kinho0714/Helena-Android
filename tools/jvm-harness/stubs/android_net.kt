package android.net
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
abstract class Uri {
    abstract val host: String?
    abstract val scheme: String?
    abstract val path: String?
    abstract val lastPathSegment: String?
    abstract val userInfo: String?
    abstract val encodedAuthority: String?
    abstract val port: Int
    abstract val query: String?
    abstract val fragment: String?
    abstract fun getQueryParameter(key: String): String?
    companion object {
        @JvmStatic fun parse(value: String): Uri = stub()
        @JvmStatic fun fromFile(file: java.io.File): Uri = stub()
        @JvmField val EMPTY: Uri? = null
    }
}
