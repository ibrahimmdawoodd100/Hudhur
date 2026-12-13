package com.hudhur.core.util

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class BioError(val kind: String, msg: String) : Exception(msg)

/**
 * The phone's fingerprint/face, bound to a hardware key (Android Keystore).
 * Like the old WebAuthn credential: a "credId" is stored on the employee record,
 * and every punch requires a real signature made by that key after the user
 * verifies with biometrics. A new fingerprint enrolment invalidates the key.
 */
object BioKey {
    private const val KS = "AndroidKeyStore"
    private val modern = Build.VERSION.SDK_INT >= 30
    private val AUTH = if (modern) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_STRONG

    fun available(a: FragmentActivity) = BiometricManager.from(a).canAuthenticate(AUTH) == BiometricManager.BIOMETRIC_SUCCESS

    fun statusMessage(a: FragmentActivity): String? = when (BiometricManager.from(a).canAuthenticate(AUTH)) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "لا توجد بصمة مسجّلة على الجهاز — فعّل البصمة من إعدادات الموبايل"
        else -> "الجهاز لا يدعم بصمة النظام أو البصمة غير مفعلة"
    }

    private fun ks() = KeyStore.getInstance(KS).apply { load(null) }

    /** Creates a new key and returns its credId (base64 of SHA-256 of the public key). */
    fun create(alias: String): String {
        runCatching { ks().deleteEntry(alias) }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .apply {
                if (modern) setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                else @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(-1)
                if (Build.VERSION.SDK_INT >= 24) setInvalidatedByBiometricEnrollment(true)
            }
            .build()
        val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KS)
        kpg.initialize(spec)
        return credId(kpg.generateKeyPair().public.encoded)
    }

    fun credIdOf(alias: String): String? = runCatching { ks().getCertificate(alias)?.publicKey?.encoded?.let(::credId) }.getOrNull()

    private fun credId(pub: ByteArray) =
        Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(pub), Base64.NO_WRAP)

    /** Shows the system fingerprint prompt and proves possession of the key. */
    suspend fun verify(a: FragmentActivity, alias: String, title: String = "تأكيد البصمة", subtitle: String = "ضع إصبعك على مستشعر البصمة"): String {
        val key = runCatching { ks().getKey(alias, null) as PrivateKey? }.getOrNull()
            ?: throw BioError("NoKey", "لا يوجد معرف بصمة - اضغط إعادة تسجيل البصمة")
        val sig = try {
            Signature.getInstance("SHA256withECDSA").apply { initSign(key) }
        } catch (e: android.security.keystore.KeyPermanentlyInvalidatedException) {
            throw BioError("Invalidated", "تغيّرت بصمات الجهاز — أعد تسجيل البصمة")
        } catch (e: Exception) {
            throw BioError("NoKey", "البصمة غير متاحة - أعد التسجيل")
        }
        val result = prompt(a, title, subtitle, BiometricPrompt.CryptoObject(sig))
        val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val s = result.cryptoObject?.signature ?: throw BioError("Failed", "فشل التحقق من البصمة")
        s.update(challenge)
        s.sign()
        return credIdOf(alias) ?: throw BioError("NoKey", "معرف البصمة تالف")
    }

    /** Biometric prompt without a key (used only to unlock screens). */
    suspend fun confirm(a: FragmentActivity, title: String, subtitle: String) { prompt(a, title, subtitle, null) }

    private suspend fun prompt(a: FragmentActivity, title: String, subtitle: String, crypto: BiometricPrompt.CryptoObject?): BiometricPrompt.AuthenticationResult =
        suspendCancellableCoroutine { cont ->
            val p = BiometricPrompt(a, ContextCompat.getMainExecutor(a), object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) { if (cont.isActive) cont.resume(r) }
                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    if (!cont.isActive) return
                    val kind = if (code == BiometricPrompt.ERROR_USER_CANCELED || code == BiometricPrompt.ERROR_NEGATIVE_BUTTON || code == BiometricPrompt.ERROR_CANCELED) "Abort" else "NotAllowed"
                    cont.resumeWith(Result.failure(BioError(kind, if (kind == "Abort") "تم إلغاء طلب البصمة" else msg.toString())))
                }
            })
            val info = BiometricPrompt.PromptInfo.Builder().setTitle(title).setSubtitle(subtitle)
                .setAllowedAuthenticators(AUTH)
                .apply { if (!modern) setNegativeButtonText("إلغاء") }
                .build()
            if (crypto != null) p.authenticate(info, crypto) else p.authenticate(info)
            cont.invokeOnCancellation { p.cancelAuthentication() }
        }
}
