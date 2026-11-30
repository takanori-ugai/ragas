package ragas.metrics.collections

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import ragas.llms.BaseRagasLlm
import ragas.llms.LlmGeneration
import ragas.llms.LlmResult
import ragas.model.AiMessage
import ragas.model.HumanMessage
import ragas.model.MultiTurnSample
import ragas.model.SingleTurnSample
import ragas.model.ToolCall
import ragas.model.ToolMessage
import ragas.prompt.metrics.contextRelevanceJudge1Prompt
import ragas.prompt.metrics.contextRelevanceJudge2Prompt
import ragas.prompt.metrics.responseGroundednessJudge1Prompt
import ragas.prompt.metrics.responseGroundednessJudge2Prompt
import ragas.runtime.RunConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class AgentWorkflowLlmParityTest {
    @Test
    fun retrievalJudgesUseBothPythonTemplatesAndNormalizeRatings() =
        runBlocking {
            val sample = SingleTurnSample(userInput = "question", response = "assertion", retrievedContexts = listOf("context", "details"))
            val llm = ScriptedAgentWorkflowLlm(listOf("""{"rating":9}""", """{"rating":1}""", """{"rating":2}""", "invalid", "2"))
            val relevance = ContextRelevanceMetric(maxRetries = 2).also { it.llm = llm }
            assertEquals(0.75, relevance.singleTurnAscore(sample))
            assertEquals(contextRelevanceJudge1Prompt("question", "context\ndetails"), llm.prompts[0])
            assertEquals(contextRelevanceJudge2Prompt("question", "context\ndetails"), llm.prompts[2])
            val groundedness = ResponseGroundednessMetric(maxRetries = 1).also { it.llm = llm }
            assertEquals(1.0, groundedness.singleTurnAscore(sample))
            assertEquals(responseGroundednessJudge1Prompt("assertion", "context\ndetails"), llm.prompts[3])
            assertEquals(responseGroundednessJudge2Prompt("assertion", "context\ndetails"), llm.prompts[4])
        }

    @Test
    fun criteriaAndSqlJudgesUseTheModelVerdict() =
        runBlocking {
            val sample = SingleTurnSample(response = "generated", reference = "expected", referenceContexts = listOf("table schema"))
            val llm =
                ScriptedAgentWorkflowLlm(
                    listOf(
                        """{"reason":"ok","verdict":1}""",
                        """{"reason":"partial","score":3}""",
                        """{"equivalence":true}""",
                        """{"response_query_explaination":"first query","reference_query_explaination":"second query","equivalence":false}""",
                        """{"entities":["A","A","B"]}""",
                        """{"entities":["A"]}""",
                    ),
                )
            assertEquals(1, AspectCritic("aspect", "is correct", llm).singleTurnAscore(sample))
            val conversation = MultiTurnSample(userInput = listOf(HumanMessage("hello")), reference = "greeting")
            assertEquals(3, SimpleCriteriaScore("quality", "grade the greeting", llm).multiTurnAscore(conversation))
            assertTrue("greeting" in llm.prompts.last())
            assertEquals(0.0, LlmSqlEquivalenceMetric(llm).singleTurnAscore(sample))
            assertTrue("table schema" in llm.prompts.last())
            val recall = ContextEntityRecallMetric().also { it.llm = llm }
            val entityScore = recall.singleTurnAscore(sample.copy(retrievedContexts = listOf("source"))) as Double
            assertEquals(1.0 / (3 + 1e-8), entityScore)
        }

    @Test
    fun goalAccuracyWithReferenceUsesLlmInferenceAndComparison() =
        runBlocking {
            val llm =
                ScriptedAgentWorkflowLlm(
                    responses =
                        listOf(
                            """{"user_goal":"Book a table at Golden Dragon for 8pm.","end_state":"A table was booked at Golden Dragon for 8pm."}""",
                            // Keep string verdict to verify readIntLike accepts numeric strings.
                            """{"reason":"The booking request was completed.","verdict":"1"}""",
                        ),
                )
            val metric = AgentGoalAccuracyWithReferenceMetric(maxRetries = 1).apply { this.llm = llm }
            metric.init(RunConfig(seed = 101))

            val score = metric.multiTurnAscore(successfulBookingSample()) as Double

            assertEquals(1.0, score)
            assertEquals(2, llm.prompts.size)
            assertTrue(llm.prompts[0].contains("identify the user_goal"))
            assertTrue(llm.prompts[1].contains("desired_outcome"))
            assertEquals(101, llm.runConfig.seed)
        }

    @Test
    fun goalAccuracyWithoutReferenceUsesLlmInferredGoal() =
        runBlocking {
            val llm =
                ScriptedAgentWorkflowLlm(
                    responses =
                        listOf(
                            """{"user_goal":"Find flights and hotels for Tokyo.","end_state":"Only flights were found and hotel search failed."}""",
                            """{"reason":"The final state does not satisfy the full goal.","verdict":0}""",
                        ),
                )
            val metric = AgentGoalAccuracyWithoutReferenceMetric(maxRetries = 1).apply { this.llm = llm }

            val score = metric.multiTurnAscore(partialTravelPlanningSample()) as Double

            assertEquals(0.0, score)
            assertEquals(2, llm.prompts.size)
        }

    @Test
    fun malformedLlmOutputFallsBackToHeuristicPath() =
        runBlocking {
            val llm = ScriptedAgentWorkflowLlm(responses = listOf("not json"))
            val metric = AgentGoalAccuracyWithReferenceMetric(maxRetries = 1).apply { this.llm = llm }

            val score = metric.multiTurnAscore(successfulBookingSample()) as Double

            assertEquals(1.0, score)
            assertEquals(1, llm.prompts.size)
        }

    @Test
    fun workflowCompletionUsesLlmCompletionScoreWhenAvailable() =
        runBlocking {
            val llm =
                ScriptedAgentWorkflowLlm(
                    responses =
                        listOf(
                            """{"completion_score":0.74,"reason":"Substantial progress with one missing step."}""",
                        ),
                )
            val metric = AgentWorkflowCompletionMetric(maxRetries = 1).apply { this.llm = llm }

            val score = metric.multiTurnAscore(partialTravelPlanningSample()) as Double

            assertEquals(0.74, score, absoluteTolerance = 1e-9)
            assertEquals(1, llm.prompts.size)
            assertTrue(llm.prompts[0].contains("completion_score"))
        }

    @Test
    fun workflowCompletionFallsBackWhenLlmOutputMalformed() =
        runBlocking {
            val llm = ScriptedAgentWorkflowLlm(responses = listOf("""{"reason":"missing score"}"""))
            val metric = AgentWorkflowCompletionMetric(maxRetries = 1).apply { this.llm = llm }

            val score = metric.multiTurnAscore(partialTravelPlanningSample()) as Double

            assertEquals(0.14, score, absoluteTolerance = 1e-9)
            assertEquals(1, llm.prompts.size)
        }

    @Test
    fun workflowCompletionRetriesMalformedPayloadThenUsesValidScore() =
        runBlocking {
            val llm =
                ScriptedAgentWorkflowLlm(
                    responses =
                        listOf(
                            "not json",
                            """{"completion_score":"0.81","reason":"Workflow is mostly complete."}""",
                        ),
                )
            val metric = AgentWorkflowCompletionMetric(maxRetries = 2).apply { this.llm = llm }

            val score = metric.multiTurnAscore(partialTravelPlanningSample()) as Double

            assertEquals(0.81, score, absoluteTolerance = 1e-9)
            assertEquals(2, llm.prompts.size)
        }

    @Test
    fun workflowCompletionPropagatesCancellationException() {
        runBlocking {
            val llm = ScriptedAgentWorkflowLlm(responses = listOf(CancellationException("cancelled")))
            val metric = AgentWorkflowCompletionMetric(maxRetries = 2).apply { this.llm = llm }

            assertFailsWith<CancellationException> { metric.multiTurnAscore(partialTravelPlanningSample()) }
        }
    }

    private fun successfulBookingSample(): MultiTurnSample =
        MultiTurnSample(
            userInput =
                listOf(
                    HumanMessage("Book a table at Golden Dragon for 8pm."),
                    AiMessage(
                        content = "I will place the booking now.",
                        toolCalls = listOf(ToolCall(name = "restaurant_book")),
                    ),
                    ToolMessage("Reservation confirmed at Golden Dragon for 8pm."),
                    AiMessage("Your table at Golden Dragon is booked for 8pm."),
                ),
            reference = "A table is booked at Golden Dragon for 8pm.",
        )

    private fun partialTravelPlanningSample(): MultiTurnSample =
        MultiTurnSample(
            userInput =
                listOf(
                    HumanMessage("Find flights and hotels for Tokyo next weekend."),
                    AiMessage(
                        content = "I will gather both.",
                        toolCalls =
                            listOf(
                                ToolCall(name = "search_flights"),
                                ToolCall(name = "search_hotels"),
                            ),
                    ),
                    ToolMessage("Found multiple flights to Tokyo."),
                    AiMessage("Flights found, but hotel provider returned an error."),
                ),
        )
}

internal class ScriptedAgentWorkflowLlm(
    private val responses: List<Any>,
) : BaseRagasLlm {
    override var runConfig: RunConfig = RunConfig()
    val prompts: MutableList<String> = mutableListOf()
    private var index: Int = 0

    override suspend fun generateText(
        prompt: String,
        n: Int,
        temperature: Double?,
        stop: List<String>?,
    ): LlmResult {
        prompts += prompt
        val text =
            responses.getOrNull(index)
                ?: throw IllegalStateException(
                    "ScriptedAgentWorkflowLlm responses exhausted at index=$index (configured=${responses.size})",
                )
        index += 1
        return when (text) {
            is Throwable -> throw text
            is String -> LlmResult(generations = listOf(LlmGeneration(text)))
            else -> LlmResult(generations = listOf(LlmGeneration(text.toString())))
        }
    }
}
