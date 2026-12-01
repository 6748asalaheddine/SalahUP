package com.salamat.messenger

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONObject

class AuthActivity : AppCompatActivity() {

    private lateinit var session: Session
    private var registerMode = false

    private lateinit var tabLogin: TextView
    private lateinit var tabRegister: TextView
    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tilName: TextInputLayout
    private lateinit var tilUsername: TextInputLayout
    private lateinit var tilEmail: TextInputLayout
    private lateinit var tilIdentifier: TextInputLayout
    private lateinit var etName: TextInputEditText
    private lateinit var etUsername: TextInputEditText
    private lateinit var etEmail: TextInputEditText
    private lateinit var etIdentifier: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var tvError: TextView
    private lateinit var btnSubmit: MaterialButton
    private lateinit var progress: LinearProgressIndicator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        session = (application as SalamatApp).session

        // Forced in-app update check BEFORE any other UI (non-cancelable; GitHub
        // unreachable -> graceful fallback to proceed). Keep server URL unchanged.
        UpdateManager.check(this) { proceedAfterUpdateCheck() }
    }

    private fun proceedAfterUpdateCheck() {
        if (isFinishing || isDestroyed) return

        if (session.isLoggedIn) {
            openMain()
            return
        }

        setContentView(R.layout.activity_auth)
        Insets.vertical(findViewById(R.id.authRoot))
        bindViews()

        tabLogin.setOnClickListener { setMode(false) }
        tabRegister.setOnClickListener { setMode(true) }
        btnSubmit.setOnClickListener { submit() }
        etPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else {
                false
            }
        }
        setMode(false)
    }

    private fun bindViews() {
        tabLogin = findViewById(R.id.tabLogin)
        tabRegister = findViewById(R.id.tabRegister)
        tvTitle = findViewById(R.id.tvAuthTitle)
        tvSubtitle = findViewById(R.id.tvAuthSubtitle)
        tilName = findViewById(R.id.tilName)
        tilUsername = findViewById(R.id.tilUsername)
        tilEmail = findViewById(R.id.tilEmail)
        tilIdentifier = findViewById(R.id.tilIdentifier)
        etName = findViewById(R.id.etName)
        etUsername = findViewById(R.id.etUsername)
        etEmail = findViewById(R.id.etEmail)
        etIdentifier = findViewById(R.id.etIdentifier)
        etPassword = findViewById(R.id.etPassword)
        tvError = findViewById(R.id.tvAuthError)
        btnSubmit = findViewById(R.id.btnSubmit)
        progress = findViewById(R.id.authProgress)
    }

    private fun setMode(register: Boolean) {
        registerMode = register
        tilName.isVisible = register
        tilUsername.isVisible = register
        tilEmail.isVisible = register
        tilIdentifier.isVisible = !register

        tvTitle.setText(if (register) R.string.create_title else R.string.welcome_back)
        tvSubtitle.setText(if (register) R.string.create_sub else R.string.welcome_sub)
        btnSubmit.setText(if (register) R.string.register else R.string.login)

        val selected = ContextCompat.getDrawable(this, R.drawable.bg_tab_selected)
        val accent = ContextCompat.getColor(this, R.color.on_accent)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)

        tabLogin.background = if (register) null else selected
        tabLogin.setTextColor(if (register) secondary else accent)
        tabRegister.background = if (register) selected else null
        tabRegister.setTextColor(if (register) accent else secondary)

        tvError.isVisible = false
    }

    private fun submit() {
        hideErrors()
        val password = etPassword.text?.toString().orEmpty()

        if (registerMode) {
            val name = etName.text?.toString().orEmpty().trim()
            val username = etUsername.text?.toString().orEmpty().trim()
            val email = etEmail.text?.toString().orEmpty().trim()

            if (name.isBlank() || username.isBlank() || email.isBlank() || password.isBlank()) {
                showError(getString(R.string.missing_fields))
                return
            }
            if (!Regex("^[A-Za-z0-9_]{3,20}$").matches(username)) {
                showError(getString(R.string.username_invalid))
                return
            }
            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                showError(getString(R.string.email_invalid))
                return
            }
            if (password.length < 6) {
                showError(getString(R.string.password_short))
                return
            }

            setLoading(true)
            ApiClient.register(name, username, email, password, authCallback())
        } else {
            val identifier = etIdentifier.text?.toString().orEmpty().trim()
            if (identifier.isBlank() || password.isBlank()) {
                showError(getString(R.string.missing_fields))
                return
            }
            setLoading(true)
            ApiClient.login(identifier, password, authCallback())
        }
    }

    private fun authCallback(): ApiCallback = object : ApiCallback {
        override fun onSuccess(body: JSONObject) {
            if (isFinishing || isDestroyed) return
            val token = body.optString("token")
            val userJson = body.optJSONObject("user")
            if (token.isBlank() || userJson == null) {
                setLoading(false)
                showError(getString(R.string.error_generic))
                return
            }
            session.saveAuth(token, User.fromJson(userJson))
            Realtime.connect()
            openMain()
        }

        override fun onError(message: String, code: Int) {
            if (isFinishing || isDestroyed) return
            setLoading(false)
            showError(message)
        }
    }

    private fun showError(message: String) {
        tvError.text = message
        tvError.isVisible = true
    }

    private fun hideErrors() {
        tvError.isVisible = false
    }

    private fun setLoading(loading: Boolean) {
        progress.isVisible = loading
        btnSubmit.isEnabled = !loading
        btnSubmit.alpha = if (loading) 0.65f else 1f
    }

    private fun openMain() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
