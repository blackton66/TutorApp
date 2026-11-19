package com.example.tutorapp

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

class LockActivity : AppCompatActivity() {

    private lateinit var tvPinDisplay: TextView
    private lateinit var tvHint: TextView
    private val entered = StringBuilder()
    private var bioShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeHelper.applyFromPrefs(this)
        super.onCreate(savedInstanceState)

        if (!AppLockManager.isEnabled(this)) {
            AppLockManager.onUnlocked(this)
            finish()
            return
        }

        AppLockManager.lockScreenShowing = true
        setContentView(R.layout.activity_lock)

        tvPinDisplay = findViewById(R.id.tvPinDisplay)
        tvHint = findViewById(R.id.tvLockHint)

        val keys = listOf(
            R.id.key0, R.id.key1, R.id.key2, R.id.key3, R.id.key4,
            R.id.key5, R.id.key6, R.id.key7, R.id.key8, R.id.key9
        )
        keys.forEachIndexed { index, id ->
            findViewById<MaterialButton>(id).setOnClickListener { append(index.toString()) }
        }
        findViewById<MaterialButton>(R.id.keyBackspace).setOnClickListener {
            if (entered.isNotEmpty()) {
                entered.deleteCharAt(entered.length - 1)
                refresh()
            }
        }
        findViewById<MaterialButton>(R.id.keyBiometric).setOnClickListener { showBiometric() }

        val bioAvailable = BiometricManager.from(this)
            .canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS

        findViewById<MaterialButton>(R.id.keyBiometric).isEnabled =
            bioAvailable && AppSettings.biometricEnabled(this)

        refresh()
    }

    override fun onResume() {
        super.onResume()
        AppLockManager.lockScreenShowing = true
        val bioAvailable = BiometricManager.from(this)
            .canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
        if (!bioShown && bioAvailable && AppSettings.biometricEnabled(this)) {
            bioShown = true
            showBiometric()
        }
    }

    private fun append(digit: String) {
        if (entered.length >= 8) return
        entered.append(digit)
        refresh()
        val target = AppSettings.lockPin(this).length
        if (target in 4..8 && entered.length == target) verify()
    }

    private fun refresh() {
        tvPinDisplay.text = if (entered.isEmpty()) "—" else "●".repeat(entered.length)
    }

    private fun verify() {
        if (AppLockManager.checkPin(this, entered.toString())) {
            AppLockManager.onUnlocked(this)
            setResult(RESULT_OK)
            finish()
        } else {
            entered.clear()
            refresh()
            tvHint.text = "Неверный PIN, попробуйте снова"
            Toast.makeText(this, "Неверный PIN", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showBiometric() {
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    AppLockManager.onUnlocked(this@LockActivity)
                    setResult(RESULT_OK)
                    finish()
                }
                override fun onAuthenticationError(code: Int, msg: CharSequence) {
                    tvHint.text = "Введите PIN-код"
                }
            })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Вход в I.Tutor")
            .setSubtitle("Подтвердите личность")
            .setNegativeButtonText("Ввести PIN")
            .build()
        try { prompt.authenticate(info) } catch (e: Exception) { tvHint.text = "Введите PIN-код" }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        moveTaskToBack(true)
    }
}