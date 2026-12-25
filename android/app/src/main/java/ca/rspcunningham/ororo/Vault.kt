package ca.rspcunningham.ororo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.google.gson.Gson
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The API uses Basic auth on each call. Only store an encrypted account on disk. */
class Vault(context: Context) {
    private val store = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private val alias = "ororo.account.v1"
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")
    private fun key() = keys().getKey(alias, null) as? SecretKey
        ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }

    fun save(account: Account) {
        val aes = cipher().apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = aes.doFinal(Gson().toJson(account).toByteArray())
        check(store.edit().putString("account", Base64.encodeToString(aes.iv + data, Base64.NO_WRAP)).commit())
    }

    fun load(): Account? {
        val value = store.getString("account", null) ?: return null
        return runCatching {
            val bytes = Base64.decode(value, Base64.NO_WRAP)
            val aes = cipher().apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12)) }
            Gson().fromJson(String(aes.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8), Account::class.java)
        }.getOrElse { clear(); null }
    }

    fun clear() {
        store.edit().clear().apply()
        runCatching { keys().deleteEntry(alias) }
    }
}
