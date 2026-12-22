package android.database
interface Cursor : java.io.Closeable { fun moveToFirst(): Boolean; fun getColumnIndex(name: String): Int; fun getString(index: Int): String?; fun getLong(index: Int): Long }
