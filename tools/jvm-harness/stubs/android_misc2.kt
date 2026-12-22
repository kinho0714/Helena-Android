package android.os
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
class Parcel { fun marshall(): ByteArray = stub(); fun recycle() { stub() }; fun writeBundle(b: Bundle?) { stub() }; fun dataSize(): Int = stub()
    companion object { @JvmStatic fun obtain(): Parcel = stub() } }
class Message
