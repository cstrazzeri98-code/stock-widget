package io.github.sebytzr16.stockwidget.system

import android.app.Activity
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.ViewModel
import io.github.sebytzr16.stockwidget.R

internal class AppLockAuthenticator(
    private val activity: FragmentActivity,
    private val request: Request,
    private val onAuthenticated: (Purpose) -> Unit,
) {
    enum class Purpose { ENABLE, UNLOCK }

    class Request : ViewModel() {
        // Both callbacks reconnect to the in-flight authentication when the activity is recreated.
        var pending: Purpose? = null
    }

    private val keyguard = activity.getSystemService(KeyguardManager::class.java)
    private val credential = activity.activityResultRegistry.register(
        "app-lock-credential", activity, ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        finish(succeeded = result.resultCode == Activity.RESULT_OK)
    }
    private val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                finish(succeeded = true)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (request.pending == null) return
                when {
                    Build.VERSION.SDK_INT < 30 && errorCode in legacyCredentialErrors -> launchCredential()
                    errorCode == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL -> {
                        finish(succeeded = false)
                        show(R.string.app_lock_needs_screen_lock)
                    }
                    else -> {
                        finish(succeeded = false)
                        if (errorCode != BiometricPrompt.ERROR_CANCELED && errorCode != BiometricPrompt.ERROR_USER_CANCELED) {
                            Toast.makeText(activity, errString, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        },
    )

    fun authenticate(purpose: Purpose) {
        // BiometricPrompt ignores requests made after the FragmentManager saves its state.
        if (request.pending != null || activity.supportFragmentManager.isStateSaved) return
        if (keyguard?.isDeviceSecure != true) {
            show(R.string.app_lock_needs_screen_lock)
            return
        }

        request.pending = purpose
        val title = activity.getString(R.string.app_lock)
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) {
            info.setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        } else if (BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS) {
            // Android 9 and 10 do not accept the combined strong biometric and credential mask.
            info.setAllowedAuthenticators(BIOMETRIC_STRONG)
                .setNegativeButtonText(activity.getString(R.string.app_lock_use_credential))
        } else {
            launchCredential()
            return
        }
        prompt.authenticate(info.build())
    }

    @Suppress("DEPRECATION")
    private fun launchCredential() {
        val intent = keyguard?.createConfirmDeviceCredentialIntent(activity.getString(R.string.app_lock), null)
        if (intent == null) {
            finish(succeeded = false)
            show(R.string.app_lock_needs_screen_lock)
            return
        }
        try {
            credential.launch(intent)
        } catch (_: ActivityNotFoundException) {
            finish(succeeded = false)
            show(R.string.app_lock_auth_unavailable)
        }
    }

    private fun finish(succeeded: Boolean) {
        val purpose = request.pending ?: return
        request.pending = null
        if (succeeded) onAuthenticated(purpose)
    }

    private fun show(message: Int) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private companion object {
        val legacyCredentialErrors = setOf(
            BiometricPrompt.ERROR_NEGATIVE_BUTTON,
            BiometricPrompt.ERROR_LOCKOUT,
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT,
            BiometricPrompt.ERROR_HW_UNAVAILABLE,
            BiometricPrompt.ERROR_HW_NOT_PRESENT,
            BiometricPrompt.ERROR_NO_BIOMETRICS,
        )
    }
}
