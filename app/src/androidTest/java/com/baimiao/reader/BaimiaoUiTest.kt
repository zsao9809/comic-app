package com.baimiao.reader

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import com.baimiao.reader.core.model.ReadingDirection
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
        waitForTag("manga_demo-yamatsuki")

        composeRule.onNodeWithTag("manga_demo-yamatsuki", useUnmergedTree = true).performClick()
        waitForTag("details_screen")
        composeRule.onNodeWithTag("details_screen", useUnmergedTree = true).assertIsDisplayed()
        waitForTag("details_read")
        composeRule.waitUntil(20_000) {
            val node = composeRule.onNodeWithTag("details_read", useUnmergedTree = true)
                .fetchSemanticsNode()
            !node.config.contains(SemanticsProperties.Disabled)
        }

        composeRule.onNodeWithTag("details_read", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForTag("reader_screen")
        waitForTag("reader_pages")
        composeRule.onNodeWithTag("reader_screen", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("reader_pages", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun homeSearchSwitchesToExploreTabAndBottomBarKeepsWorking() {
        runBlocking { application.container.demoSeeder.seed() }
        composeRule.setContent { BaimiaoApp(application.container) }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("home_search", useUnmergedTree = true).performClick()
        waitForTag("explore_screen")

        composeRule.onNodeWithTag("tab_library", useUnmergedTree = true).performClick()
        waitForTag("library_screen")
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("tab_explore", useUnmergedTree = true).performClick()
        waitForTag("explore_screen")
        composeRule.onNodeWithTag("explore_screen", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("tab_home", useUnmergedTree = true).performClick()
        waitForTag("home_screen")
        composeRule.onNodeWithTag("home_screen", useUnmergedTree = true).assertIsDisplayed()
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
        waitForTag("manga_demo-yamatsuki")
        composeRule.onNodeWithTag("filter_button", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun profileOpensSettingsAndReaderSettings() {
        runBlocking { application.container.demoSeeder.seed() }
        composeRule.setContent { BaimiaoApp(application.container) }

        waitForTag("home_screen")
        composeRule.onNodeWithTag("tab_profile", useUnmergedTree = true).performClick()
        waitForTag("profile_screen")
        composeRule.onNodeWithTag("profile_settings", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForTag("settings_screen")
        composeRule.onNodeWithTag("settings_screen", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("主题").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("返回").performClick()
        waitForTag("profile_screen")
        composeRule.onNodeWithTag("profile_about", useUnmergedTree = true)
            .performScrollTo()
            .performClick()
        waitForTag("about_screen")
        composeRule.onNodeWithTag("about_privacy", useUnmergedTree = true).performClick()
        waitForTag("privacy_screen")
        composeRule.onNodeWithText("留在本机").assertIsDisplayed()
    }

    @Test
    fun onboardingAdvancesAndShowsReadingSetup() {
        composeRule.setContent {
            BaimiaoTheme {
                OnboardingScreen(
                    initialThemeMode = ThemeMode.SYSTEM,
                    initialReaderMode = ReaderMode.VERTICAL,
                    initialDirection = ReadingDirection.LEFT_TO_RIGHT,
                    onThemeSelected = {},
                    onReaderModeSelected = {},
                    onDirectionSelected = {},
                    onFinish = {},
                )
            }
        }

        composeRule.onNodeWithTag("onboarding_screen", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("翻到下一页").performClick()
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("把阅读", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(
            composeRule.onAllNodesWithText("把阅读", substring = true)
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
        waitForTag("manga_demo-yamatsuki")
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).performTouchInput {
            swipeUp()
        }
        composeRule.onNodeWithTag("library_screen", useUnmergedTree = true).assertIsDisplayed()
    }
}
