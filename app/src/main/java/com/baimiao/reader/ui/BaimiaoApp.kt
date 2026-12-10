package com.baimiao.reader.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.baimiao.reader.AppContainer
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ThemeMode
import com.baimiao.reader.ui.navigation.BaimiaoViewModelFactory
import com.baimiao.reader.ui.navigation.MainNavigation
import com.baimiao.reader.ui.screens.onboarding.OnboardingScreen
import com.baimiao.reader.ui.theme.BaimiaoTheme
import kotlinx.coroutines.launch

@Composable
fun BaimiaoApp(container: AppContainer) {
    val settings by container.settingsRepository.settings.collectAsStateWithLifecycle(
        initialValue = null,
    )
    val isOnline by container.networkMonitor.isOnline.collectAsStateWithLifecycle(
        initialValue = true,
    )
    val factory = remember(container) { BaimiaoViewModelFactory(container) }
    val scope = rememberCoroutineScope()
    val currentSettings = settings

    CompositionLocalProvider(LocalIsOnline provides isOnline) {
        Box(Modifier.fillMaxSize().semantics { testTagsAsResourceId = true }) {
            BaimiaoTheme(themeMode = currentSettings?.themeMode ?: ThemeMode.SYSTEM) {
            if (currentSettings == null) {
                LaunchGate()
                return@BaimiaoTheme
            }
            Crossfade(
                targetState = currentSettings.onboardingComplete,
                animationSpec = tween(360),
                label = "root-onboarding",
            ) { complete ->
                if (complete) {
                    MainNavigation(viewModelFactory = factory)
                } else {
                    OnboardingScreen(
                        initialThemeMode = currentSettings.themeMode,
                        initialReaderMode = currentSettings.reader.mode,
                        initialDirection = currentSettings.reader.direction,
                        onThemeSelected = { mode ->
                            scope.launch { container.settingsRepository.setThemeMode(mode) }
                        },
                        onReaderModeSelected = { mode ->
                            scope.launch { container.settingsRepository.setReaderMode(mode) }
                        },
                        onDirectionSelected = { direction ->
                            scope.launch { container.settingsRepository.setReadingDirection(direction) }
                        },
                        onFinish = {
                            scope.launch { container.settingsRepository.setOnboardingComplete(true) }
                        },
                    )
                }
                }
            }
        }
    }
}

@Composable
fun LaunchGate() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BaimiaoTheme.colors.paper),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "白描",
                style = MaterialTheme.typography.displayMedium,
                color = BaimiaoTheme.colors.ink,
            )
            Text(
                text = "故事，从一条线开始。",
                style = MaterialTheme.typography.bodySmall,
                color = BaimiaoTheme.colors.inkMuted,
            )
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .size(18.dp),
                color = BaimiaoTheme.colors.indigo,
                strokeWidth = 1.3.dp,
            )
        }
    }
}
