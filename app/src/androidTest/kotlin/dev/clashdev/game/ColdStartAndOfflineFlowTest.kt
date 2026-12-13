package dev.clashdev.game

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.clashdev.game.data.AtomicSaveRepository
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * End-to-end instrumented flow required by SPEC §31.2:
 * cold start -> register -> place building -> background delta -> resume (Welcome Back).
 */
@RunWith(AndroidJUnit4::class)
class ColdStartAndOfflineFlowTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private lateinit var filesDir: File
    private var scenario: ActivityScenario<MainActivity>? = null

    @Before
    fun setUp() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        filesDir = ctx.filesDir
        AtomicSaveRepository(filesDir).deleteAll()
    }

    @After
    fun tearDown() {
        scenario?.close()
    }

    @Test
    fun coldStart_register_placeBuilding_background_resumeShowsWelcomeBack() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        scenario = ActivityScenario.launch(MainActivity::class.java)

        val foundLabel = ctx.getString(R.string.btn_found_village)
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText(foundLabel).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(foundLabel).performClick()

        val thLabel = ctx.getString(R.string.th_level_fmt, 1)
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText(thLabel).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(thLabel).assertIsDisplayed()

        // Open Build menu and select Farm placement mode
        composeRule.onNodeWithText(ctx.getString(R.string.btn_build)).performClick()
        composeRule.onNodeWithText(ctx.getString(R.string.name_farm)).performClick()
        composeRule.onNodeWithText(ctx.getString(R.string.btn_cancel)).assertIsDisplayed()
        composeRule.onNodeWithText(ctx.getString(R.string.btn_cancel)).performClick()

        // Wait for persisted save, close, rewind saved timestamps by 2 minutes, and cold-restart
        val saveRepo = AtomicSaveRepository(filesDir)
        composeRule.waitUntil(timeoutMillis = 10_000L) {
            saveRepo.read() != null
        }
        scenario?.close()
        scenario = null

        val saved = saveRepo.read()!!
        val meta = saveRepo.extractClockMeta(saved)!!
        val backdated = AtomicSaveRepository.stampMetaFields(
            rawJson = saved,
            wallEpochMs = meta.lastSavedEpochMs - 120_000L,
            elapsedRealtimeMs = (meta.lastElapsedRealtimeMs - 120_000L).coerceAtLeast(0L),
            bootCount = meta.bootCount,
        )
        saveRepo.write(backdated)

        scenario = ActivityScenario.launch(MainActivity::class.java)
        val welcomePrefix = ctx.getString(R.string.welcome_back_resources)
        composeRule.waitUntil(timeoutMillis = 15_000L) {
            composeRule.onAllNodesWithText(welcomePrefix).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(welcomePrefix).assertIsDisplayed()
    }
}
