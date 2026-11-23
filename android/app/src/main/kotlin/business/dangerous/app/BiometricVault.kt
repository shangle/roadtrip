package business.dangerous.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object BiometricVault {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "db_passcode_vault_v1"
    private const val PREFS_NAME = "db_vault_prefs"
    private const val PREF_CIPHER = "vault_cipher_b64"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()

        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        kg.init(spec)
        return kg.generateKey()
    }

    private fun encryptMap(map: JSONObject): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(map.toString().toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptMap(encoded: String): JSONObject {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        val ivLen = combined[0].toInt() and 0xFF
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val plain = String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        return JSONObject(plain)
    }

    private fun loadStoredPasscodes(context: Context): JSONObject {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(PREF_CIPHER, null) ?: return JSONObject()
        return runCatching { decryptMap(raw) }.getOrElse { JSONObject() }
    }

    fun canUseBiometrics(context: Context): Boolean {
        val bm = BiometricManager.from(context)
        val authTypes = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return bm.canAuthenticate(authTypes) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun hasPasscodes(context: Context): Boolean {
        if (!canUseBiometrics(context)) return false
        return loadStoredPasscodes(context).length() > 0
    }

    fun savePasscode(context: Context, tripId: String, passcode: String) {
        if (tripId.isBlank() || passcode.isBlank()) return
        runCatching {
            val map = loadStoredPasscodes(context)
            map.put(tripId, passcode)
            val encrypted = encryptMap(map)
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(PREF_CIPHER, encrypted)
                .apply()
        }
    }

    fun authenticateAndGetPasscodes(
        activity: FragmentActivity,
        onSuccess: (List<String>) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!canUseBiometrics(activity)) {
            onError("Biometric unlock not available on this device")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    val map = loadStoredPasscodes(activity)
                    val list = mutableListOf<String>()
                    val keys = map.keys()
                    while (keys.hasNext()) {
                        val pw = map.optString(keys.next(), "")
                        if (pw.isNotBlank() && !list.contains(pw)) list.add(pw)
                    }
                    onSuccess(list)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock Encrypted Trip")
            .setSubtitle("Verify to fill your saved trip passcode")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        prompt.authenticate(info)
    }
}
