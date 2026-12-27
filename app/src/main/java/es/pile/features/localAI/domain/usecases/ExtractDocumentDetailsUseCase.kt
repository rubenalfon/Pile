package es.pile.features.localAI.domain.usecases

import es.pile.core.domain.models.StringDetail
import es.pile.core.domain.models.ocr.DocumentOcrData
import es.pile.core.domain.providers.DeviceLocaleProvider
import es.pile.core.domain.repositories.DocumentModelRepository
import es.pile.core.domain.repositories.LlmModelRepository
import es.pile.features.localAI.domain.engine.LlmEngineProvider
import es.pile.features.localAI.domain.engine.LlmInputTooLongException
import io.github.aakira.napier.Napier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.util.Locale
import java.util.UUID

/**
 * Use case responsible for orchestrating the local extraction of information (details and note)
 * from a document's OCR text using a Large Language Model.
 */
class ExtractDocumentDetailsUseCase(
    private val ioDispatcher: CoroutineDispatcher,
    private val documentModelRepository: DocumentModelRepository,
    private val llmModelRepository: LlmModelRepository,
    private val llmEngineProvider: LlmEngineProvider,
    private val deviceLocaleProvider: DeviceLocaleProvider,
) {
    /**
     * Executes the extraction process for the specified [documentId].
     * It looks up the selected LLM, initializes the engine, extracts concise essential details
     * and any critical extra note from the OCR text in the user's configured language, and updates
     * the document record.
     *
     * @param documentId The unique identifier of the document to process.
     * @return A [Result] indicating success or failure of the extraction.
     */
    suspend operator fun invoke(documentId: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val document = documentModelRepository.getDocumentModelById(documentId).firstOrNull()
                ?: throw NoSuchElementException("Document with ID $documentId not found")

            val ocrText = document.ocrText
            if (ocrText.isBlank()) {
                return@withContext Result.success(Unit)
            }

            val extractedText = try {
                val ocrData = Json.decodeFromString<DocumentOcrData>(ocrText)
                ocrData.images.joinToString("\n") { it.text }
            } catch (_: Exception) {
                ocrText
            }

            if (extractedText.isBlank()) return@withContext Result.success(Unit)

            val selectedModelId = llmModelRepository.activeModelId.firstOrNull()
                ?: return@withContext Result.success(Unit)

            val modelPath = llmModelRepository.getModelFilePath(selectedModelId)
                ?: return@withContext Result.success(Unit)

            val userLocale = resolveUserLocale()
            val userLanguage = formatLanguageForPrompt(userLocale)
            val response = try {
                llmEngineProvider.initialize(modelPath)
                generateWithContextBudget(extractedText, userLanguage)
            } finally {
                withContext(NonCancellable) {
                    llmEngineProvider.release()
                }
            }

            val (detailsSection, noteSection) = splitSections(response)
            val extractedDetails = parseDetails(detailsSection, userLocale)
            val extractedNote = cleanNote(noteSection)

            if (extractedDetails.isNotEmpty()) {
                val newDetails = document.documentDetails + extractedDetails.map { (key, value) ->
                    StringDetail(id = UUID.randomUUID().toString(), name = key, value = value)
                }
                documentModelRepository.updateDetails(documentId, newDetails)
            }

            if (extractedNote.isNotBlank()) {
                val newNote = if (document.documentNote.isBlank()) {
                    extractedNote
                } else {
                    document.documentNote + "\n\n---\n\n" + extractedNote
                }
                documentModelRepository.updateNote(documentId, newNote)
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Napier.e("Error extracting document details for document $documentId", e)
            Result.failure(e)
        }
    }

    private suspend fun generateWithContextBudget(
        extractedText: String,
        userLanguage: String,
    ): String {
        val normalizedText = normalizeOcrText(extractedText)
        val systemInstruction = buildSystemInstruction(userLanguage)
        var maxChars = MAX_DOCUMENT_CHARS

        for (attempt in 0..MAX_TRUNCATION_RETRIES) {
            val truncatedText = truncateDocumentText(normalizedText, maxChars)
            try {
                return llmEngineProvider.generateResponse(
                    prompt = buildPrompt(truncatedText, userLanguage),
                    systemInstruction = systemInstruction
                )
            } catch (e: LlmInputTooLongException) {
                if (attempt == MAX_TRUNCATION_RETRIES || truncatedText.length <= MIN_DOCUMENT_CHARS) {
                    throw e
                }
                maxChars = (truncatedText.length / 2).coerceAtLeast(MIN_DOCUMENT_CHARS)
                Napier.w("Document prompt exceeded model token limit; retrying with $maxChars chars")
            }
        }

        throw LlmInputTooLongException("Document prompt exceeded model token limit")
    }

    private fun normalizeOcrText(text: String): String {
        return text
            .replace("\r\n", "\n")
            .replace(HORIZONTAL_WHITESPACE_REGEX, " ")
            .replace(EXCESS_NEWLINES_REGEX, "\n\n")
            .trim()
    }

    private fun truncateDocumentText(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text

        val availableChars = (maxChars - TRUNCATION_MARKER.length).coerceAtLeast(0)
        val headChars = (availableChars * HEAD_TRUNCATION_RATIO).toInt()
        val tailChars = availableChars - headChars

        val head = text.substring(0, headChars).trimEnd()
        val tail = text.substring(text.length - tailChars).trimStart()
        return "$head$TRUNCATION_MARKER$tail"
    }

    private fun resolveUserLocale(): Locale {
        val languageCode = deviceLocaleProvider.getLanguageCodes()
            .firstOrNull { it.isNotBlank() }
            ?: return Locale.ENGLISH
        return Locale.forLanguageTag(languageCode)
    }

    private fun formatLanguageForPrompt(locale: Locale): String {
        val languageCode = locale.language.ifBlank { return DEFAULT_LANGUAGE }
        val englishName = locale.getDisplayLanguage(Locale.ENGLISH)
            .takeIf { it.isNotBlank() && !it.equals(languageCode, ignoreCase = true) }
        val nativeName = locale.getDisplayLanguage(locale)
            .takeIf { it.isNotBlank() && !it.equals(languageCode, ignoreCase = true) }

        return when {
            (englishName != null) && (nativeName != null) && !englishName.equals(nativeName, ignoreCase = true) ->
                "$englishName ($nativeName)"
            englishName != null -> englishName
            nativeName != null -> nativeName
            else -> languageCode
        }
    }

    private fun buildSystemInstruction(language: String): String {
        return "You are a minimalist document data extractor. " +
            "You extract only the few most essential facts from a document and stay extremely concise. " +
            "Always write all detail keys, values, and notes in $language, regardless of the document's language. " +
            "Never use Markdown, camelCase, or trailing periods in detail values. " +
            "Keep the exact section headers \"DETAILS:\" and \"NOTE:\" in English without translating them."
    }

    private fun buildPrompt(text: String, language: String): String {
        return """
            Extract ONLY the essential information from the document below. Respond strictly in $language.

            Rules for DETAILS:
            - Include only the core facts (maximum $MAX_DETAILS items; fewer is better).
            - Focus on essentials such as: who (person, company, or provider), when (date/time), where (place/location), amount/total, or reference/booking code—only if present and genuinely important.
            - Ignore minor or secondary details such as recommendations, visit tips, policies, descriptions, number of people/guests, disclaimers, or filler text.
            - Keys must be 1 to 2 natural words separated by spaces in $language (NEVER camelCase, PascalCase, or snake_case).
            - Values must be very short (a few words only, NEVER full sentences) and must NOT end with a period.
            - Do NOT use Markdown formatting (no **, *, -, or bullet points).
            - Omit any field not clearly present (never write N/A or unknown).

            Rules for NOTE:
            - Reserve NOTE strictly for one important thing that does NOT fit in DETAILS (for example: a critical requirement, deadline, cancellation rule, or warning).
            - Keep it as short as possible (1 brief sentence at most).
            - Do NOT summarize what the document is and do NOT repeat anything from DETAILS.
            - If there is no important extra information, write exactly: NONE

            Keep the headers "DETAILS:" and "NOTE:" exact in English. Use this exact format:
            DETAILS:
            <Key 1 in $language>: <Short value>
            <Key 2 in $language>: <Short value>
            NOTE: <Critical extra note in $language, or NONE>

            Document Text:
            <document>
            $text
            </document>
        """.trimIndent()
    }

    private fun splitSections(response: String): Pair<String, String> {
        val detailsMatch = DETAILS_HEADER_REGEX.find(response)
        val noteMatch = NOTE_HEADER_REGEX.find(response)

        return when {
            detailsMatch != null && noteMatch != null -> {
                if (detailsMatch.range.first < noteMatch.range.first) {
                    val details = response.substring(detailsMatch.range.last + 1, noteMatch.range.first)
                    val note = response.substring(noteMatch.range.last + 1)
                    details to note
                } else {
                    val note = response.substring(noteMatch.range.last + 1, detailsMatch.range.first)
                    val details = response.substring(detailsMatch.range.last + 1)
                    details to note
                }
            }
            detailsMatch != null -> response.substring(detailsMatch.range.last + 1) to ""
            noteMatch != null -> "" to response.substring(noteMatch.range.last + 1)
            else -> "" to response
        }
    }

    private fun parseDetails(detailsSection: String, locale: Locale): Map<String, String> {
        val details = linkedMapOf<String, String>()
        val seenNormalizedKeys = mutableSetOf<String>()

        for (line in detailsSection.lines()) {
            if (details.size >= MAX_DETAILS) break
            if (!line.contains(":")) continue

            val key = cleanDetailKey(line.substringBefore(":"), locale)
            val value = cleanDetailValue(line.substringAfter(":"))
            val normalizedKey = key.lowercase(locale)

            if (key.isNotBlank() && value.isNotBlank() && seenNormalizedKeys.add(normalizedKey)) {
                details[key] = value
            }
        }
        return details
    }

    private fun cleanDetailKey(rawKey: String, locale: Locale): String {
        val stripped = rawKey
            .trim()
            .replace(LEADING_LIST_MARKER_REGEX, "")
            .replace("**", "")
            .replace("__", "")
            .trim('*', '`', '"', '\'', ' ')
            .replace('_', ' ')
            .replace(TRAILING_KEY_PUNCTUATION_REGEX, "")
            .trim()

        if (stripped.isBlank()) return ""

        val normalizedWords = stripped
            .split(WHITESPACE_REGEX)
            .filter { it.isNotBlank() }
            .flatMap { token -> splitCamelCaseToken(token, locale) }

        if (normalizedWords.isEmpty()) return ""

        return normalizedWords
            .joinToString(" ")
            .replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
            }
    }

    private fun splitCamelCaseToken(token: String, locale: Locale): List<String> {
        val split = token
            .replace(CAMEL_ACRONYM_TO_WORD_REGEX, " ")
            .replace(CAMEL_LOWER_TO_UPPER_REGEX, " ")
            .split(' ')
            .filter { it.isNotBlank() }

        if (split.size <= 1) return split

        return split.mapIndexed { index, part ->
            val isTitleCaseWord = part.length > 1 &&
                part[0].isUpperCase() &&
                part.drop(1).all { it.isLowerCase() }
            if (index > 0 && isTitleCaseWord) part.lowercase(locale) else part
        }
    }

    private fun cleanDetailValue(rawValue: String): String {
        val cleaned = rawValue
            .replace("**", "")
            .replace("__", "")
            .trim('`', ' ', '\t')
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .let { value ->
                if (value.endsWith(".") && !value.endsWith("..") && !ABBREVIATION_ENDING_REGEX.containsMatchIn(value)) {
                    value.dropLast(1).trimEnd()
                } else {
                    value
                }
            }

        return if (isEmptyPlaceholder(cleaned)) "" else cleaned
    }

    private fun cleanNote(rawNote: String): String {
        val cleaned = rawNote
            .replace("**", "")
            .replace("__", "")
            .trim()
            .replace(LEADING_LIST_MARKER_REGEX, "")
            .trim()

        val normalized = cleaned.trimEnd('.', ':', ' ').lowercase(Locale.ROOT)
        return if (cleaned.isBlank() || normalized in EMPTY_NOTE_PLACEHOLDERS) "" else cleaned
    }

    private fun isEmptyPlaceholder(value: String): Boolean {
        val normalized = value.trim().lowercase(Locale.ROOT)
        return normalized.isBlank() || normalized in EMPTY_VALUE_PLACEHOLDERS
    }

    private companion object {
        const val DEFAULT_LANGUAGE = "English"
        const val MAX_DETAILS = 5
        const val MAX_DOCUMENT_CHARS = 6_000
        const val MIN_DOCUMENT_CHARS = 1_000
        const val MAX_TRUNCATION_RETRIES = 3
        const val HEAD_TRUNCATION_RATIO = 0.7
        const val TRUNCATION_MARKER = "\n[...]\n"

        val HORIZONTAL_WHITESPACE_REGEX = Regex("""[ \t]{2,}""")
        val EXCESS_NEWLINES_REGEX = Regex("""\n{3,}""")
        val NOTE_HEADER_REGEX = Regex("""(?im)^[ \t]*\*{0,2}NOTE\*{0,2}:\*{0,2}[ \t]*""")
        val DETAILS_HEADER_REGEX = Regex("""(?im)^[ \t]*\*{0,2}DETAILS\*{0,2}:\*{0,2}[ \t]*""")
        val LEADING_LIST_MARKER_REGEX = Regex("""^(?:[\s\-•–—*]+|\d+[.)]\s*)+""")
        val TRAILING_KEY_PUNCTUATION_REGEX = Regex("""[.,;:]+$""")
        val WHITESPACE_REGEX = Regex("""\s+""")
        val CAMEL_LOWER_TO_UPPER_REGEX = Regex("""(?<=\p{Ll})(?=\p{Lu})""")
        val CAMEL_ACRONYM_TO_WORD_REGEX = Regex("""(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")
        val ABBREVIATION_ENDING_REGEX = Regex("""(?:\p{L}\.){2,}$""")

        val EMPTY_VALUE_PLACEHOLDERS = setOf(
            "-", "—", "–", "none", "n/a", "na", "null", "unknown",
            "ninguno", "ninguna", "no especificado", "no disponible", "desconocido", "sin datos",
        )

        val EMPTY_NOTE_PLACEHOLDERS = setOf(
            "-", "—", "–", "none", "n/a", "na", "null",
            "ninguna", "ninguno", "nada", "sin nota", "sin notas", "no aplica", "no hay notas",
            "aucune", "keine", "nessuna", "nenhuma",
        )
    }
}
