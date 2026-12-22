package androidx.lifecycle
import kotlinx.coroutines.CoroutineScope
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
abstract class ViewModel { protected open fun onCleared() {} }
open class AndroidViewModel(private val application: android.app.Application) : ViewModel() { open fun <T : android.app.Application> getApplication(): T = stub() }
val ViewModel.viewModelScope: CoroutineScope get() = stub()
interface LifecycleOwner
val LifecycleOwner.lifecycleScope: CoroutineScope get() = stub()
