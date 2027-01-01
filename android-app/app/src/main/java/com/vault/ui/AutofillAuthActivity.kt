package com.vault.ui

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.service.autofill.FillResponse
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.vault.autofill.VaultAutofillService
import com.vault.data.VaultRepository
import com.vault.security.BiometricKeyManager

class AutofillAuthActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)

        val pkg = intent.getStringExtra("PKG")
        val domain = intent.getStringExtra("DOMAIN")
        val userId = intent.getParcelableExtra("USER_ID", AutofillId::class.java)
        val passId = intent.getParcelableExtra("PASS_ID", AutofillId::class.java)

        fun finishWithFill() {
            val matches = VaultRepository.queryForAutofill(pkg, domain)
            if (matches.isEmpty()) {
                setResult(Activity.RESULT_CANCELED)
                finish()
                return
            }
            val builder = FillResponse.Builder()
            for (e in matches) {
                builder.addDataset(VaultAutofillService.buildDataset(packageName, e, userId, passId))
            }
            val reply = Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, builder.build())
            setResult(Activity.RESULT_OK, reply)
            finish()
        }

        if (BiometricKeyManager.hasEnrolled(this)) {
            BiometricKeyManager.unlock(this, onSuccess = { pwd ->
                if (VaultRepository.unlock(this, pwd).isSuccess) finishWithFill()
            }, onCancel = {})
        }

        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var pwd by remember { mutableStateOf("") }
                var err by remember { mutableStateOf<String?>(null) }
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center) {
                        Text("解锁本地密码库", style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = pwd,
                            onValueChange = { pwd = it },
                            label = { Text("主密码") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Spacer(Modifier.height(16.dp))
                        Button(onClick = {
                            VaultRepository.unlock(this@AutofillAuthActivity, pwd)
                                .onSuccess { finishWithFill() }
                                .onFailure { err = it.message }
                        }, modifier = Modifier.fillMaxWidth()) { Text("解锁并填充") }
                    }
                }
            }
        }
    }
}
