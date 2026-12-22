package androidx.annotation
@Retention(AnnotationRetention.SOURCE) annotation class RequiresApi(val value: Int = 0, val api: Int = 0)
@Retention(AnnotationRetention.SOURCE) annotation class VisibleForTesting(val otherwise: Int = 0)
