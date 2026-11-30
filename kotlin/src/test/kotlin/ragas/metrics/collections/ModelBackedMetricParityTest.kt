package ragas.metrics.collections

import kotlinx.coroutines.runBlocking
import ragas.evaluation.aevaluate
import ragas.llms.BaseRagasLlm
import ragas.llms.LlmGeneration
import ragas.llms.LlmResult
import ragas.llms.MultiModalRagasLlm
import ragas.metrics.defaults.FaithfulnessWithHhemMetric
import ragas.metrics.defaults.HhemClassifier
import ragas.model.EvaluationDataset
import ragas.model.HumanMessage
import ragas.model.MultiTurnSample
import ragas.model.SingleTurnSample
import ragas.prompt.PromptContentPart
import ragas.runtime.RunConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModelBackedMetricParityTest {
    @Test
    fun rubricJudgesAcceptSingleAndMultiTurnSamples() =
        runBlocking {
            val llm = ScriptedAgentWorkflowLlm(List(4) { """{"feedback":"reason","score":4}""" })
            val rubrics = mapOf("score4_description" to "accurate")
            val single = SingleTurnSample(response = "answer", retrievedContexts = listOf("context"), rubrics = rubrics)
            val multi = MultiTurnSample(listOf(HumanMessage("question")), reference = "expected", rubrics = rubrics)
            val domain = RubricsScore(rubrics = rubrics, llm = llm)
            assertEquals(4, domain.singleTurnAscore(single))
            assertEquals(4, domain.multiTurnAscore(multi))
            assertTrue(llm.prompts.all { "score4_description" in it })
            val instance = InstanceRubrics(llm = llm)
            assertEquals(4, instance.singleTurnAscore(single))
            assertTrue("answer using context: context" in llm.prompts.last())
            assertEquals(4, instance.multiTurnAscore(multi))
            assertTrue("expected" in llm.prompts.last())
            assertFailsWith<IllegalArgumentException> { instance.multiTurnAscore(multi.copy(reference = null)) }
            Unit
        }

    @Test
    fun hhemUsesRoundedPredictionsAndPreservesBatchOrder() =
        runBlocking {
            val llm = ScriptedAgentWorkflowLlm(listOf("""{"statements":["a","b","c"]}""", """{"statements":[]}"""))
            val batches = mutableListOf<List<String>>()
            val predictions = mapOf("a" to 0.5, "b" to 0.9, "c" to 0.1)
            val classifier =
                HhemClassifier { premise, statements ->
                    assertEquals("one\ntwo", premise)
                    batches.add(statements)
                    statements.map(predictions::getValue)
                }
            val metric = FaithfulnessWithHhemMetric(classifier, batchSize = 2, llm = llm)
            val sample = SingleTurnSample(userInput = "question", response = "answer", retrievedContexts = listOf("one", "two"))
            assertEquals(1.0 / 3, metric.singleTurnAscore(sample))
            assertTrue(metric.singleTurnAscore(sample).isNaN())
            assertEquals(listOf(listOf("a", "b"), listOf("c")), batches)
        }

    @Test
    fun multimodalJudgesReceiveTheImageAndDetermineTheScore() =
        runBlocking {
            val image =
                "data:image/png;base64," +
                    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg=="
            val sample = SingleTurnSample(userInput = "question", response = "answer", retrievedContexts = listOf(image))
            val textModel = ScriptedAgentWorkflowLlm(emptyList())
            assertFailsWith<IllegalArgumentException> {
                MultiModalFaithfulnessMetric().also { it.llm = textModel }.singleTurnAscore(sample)
            }
            assertFailsWith<IllegalArgumentException> {
                aevaluate(
                    EvaluationDataset(listOf(sample)),
                    metrics = listOf(MultiModalRelevanceMetric()),
                    llm = textModel,
                    tokenUsageParser = { _, _ -> null },
                    runConfig = RunConfig(maxRetries = 1),
                    raiseExceptions = true,
                )
            }
            assertTrue(textModel.prompts.isEmpty())
            val model =
                object : BaseRagasLlm by ScriptedAgentWorkflowLlm(emptyList()), MultiModalRagasLlm {
                    override suspend fun generateContent(
                        content: List<PromptContentPart>,
                        n: Int,
                        temperature: Double?,
                        stop: List<String>?,
                    ): LlmResult {
                        assertEquals(image, content.filterIsInstance<PromptContentPart.ImageDataUri>().single().dataUri)
                        val result =
                            if (content.contains(
                                    PromptContentPart.Text("Question: question"),
                                )
                            ) {
                                """{"relevance":true}"""
                            } else {
                                """{"faithful":false}"""
                            }
                        return LlmResult(listOf(LlmGeneration(result)))
                    }
                }
            assertEquals(0.0, MultiModalFaithfulnessMetric().also { it.llm = model }.singleTurnAscore(sample))
            assertEquals(1.0, MultiModalRelevanceMetric().also { it.llm = model }.singleTurnAscore(sample))
        }
}
