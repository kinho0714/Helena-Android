package android.os
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
object Build {
    @JvmField val SUPPORTED_ABIS: Array<String> = arrayOf("x86_64")
    @JvmField val MODEL: String = "harness"
    @JvmField val MANUFACTURER: String = "harness"
    object VERSION { @JvmField val SDK_INT: Int = 35; @JvmField val RELEASE: String = "15" }
    object VERSION_CODES { const val O = 26; const val P = 28; const val Q = 29; const val R = 30; const val S = 31; const val TIRAMISU = 33; const val UPSIDE_DOWN_CAKE = 34; const val VANILLA_ICE_CREAM = 35 }
}
object SystemClock { @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000; @JvmStatic fun uptimeMillis(): Long = System.nanoTime() / 1_000_000 }
abstract class PowerManager {
    open val currentThermalStatus: Int get() = stub()
    open val isPowerSaveMode: Boolean get() = stub()
    open fun newWakeLock(flags: Int, tag: String): WakeLock = stub()
    abstract class WakeLock { open fun acquire(timeout: Long) { stub() }; open fun release() { stub() }; open val isHeld: Boolean get() = stub(); open fun setReferenceCounted(value: Boolean) { stub() } }
    companion object {
        const val PARTIAL_WAKE_LOCK = 1
        const val THERMAL_STATUS_NONE = 0; const val THERMAL_STATUS_LIGHT = 1; const val THERMAL_STATUS_MODERATE = 2
        const val THERMAL_STATUS_SEVERE = 3; const val THERMAL_STATUS_CRITICAL = 4; const val THERMAL_STATUS_EMERGENCY = 5; const val THERMAL_STATUS_SHUTDOWN = 6
    }
}
object BatteryManager { const val EXTRA_TEMPERATURE = "temperature"; const val EXTRA_LEVEL = "level"; const val EXTRA_SCALE = "scale" }
interface IBinder
object Environment { @JvmField val DIRECTORY_DOWNLOADS = "Download"; @JvmField val DIRECTORY_PICTURES = "Pictures"; @JvmField val DIRECTORY_MOVIES = "Movies" }
class Bundle { fun putBundle(k: String?, b: Bundle?) { stub() }; fun getBundle(k: String?): Bundle? = stub(); fun remove(k: String?) { stub() }; fun keySet(): Set<String> = stub(); fun isEmpty(): Boolean = stub() }
