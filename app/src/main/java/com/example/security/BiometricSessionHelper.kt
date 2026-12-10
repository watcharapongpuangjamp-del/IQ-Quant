package com.example.security

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object BiometricSessionHelper {

    fun isBiometricAvailable(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK
        }
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticateToRestoreSession(
        activity: FragmentActivity,
        onAuthenticated: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!isBiometricAvailable(activity)) {
            onError("อุปกรณ์นี้ยังไม่รองรับหรือยังไม่ได้ตั้งค่า Biometric / Screen Lock")
            return
        }
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onAuthenticated()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    onError("การยืนยันตัวตน Biometric ไม่ผ่าน กรุณาลองใหม่")
                }
            },
        )

        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ปลดล็อก IQ Option Session")
            .setSubtitle("ยืนยันลายนิ้วมือหรือใบหน้าเพื่อกู้คืน Session โดยไม่ต้องกรอกรหัสผ่าน")
            .setConfirmationRequired(false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
        } else {
            builder.setNegativeButtonText("ใช้รหัสผ่านแทน")
        }

        prompt.authenticate(builder.build())
    }
}
