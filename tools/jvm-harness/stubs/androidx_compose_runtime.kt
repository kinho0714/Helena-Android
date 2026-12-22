// Estado observável simplificado: guarda o valor sem snapshot. Suficiente para lógica testada em JVM.
package androidx.compose.runtime
import kotlin.reflect.KProperty
interface State<out T> { val value: T }
interface MutableState<T> : State<T> { override var value: T }
private class Holder<T>(override var value: T) : MutableState<T>
fun <T> mutableStateOf(value: T, policy: Any? = null): MutableState<T> = Holder(value)
fun mutableIntStateOf(value: Int): MutableState<Int> = Holder(value)
fun mutableLongStateOf(value: Long): MutableState<Long> = Holder(value)
operator fun <T> State<T>.getValue(thisObj: Any?, property: KProperty<*>): T = value
operator fun <T> MutableState<T>.setValue(thisObj: Any?, property: KProperty<*>, value: T) { this.value = value }
class SnapshotStateMap<K, V> : MutableMap<K, V> by LinkedHashMap()
class SnapshotStateList<T> : MutableList<T> by ArrayList()
fun <K, V> mutableStateMapOf(vararg pairs: Pair<K, V>): SnapshotStateMap<K, V> = SnapshotStateMap<K, V>().also { it.putAll(pairs) }
fun <T> mutableStateListOf(vararg items: T): SnapshotStateList<T> = SnapshotStateList<T>().also { it.addAll(items) }
