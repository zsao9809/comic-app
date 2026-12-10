package com.baimiao.reader

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import com.baimiao.reader.ui.BaimiaoApp
import com.baimiao.reader.ui.LaunchGate
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val ready = mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }

        val application = application as BaimiaoApplication
        val isDemo = BuildConfig.DEBUG && intent.getBooleanExtra(EXTRA_DEMO, false)
        if (isDemo) {
            ready.value = false
            lifecycleScope.launch {
                runCatching { application.container.demoSeeder.seed() }
                ready.value = true
            }
        }

        setContent {
            if (ready.value) {
                BaimiaoApp(application.container)
            } else {
                BaimiaoTheme {
                    LaunchGate()
                }
            }
        }
    }

    companion object {
        const val EXTRA_DEMO = "demo"
    }
}
