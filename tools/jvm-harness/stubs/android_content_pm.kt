package android.content.pm
object ServiceInfo { const val FOREGROUND_SERVICE_TYPE_DATA_SYNC = 1; const val FOREGROUND_SERVICE_TYPE_SPECIAL_USE = 0x40000000; const val FOREGROUND_SERVICE_TYPE_SHORT_SERVICE = 0x800 }
class PackageManager { companion object { const val PERMISSION_GRANTED = 0 } }
class PackageInfo { @JvmField var versionName: String? = null; @JvmField var packageName: String? = null; val longVersionCode: Long get() = 0 }
