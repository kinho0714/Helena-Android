package android.security.keystore
private fun stub(): Nothing = throw RuntimeException("Stub! (harness JVM)")
class KeyGenParameterSpec : java.security.spec.AlgorithmParameterSpec {
    class Builder(alias: String, purposes: Int) {
        fun setBlockModes(vararg m: String): Builder = stub(); fun setEncryptionPaddings(vararg p: String): Builder = stub()
        fun setKeySize(size: Int): Builder = stub(); fun setUserAuthenticationRequired(v: Boolean): Builder = stub(); fun setRandomizedEncryptionRequired(v: Boolean): Builder = stub()
        fun build(): KeyGenParameterSpec = stub()
    }
}
object KeyProperties {
    const val PURPOSE_ENCRYPT = 1; const val PURPOSE_DECRYPT = 2; const val BLOCK_MODE_GCM = "GCM"; const val ENCRYPTION_PADDING_NONE = "NoPadding"; const val KEY_ALGORITHM_AES = "AES"
}
