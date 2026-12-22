package android.app
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
open class Application : android.content.ContextWrapper() { companion object { const val MODE_PRIVATE = 0 } }
abstract class Service : android.content.ContextWrapper() {
    abstract fun onBind(intent: android.content.Intent?): android.os.IBinder?
    open fun onStartCommand(intent: android.content.Intent?, flags: Int, startId: Int): Int = stub()
    open fun onCreate() {}
    open fun onDestroy() {}
    open fun onTimeout(startId: Int, type: Int) {}
    fun startForeground(id: Int, notification: Notification) { stub() }
    fun startForeground(id: Int, notification: Notification, type: Int) { stub() }
    fun stopForeground(flags: Int) { stub() }
    fun stopSelf() { stub() }
    fun stopSelf(startId: Int) { stub() }
    fun stopSelfResult(startId: Int): Boolean = stub()
    companion object { const val START_NOT_STICKY = 2; const val START_STICKY = 1; const val STOP_FOREGROUND_REMOVE = 1 }
}
class ActivityManager {
    fun getMemoryInfo(info: MemoryInfo) { stub() }
    val memoryClass: Int get() = stub()
    val largeMemoryClass: Int get() = stub()
    class MemoryInfo { @JvmField var availMem: Long = 0; @JvmField var totalMem: Long = 0; @JvmField var threshold: Long = 0; @JvmField var lowMemory: Boolean = false }
}
class Notification {
    class Builder(context: android.content.Context, channel: String) {
        fun setSmallIcon(id: Int): Builder = stub(); fun setContentTitle(t: CharSequence?): Builder = stub(); fun setContentText(t: CharSequence?): Builder = stub()
        fun setOngoing(v: Boolean): Builder = stub(); fun setOnlyAlertOnce(v: Boolean): Builder = stub(); fun setProgress(max: Int, p: Int, ind: Boolean): Builder = stub()
        fun setContentIntent(i: PendingIntent?): Builder = stub(); fun setAutoCancel(v: Boolean): Builder = stub(); fun setCategory(c: String?): Builder = stub()
        fun addAction(icon: Int, title: CharSequence?, intent: PendingIntent?): Builder = stub(); fun setSilent(v: Boolean): Builder = stub(); fun setStyle(s: Any?): Builder = stub()
        fun setForegroundServiceBehavior(v: Int): Builder = stub(); fun build(): Notification = stub()
        fun setVisibility(v: Int): Builder = stub(); fun addAction(action: Action): Builder = stub()
    }
    class Action { class Builder(icon: Any?, title: CharSequence?, intent: PendingIntent?) { fun build(): Action = stub() } }
    companion object { const val CATEGORY_PROGRESS = "progress"; const val FOREGROUND_SERVICE_IMMEDIATE = 1; const val VISIBILITY_PRIVATE = 0; const val VISIBILITY_PUBLIC = 1 }
}
class NotificationChannel(id: String, name: CharSequence, importance: Int) { var description: String? = null; fun setShowBadge(v: Boolean) {} }
class NotificationManager {
    fun createNotificationChannel(channel: NotificationChannel) { stub() }
    fun notify(id: Int, n: Notification) { stub() }
    fun notify(tag: String?, id: Int, n: Notification) { stub() }
    fun cancel(id: Int) { stub() }
    fun cancel(tag: String?, id: Int) { stub() }
    fun areNotificationsEnabled(): Boolean = stub()
    companion object { const val IMPORTANCE_LOW = 2; const val IMPORTANCE_DEFAULT = 3; const val IMPORTANCE_MIN = 1 }
}
class PendingIntent {
    companion object {
        const val FLAG_IMMUTABLE = 0x04000000; const val FLAG_UPDATE_CURRENT = 0x08000000
        @JvmStatic fun getActivity(c: android.content.Context, code: Int, i: android.content.Intent, flags: Int): PendingIntent = stub()
        @JvmStatic fun getService(c: android.content.Context, code: Int, i: android.content.Intent, flags: Int): PendingIntent = stub()
        @JvmStatic fun getBroadcast(c: android.content.Context, code: Int, i: android.content.Intent, flags: Int): PendingIntent = stub()
    }
}
