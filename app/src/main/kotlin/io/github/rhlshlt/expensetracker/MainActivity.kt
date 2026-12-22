package io.github.rhlshlt.expensetracker

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import androidx.glance.appwidget.updateAll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.rhlshlt.expensetracker.settings.AppLock
import io.github.rhlshlt.expensetracker.settings.AskFingerprint
import io.github.rhlshlt.expensetracker.settings.ThemeSettings
import io.github.rhlshlt.expensetracker.ui.ExpenseTheme
import io.github.rhlshlt.expensetracker.ui.isDark
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

class MainActivity : FragmentActivity() {

    private val viewModel: AppViewModel by viewModel()
    private val lock: AppLock by inject()
    private val look: ThemeSettings by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen().setKeepOnScreenCondition { viewModel.storage.value == null }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handle(intent) // not again after rotating the phone
        lifecycleScope.launch { lock.settings.collect { hideFromRecentApps(it.isOn) } }
        lifecycleScope.launch { look.choice.drop(1).collect { SpendingWidget().updateAll(this@MainActivity) } }
        setContent {
            val choice by look.choice.collectAsStateWithLifecycle()
            val isDark = choice.mode.isDark()
            LaunchedEffect(isDark) { showBarsFor(isDark) }
            ExpenseTheme(choice) { ExpenseApp(lock, fingerprint(), viewModel) }
        }
    }

    /** The clock and the buttons at the edges must stay readable when the app is not as dark as the phone. */
    private fun showBarsFor(isDark: Boolean) = enableEdgeToEdge(
        statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { isDark },
        // Android's usual shades behind the three buttons.
        navigationBarStyle = SystemBarStyle.auto(Color.argb(0xe6, 0xFF, 0xFF, 0xFF), Color.argb(0x80, 0x1b, 0x1b, 0x1b)) { isDark },
    )

    override fun onStart() {
        super.onStart()
        lock.onShown()
        viewModel.onShown()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) lock.onHidden()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent) {
        if (intent.action == ACTION_ADD_ENTRY) viewModel.addEntry()
        // Only the link is passed on. Nothing happens until the user agrees on the screen it opens.
        if (intent.action == Intent.ACTION_VIEW) intent.dataString?.let(viewModel::openInvite)
        // Reopening the app from the recent apps repeats the last intent, but the message was dealt with.
        val isRepeated = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (isRepeated) return
        sharedText(intent)?.let { viewModel.openMessage(it) }
        foundMessage(intent)?.let { viewModel.openMessage(it) }
    }

    /** A bank message, sent with Android's share menu or the menu for selected text. */
    private fun sharedText(intent: Intent): String? = when (intent.action) {
        Intent.ACTION_SEND -> intent.getCharSequenceExtra(Intent.EXTRA_TEXT)
        Intent.ACTION_PROCESS_TEXT -> intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)
        else -> null
    }?.toString()

    /** Null if this phone has no fingerprint or face set up. */
    private fun fingerprint(): AskFingerprint? {
        val canAsk = BiometricManager.from(this).canAuthenticate(BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
        return if (canAsk) ::askFingerprint else null
    }

    private fun askFingerprint(onSuccess: () -> Unit) {
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onSuccess()
        }
        val text = BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.app_name))
            .setNegativeButtonText(getString(R.string.use_pin))
            .setAllowedAuthenticators(BIOMETRIC_WEAK)
            .build()
        BiometricPrompt(this, ContextCompat.getMainExecutor(this), callback).authenticate(text)
    }

    /** Android keeps a picture of each app for its list of recent apps, which would show amounts. */
    private fun hideFromRecentApps(hide: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setRecentsScreenshotEnabled(!hide)
        } else if (hide) {
            // Older versions can only do this by blocking screenshots as well.
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    companion object {
        const val ACTION_ADD_ENTRY = "io.github.rhlshlt.expensetracker.ADD_ENTRY"
    }
}
