package ragas.metrics.defaults

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import ragas.llms.BaseRagasLlm
import ragas.metrics.BaseMetric
import ragas.metrics.MetricOutputType
import ragas.metrics.MetricType
import ragas.metrics.MetricWithLlm
import ragas.metrics.SingleTurnMetric
import ragas.metrics.clamp01
import ragas.metrics.tokenSet
import ragas.model.SingleTurnSample
import ragas.prompt.metrics.nliStatementPrompt
import ragas.prompt.metrics.statementGeneratorPrompt
import ragas.runtime.RunConfig

/**
 * Implements [FaithfulnessMetric].
 *
 * @property allowHeuristicFallback Whether heuristic fallback is allowed.
 */
class FaithfulnessMetric(
    private val allowHeuristicFallback: Boolean = false,
) : BaseMetric(
        name = "faithfulness",
        requiredColumns =
            mapOf(
                MetricType.SINGLE_TURN to
                    if (allowHeuristicFallback) {
                        setOf("response", "retrieved_contexts")
                    } else {
                        setOf("user_input", "response", "retrieved_contexts")
                    },
            ),
        outputType = MetricOutputType.CONTINUOUS,
    ),
    SingleTurnMetric,
    MetricWithLlm {
    override var llm: BaseRagasLlm? = null

    private val minSentenceCoveragePerContext = 0.5

    /**
     * Executes init.
     * @param runConfig Runtime configuration for model calls and execution behavior.
     */
    override suspend fun init(runConfig: RunConfig) {
        validateRequiredColumns()
        llm?.runConfig = runConfig
    }

    /**
     * Executes singleTurnAscore.
     * @param sample Evaluation sample to score.
     */
    override suspend fun singleTurnAscore(sample: SingleTurnSample): Any {
        val llmInstance = llm
        if (llmInstance != null) {
            return llmFaithfulnessScore(sample, llmInstance)
        }
        if (!allowHeuristicFallback) {
            throw IllegalStateException(
                "FaithfulnessMetric requires an LLM for parity semantics. " +
                    "Set llm on the metric or use FaithfulnessMetric(allowHeuristicFallback = true).",
            )
        }
        return fallbackFaithfulnessScore(sample)
    }

    private suspend fun llmFaithfulnessScore(
        sample: SingleTurnSample,
        llmInstance: BaseRagasLlm,
    ): Double {
        val userInput = sample.userInput.orEmpty().trim()
        val response = sample.response.orEmpty().trim()
        val contexts = sample.retrievedContexts.orEmpty().filter { it.isNotBlank() }
        require(userInput.isNotBlank()) { "user_input is missing. Please add user_input to the test sample." }
        require(response.isNotBlank()) { "response is missing. Please add response to the test sample." }
        require(contexts.isNotEmpty()) { "retrieved_contexts is missing. Please add retrieved_contexts to the test sample." }

        val statements = generateStatements(userInput, response, llmInstance)
        if (statements.isEmpty()) {
            return Double.NaN
        }

        val verdicts = generateVerdicts(statements, contexts.joinToString("\n"), llmInstance)
        if (verdicts.isEmpty()) {
            return Double.NaN
        }
        val normalizedVerdicts = verdicts.filter { verdict -> verdict == 0 || verdict == 1 }
        if (normalizedVerdicts.size != statements.size) {
            return Double.NaN
        }

        val faithfulCount = normalizedVerdicts.count { verdict -> verdict == 1 }
        return faithfulCount.toDouble() / normalizedVerdicts.size.toDouble()
    }

    private suspend fun generateStatements(
        question: String,
        response: String,
        llmInstance: BaseRagasLlm,
    ): List<String> {
        val prompt = statementGeneratorPrompt(question, response)
        val raw =
            llmInstance
                .generateText(prompt = prompt)
                .generations
                .firstOrNull()
                ?.text
                .orEmpty()
        val parsed = LlmJsonSupport.parseFirstJsonObject(raw) ?: return emptyList()
        return LlmJsonSupport.readStringArray(parsed, "statements")
    }

    private suspend fun generateVerdicts(
        statements: List<String>,
        context: String,
        llmInstance: BaseRagasLlm,
    ): List<Int> {
        val prompt = nliStatementPrompt(context, statements)
        val raw =
            llmInstance
                .generateText(prompt = prompt)
                .generations
                .firstOrNull()
                ?.text
                .orEmpty()
        val parsed = LlmJsonSupport.parseFirstJsonObject(raw) ?: return emptyList()
        val items = (parsed["statements"] as? JsonArray).orEmpty()
        return items.mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            LlmJsonSupport.readIntLike(obj, "verdict")
        }
    }

    private fun fallbackFaithfulnessScore(sample: SingleTurnSample): Double {
        val contexts = sample.retrievedContexts.orEmpty()
        val response = sample.response.orEmpty()
        if (contexts.isEmpty() || response.isBlank()) {
            return 0.0
        }

        val contextTokenSets = contexts.map { context -> tokenSet(context) }
        val responseSentences =
            response
                .split(Regex("[.!?]"))
                .map { sentence -> sentence.trim() }
                .filter { sentence -> sentence.isNotBlank() }

        if (responseSentences.isEmpty()) {
            return 0.0
        }

        val supported =
            responseSentences.count { sentence ->
                val sentenceTokens = tokenSet(sentence)
                sentenceTokens.isNotEmpty() &&
                    contextTokenSets.any { contextTokens ->
                        val overlap = sentenceTokens.intersect(contextTokens).size.toDouble()
                        val coverage = overlap / sentenceTokens.size.toDouble()
                        coverage >= minSentenceCoveragePerContext
                    }
            }

        return clamp01(supported.toDouble() / responseSentences.size.toDouble())
    }
}
