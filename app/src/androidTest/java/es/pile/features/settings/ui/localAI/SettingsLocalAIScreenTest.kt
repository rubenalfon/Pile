package es.pile.features.settings.ui.localAI

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import es.pile.core.domain.models.DownloadState
import es.pile.core.domain.models.llm.LlmModel
import es.pile.core.domain.models.llm.LlmModelState
import es.pile.core.domain.models.ocr.OcrModelGroup
import es.pile.core.domain.models.ocr.OcrModelGroupState
import es.pile.core.ui.theme.PileTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsLocalAIScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun ui01_whenAiDisabled_modelRowsAreDisabled() {
        val ocrGroup = OcrModelGroup(id = "latin", languageCodes = listOf("en"), sizeInMb = 11f)
        val llmModel = LlmModel(
            id = "qwen3-0.6b",
            name = "Qwen3 0.6B",
            sizeInMb = 686f,
            downloadUrl = "https://example.com/qwen",
            isRecommended = true
        )

        composeRule.setContent {
            PileTheme {
                SettingsLocalAIContent(
                    state = SettingsLocalAIState(
                        isAIEnabled = false,
                        ocrModelGroupsState = listOf(
                            OcrModelGroupState(ocrGroup, isDownloaded = false, isSelected = false)
                        ),
                        llmModelsState = listOf(
                            LlmModelState(llmModel, isDownloaded = false, isSelected = false)
                        ),
                        recommendedLanguageCodes = listOf("en")
                    ),
                    onEvent = {}
                )
            }
        }

        composeRule.onNodeWithText("Qwen3 0.6B").assertIsDisplayed()
        composeRule.onNodeWithText("Qwen3 0.6B").assertIsNotEnabled()
    }

    @Test
    fun ui02_downloadingModelDisplaysModelName() {
        val llmModel = LlmModel(
            id = "qwen3-0.6b",
            name = "Qwen3 0.6B",
            sizeInMb = 686f,
            downloadUrl = "https://example.com/qwen",
            isRecommended = true
        )

        composeRule.setContent {
            PileTheme {
                SettingsLocalAIContent(
                    state = SettingsLocalAIState(
                        isAIEnabled = true,
                        llmModelsState = listOf(
                            LlmModelState(
                                model = llmModel,
                                isDownloaded = false,
                                isSelected = false,
                                downloadState = DownloadState.Downloading(0.5f)
                            )
                        )
                    ),
                    onEvent = {}
                )
            }
        }

        composeRule.onNodeWithText("Qwen3 0.6B").assertIsDisplayed()
    }
}
