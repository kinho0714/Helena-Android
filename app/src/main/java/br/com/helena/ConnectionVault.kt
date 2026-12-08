package br.com.helena

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class ApiConnection(val model: String, val secret: String)

internal class ConnectionVault(context: Context) {
    private val settings = context.getSharedPreferences("helena_connections", Context.MODE_PRIVATE)

    fun configured(): Set<Engine> = Engine.entries.filter { settings.contains(it.name) }.toSet()
    fun model(engine: Engine): String = settings.getString("${engine.name}_model", engine.defaultModel)
        ?: engine.defaultModel

    fun save(engine: Engine, model: String, secret: String) {
        val encryption = cipher()
        encryption.init(Cipher.ENCRYPT_MODE, deviceKey(create = true))
        encryption.updateAAD(engine.name.toByteArray())
        val ciphertext = encryption.doFinal(secret.toByteArray())
        val encoded = listOf(encryption.iv, ciphertext).joinToString(".") {
            Base64.encodeToString(it, Base64.NO_WRAP)
        }
        check(settings.edit().putString(engine.name, encoded).putString("${engine.name}_model", model).commit())
    }

    fun remove(engine: Engine) {
        check(settings.edit().remove(engine.name).remove("${engine.name}_model").commit())
    }

    fun read(engine: Engine): ApiConnection? {
        val record = settings.getString(engine.name, null) ?: return null
        val (encodedIv, encodedSecret) = record.split('.', limit = 2)
        val iv = Base64.decode(encodedIv, Base64.NO_WRAP)
        val encrypted = Base64.decode(encodedSecret, Base64.NO_WRAP)
        val decryption = cipher()
        decryption.init(Cipher.DECRYPT_MODE, deviceKey(create = false), GCMParameterSpec(128, iv))
        decryption.updateAAD(engine.name.toByteArray())
        return ApiConnection(model(engine), decryption.doFinal(encrypted).toString(Charsets.UTF_8))
    }

    private fun cipher(): Cipher = Cipher.getInstance("AES/GCM/NoPadding")

    private fun deviceKey(create: Boolean): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KeyAlias, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KeyAlias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    private companion object {
        const val KeyAlias = "helena.api.connections.v1"
    }
}
