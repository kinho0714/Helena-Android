// Stubs de compilação para o harness JVM. Métodos sem implementação lançam exceção, como o android.jar de testes.
package android.content

import java.io.File

private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")

abstract class Context {
    open val filesDir: File get() = stub()
    open val cacheDir: File get() = stub()
    open val applicationContext: Context get() = stub()
    open val contentResolver: ContentResolver get() = stub()
    open val packageName: String get() = stub()
    open fun getSharedPreferences(name: String, mode: Int): SharedPreferences = stub()
    open fun <T> getSystemService(type: Class<T>): T? = stub()
    open fun getSystemService(name: String): Any? = stub()
    open fun registerReceiver(receiver: BroadcastReceiver?, filter: IntentFilter): Intent? = stub()
    open fun stopService(intent: Intent): Boolean = stub()
    open fun startService(intent: Intent): ComponentName? = stub()
    open fun startForegroundService(intent: Intent): ComponentName? = stub()
    open fun getString(id: Int): String = stub()
    companion object { const val MODE_PRIVATE = 0; const val NOTIFICATION_SERVICE = "notification"; const val POWER_SERVICE = "power" }
}
open class ContextWrapper : Context()
class ComponentName
abstract class BroadcastReceiver { abstract fun onReceive(context: Context, intent: Intent) }
open class Intent() {
    constructor(action: String) : this()
    constructor(context: Context, cls: Class<*>) : this()
    open fun getIntExtra(name: String, default: Int): Int = stub()
    open fun addFlags(flags: Int): Intent = stub()
    open fun setAction(action: String?): Intent = stub()
    open fun setPackage(name: String?): Intent = stub()
    open fun getBooleanExtra(name: String, default: Boolean): Boolean = stub()
    open fun putExtra(name: String, value: Long): Intent = stub()
    open fun putExtra(name: String, value: String?): Intent = stub()
    open fun putExtra(name: String, value: Int): Intent = stub()
    open fun putExtra(name: String, value: Boolean): Intent = stub()
    open fun getStringExtra(name: String): String? = stub()
    open var action: String? get() = stub(); set(@Suppress("UNUSED_PARAMETER") v) { stub() }
    companion object { const val ACTION_BATTERY_CHANGED = "android.intent.action.BATTERY_CHANGED"; const val FLAG_ACTIVITY_NEW_TASK = 0x10000000; const val FLAG_ACTIVITY_SINGLE_TOP = 0x20000000 }
}
class IntentFilter(action: String)
class ContentValues { fun put(key: String, value: String?) { stub() }; fun put(key: String, value: Int?) { stub() }; fun put(key: String, value: Long?) { stub() }; fun clear() { stub() } }
abstract class ContentResolver {
    open fun openInputStream(uri: android.net.Uri): java.io.InputStream? = stub()
    open fun openOutputStream(uri: android.net.Uri): java.io.OutputStream? = stub()
    open fun openOutputStream(uri: android.net.Uri, mode: String): java.io.OutputStream? = stub()
    open fun query(uri: android.net.Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): android.database.Cursor? = stub()
    open fun insert(uri: android.net.Uri, values: ContentValues): android.net.Uri? = stub()
    open fun update(uri: android.net.Uri, values: ContentValues, where: String?, args: Array<String>?): Int = stub()
    open fun delete(uri: android.net.Uri, where: String?, args: Array<String>?): Int = stub()
    open fun getType(uri: android.net.Uri): String? = stub()
}
interface SharedPreferences {
    fun getString(key: String, default: String?): String?
    fun getBoolean(key: String, default: Boolean): Boolean
    fun getInt(key: String, default: Int): Int
    fun getLong(key: String, default: Long): Long
    fun getStringSet(key: String, default: Set<String>?): Set<String>?
    fun contains(key: String): Boolean
    val all: Map<String, *>
    fun edit(): Editor
    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putStringSet(key: String, value: Set<String>?): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun apply()
        fun commit(): Boolean
    }
}

class ActivityNotFoundException : RuntimeException()
