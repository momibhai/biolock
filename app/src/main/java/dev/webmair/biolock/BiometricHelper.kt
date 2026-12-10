package dev.webmair.biolock

import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/** Real-time fingerprint scan using the phone's own sensor (AndroidX BiometricPrompt). */
object BiometricHelper {

    sealed class Status {
        object Ready : Status()
        object NoHardware : Status()
        object NoneEnrolled : Status()  // user hasn't added a fingerprint in phone settings
        object Unavailable : Status()
    }

    private fun authenticators(): Int = BIOMETRIC_STRONG or BIOMETRIC_WEAK

    fun status(activity: AppCompatActivity): Status {
        val manager = BiometricManager.from(activity)
        return when (manager.canAuthenticate(authenticators())) {
            BiometricManager.BIOMETRIC_SUCCESS -> Status.Ready
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> Status.NoHardware
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> Status.NoneEnrolled
            else -> Status.Unavailable
        }
    }

    fun prompt(
        activity: AppCompatActivity,
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(activity, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    // One wrong touch; the system lets the user try again. No callback needed.
                }
            })

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText("Cancel")
            .setAllowedAuthenticators(authenticators())
            .build()

        prompt.authenticate(info)
    }
}
