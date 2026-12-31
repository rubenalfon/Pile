package es.pile.features.settings.ui.manageModels

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import es.pile.R
import es.pile.core.ui.theme.PileTheme
import es.pile.features.settings.ui.localAI.SettingsLocalAIState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsManageModelsScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ui03_emptyStateHidesDeleteAllActionAndShowsEmptyMessage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val emptyText = context.getString(R.string.no_downloaded_language_models)
        val deleteAllCd = context.getString(R.string.delete_all_models)

        composeRule.setContent {
            PileTheme {
                SettingsManageModelsContent(
                    state = SettingsLocalAIState(),
                    onEvent = {}
                )
            }
        }

        composeRule.onNodeWithText(emptyText).assertIsDisplayed()
        composeRule.onNodeWithContentDescription(deleteAllCd).assertDoesNotExist()
    }
}
