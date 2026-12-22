package android.provider
object OpenableColumns { const val DISPLAY_NAME = "_display_name"; const val SIZE = "_size" }
object MediaStore {
    object MediaColumns { const val DISPLAY_NAME = "_display_name"; const val MIME_TYPE = "mime_type"; const val RELATIVE_PATH = "relative_path"; const val IS_PENDING = "is_pending"; const val SIZE = "_size" }
    object Downloads { val EXTERNAL_CONTENT_URI: android.net.Uri get() = throw RuntimeException("Stub!") }
    object Images { object Media { val EXTERNAL_CONTENT_URI: android.net.Uri get() = throw RuntimeException("Stub!") } }
    object Video { object Media { val EXTERNAL_CONTENT_URI: android.net.Uri get() = throw RuntimeException("Stub!") } }
}
