package com.vault.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object BiometricKeyManager {
    private const val KEY_ALIAS = "LocalVaultBiometricKey"
    private const val PREFS = "vault_bio_prefs"
    private const val KEY_PWD = "enc_pwd"
    private const val KEY_IV = "enc_iv"

    fun isAvailable(ctx: Context): Boolean =
        BiometricManager.from(ctx).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
            BiometricManager.BIOMETRIC_SUCCESS

    fun hasEnrolled(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).contains(KEY_PWD)

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        ks.getKey(KEY_ALIAS, null)?.let { return it as SecretKey }
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    fun enroll(activity: FragmentActivity, masterPassword: String, onDone: (Boolean) -> Unit) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, getOrCreateKey()) }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(res: BiometricPrompt.AuthenticationResult) {
                    val c = res.cryptoObject?.cipher ?: return onDone(false)
                    val enc = c.doFinal(masterPassword.toByteArray(Charsets.UTF_8))
                    activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putString(KEY_PWD, Base64.encodeToString(enc, Base64.NO_WRAP))
                        .putString(KEY_IV, Base64.encodeToString(c.iv, Base64.NO_WRAP))
                        .apply()
                    onDone(true)
                }
                override fun onAuthenticationError(code: Int, err: CharSequence) = onDone(false)
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("启用指纹快速解锁")
            .setNegativeButtonText("取消")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    fun unlock(activity: FragmentActivity, onSuccess: (String) -> Unit, onCancel: () -> Unit) {
        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val enc = prefs.getString(KEY_PWD, null) ?: return onCancel()
        val iv = prefs.getString(KEY_IV, null) ?: return onCancel()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(res: BiometricPrompt.AuthenticationResult) {
                    val c = res.cryptoObject?.cipher ?: return onCancel()
                    val plain = c.doFinal(Base64.decode(enc, Base64.NO_WRAP))
                    val pwd = String(plain, Charsets.UTF_8)
                    plain.fill(0)
                    onSuccess(pwd)
                }
                override fun onAuthenticationError(code: Int, err: CharSequence) = onCancel()
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("验证指纹解锁密码库")
            .setNegativeButtonText("使用主密码")
            .build()
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }
}
