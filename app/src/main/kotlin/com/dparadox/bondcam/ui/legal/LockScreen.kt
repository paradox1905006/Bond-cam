package com.dparadox.bondcam.ui.legal

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.dparadox.bondcam.R
import com.dparadox.bondcam.security.AppLockManager
import com.dparadox.bondcam.ui.components.ActionButton
import com.dparadox.bondcam.ui.components.ErrorText

private tailrec fun Context.findActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun LockScreen(
    biometricEnabled: Boolean,
    verify: (String, Long) -> AppLockManager.VerifyResult,
    onBiometricSuccess: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val activity = context.findActivity()
    val wrong = stringResource(R.string.lock_wrong_pin)
    val throttled = stringResource(R.string.lock_throttled)
    val biometricAvailable = biometricEnabled && activity != null &&
        BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    val promptTitle = stringResource(R.string.lock_biometric_title)
    val promptCancel = stringResource(R.string.lock_biometric_cancel)

    fun submit() {
        error = when (val r = verify(pin, SystemClock.elapsedRealtime())) {
            AppLockManager.VerifyResult.Success -> null
            AppLockManager.VerifyResult.Wrong -> wrong
            is AppLockManager.VerifyResult.Throttled -> throttled.format(r.waitMillis / 1000 + 1)
        }
        pin = ""
    }

    fun showBiometric() {
        val a = activity ?: return
        val prompt = BiometricPrompt(
            a, ContextCompat.getMainExecutor(a),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onBiometricSuccess()
            },
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle(promptTitle)
                .setNegativeButtonText(promptCancel)
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .build(),
        )
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it.filter(Char::isDigit).take(12) },
            label = { Text(stringResource(R.string.lock_pin_label)) },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        error?.let { ErrorText(it) }
        ActionButton(R.string.lock_unlock, ::submit, Modifier.fillMaxWidth(), enabled = pin.length >= 4)
        if (biometricAvailable) ActionButton(R.string.lock_use_biometric, ::showBiometric, Modifier.fillMaxWidth(), primary = false)
    }
}
