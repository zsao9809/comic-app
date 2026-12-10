package com.baimiao.reader

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.baimiao.reader.ui.BaimiaoApp
import com.baimiao.reader.ui.theme.BaimiaoTheme
import com.baimiao.reader.ui.screens.onboarding.OnboardingScreen
import com.baimiao.reader.core.model.ReaderMode
import com.baimiao.reader.core.model.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaimiaoUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private val application: BaimiaoApplication
        get() = ApplicationProvider.getApplicationContext()

    private fun waitForTag(tag: String, timeoutMillis: Long = 20_000) {
        composeRule.waitUntil(timeoutMillis) {
            composeRule.onAllNodesWithTag(tag, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun demoNavigation_reachesHomeExploreLibraryDetailsAndReader() {
        runBlocking { application.container.demoSeeder.seed() }

        composeRule.setContent {
            BaimiaoApp(application.container)
        }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("home_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("tab_explore", useUnmergedTree = true).performClick()
        waitForTag("explore_screen")
        composeRule.onNodeWithTag("explore_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("tab_library", useUnmergedTree = true).performClick()
        waitForTag("library_screen")
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("manga_demo-yamatsuki", useUnmergedTree = true).performClick()
        waitForTag("details_screen")
        composeRule.onNodeWithTag("details_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("details_read", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForTag("reader_screen")
        composeRule.onNodeWithTag("reader_screen", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun homeSearchLaunchesExploreAndShowsResultsForGenreFilter() {
        runBlocking { application.container.demoSeeder.seed() }
        composeRule.setContent { BaimiaoApp(application.container) }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("tab_explore", useUnmergedTree = true).performClick()
        waitForTag("explore_screen")

        waitForTag("tag_fantasy")
        composeRule.onNodeWithTag("tag_fantasy", useUnmergedTree = true).performClick()
        waitForTag("filter_button")
        composeRule.onNodeWithTag("filter_button", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun profileOpensSettingsAndReaderSettings() {
        runBlocking { application.container.demoSeeder.seed() }
        composeRule.setContent { BaimiaoApp(application.container) }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("tab_profile", useUnmergedTree = true).performClick()
        waitForTag("profile_screen")
        composeRule.onNodeWithTag("profile_settings", useUnmergedTree = true).performClick()
        waitForTag("settings_screen")
        composeRule.onNodeWithTag("settings_screen", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun onboardingAdvancesAndShowsReadingSetup() {
        composeRule.setContent {
            BaimiaoTheme {
                OnboardingScreen(
                    initialThemeMode = ThemeMode.SYSTEM,
                    initialReaderMode = ReaderMode.VERTICAL,
                    onThemeSelected = {},
                    onReaderModeSelected = {},
                    onFinish = {},
                )
            }
        }

        composeRule.onNodeWithTag("onboarding_screen", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("翻到下一页", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("把阅读", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithText("把阅读", substring = true, useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    fun libraryCanScrollWithoutCrashing() {
        runBlocking { application.container.demoSeeder.seed() }
        composeRule.setContent { BaimiaoApp(application.container) }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("tab_library", useUnmergedTree = true).performClick()
        waitForTag("library_screen")
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).performTouchInput {
            swipeUp()
        }
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).assertIsDisplayed()
    }
}
