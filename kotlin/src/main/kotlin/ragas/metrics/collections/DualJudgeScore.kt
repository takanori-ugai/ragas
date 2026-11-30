package ragas.metrics.collections

import kotlinx.coroutines.CancellationException
import ragas.llms.BaseRagasLlm
import ragas.metrics.defaults.LlmJsonSupport

/** Normalizes two independent ratings, using the available judge when one fails. */
internal suspend fun dualJudgeScore(
    llm: BaseRagasLlm,
    firstPrompt: String,
    secondPrompt: String,
    ratings: IntProgression,
    maxRetries: Int,
    allowPlainRating: Boolean = false,
): Double {
    suspend fun rating(prompt: String): Double? {
        repeat(maxRetries.coerceAtLeast(1)) {
            try {
                val raw =
                    llm
                        .generateText(prompt = prompt)
                        .generations
                        .firstOrNull()
                        ?.text
                        .orEmpty()
                val parsed = LlmJsonSupport.parseFirstJsonObject(raw)?.let { LlmJsonSupport.readIntLike(it, "rating") }
                val value = parsed ?: if (allowPlainRating) raw.trim().toIntOrNull() else null
                if (value != null && value in ratings) return value.toDouble() / ratings.last
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Retry failed generations independently for each judge.
            }
        }
        return null
    }
    return listOfNotNull(rating(firstPrompt), rating(secondPrompt)).average()
}
