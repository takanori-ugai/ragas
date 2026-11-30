package ragas.prompt.metrics

import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.ConcurrentHashMap

private val templates = ConcurrentHashMap<String, String>()
private val slot = Regex("""\{\{([a-z_]+)}}""")

private fun render(
    name: String,
    vararg fields: Pair<String, String>,
): String {
    val template =
        templates.computeIfAbsent(name) {
            val stream = checkNotNull(MetricPromptResources::class.java.getResourceAsStream("/ragas/prompt/metrics/$name.txt"))
            stream.bufferedReader(Charsets.UTF_8).use { it.readText().removeSuffix("\n") }
        }
    val values = fields.toMap()
    return slot.replace(template) { values.getValue(it.groupValues[1]) }
}

private object MetricPromptResources

// Match json.dumps' ASCII escaping, including surrogate pairs for supplementary code points.
private fun jsonString(value: String): String =
    buildString {
        for (ch in JsonPrimitive(value).toString()) {
            if (ch.code >= 127) append("\\u" + ch.code.toString(16).padStart(4, '0')) else append(ch)
        }
    }

private fun jsonList(values: List<String>): String =
    if (values.isEmpty()) "[]" else values.joinToString(",\n        ", "[\n        ", "\n    ]", transform = ::jsonString)

fun answerAccuracyJudge1Prompt(
    query: String,
    userAnswer: String,
    referenceAnswer: String,
): String =
    render(
        "answer_accuracy_judge1",
        "query" to jsonString(query),
        "user_answer" to jsonString(userAnswer),
        "reference_answer" to jsonString(referenceAnswer),
    )

fun answerAccuracyJudge2Prompt(
    query: String,
    userAnswer: String,
    referenceAnswer: String,
): String =
    render(
        "answer_accuracy_judge2",
        "query" to jsonString(query),
        "user_answer" to jsonString(userAnswer),
        "reference_answer" to jsonString(referenceAnswer),
    )

fun correctnessClassifierPrompt(
    question: String,
    answerStatements: List<String>,
    groundTruthStatements: List<String>,
): String =
    render(
        "correctness_classifier",
        "question" to jsonString(question),
        "answer_statements" to jsonList(answerStatements),
        "ground_truth_statements" to jsonList(groundTruthStatements),
    )

fun answerRelevancyPrompt(response: String): String = render("answer_relevancy", "response" to jsonString(response))

fun statementGeneratorPrompt(
    question: String,
    answer: String,
): String = render("statement_generator", "question" to jsonString(question), "answer" to jsonString(answer))

fun nliStatementPrompt(
    context: String,
    statements: List<String>,
): String = render("nli_statement", "context" to jsonString(context), "statements" to jsonList(statements))

fun extractEntitiesPrompt(text: String): String = render("extract_entities", "text" to jsonString(text))

fun contextRecallPrompt(
    question: String,
    context: String,
    answer: String,
): String = render("context_recall", "question" to jsonString(question), "context" to jsonString(context), "answer" to jsonString(answer))

fun contextRelevanceJudge1Prompt(
    query: String,
    context: String,
): String = render("context_relevance_judge1", "query" to jsonString(query), "context" to jsonString(context))

fun contextRelevanceJudge2Prompt(
    query: String,
    context: String,
): String = render("context_relevance_judge2", "query" to jsonString(query), "context" to jsonString(context))

fun claimDecompositionPrompt(
    response: String,
    atomicity: String = "low",
    coverage: String = "low",
): String {
    val variant =
        when {
            atomicity == "low" && coverage == "low" -> "low_low"
            atomicity == "low" && coverage == "high" -> "low_high"
            atomicity == "high" && coverage == "low" -> "high_low"
            else -> "high_high"
        }
    return render("claim_decomposition_$variant", "response" to jsonString(response))
}

fun noiseNliStatementPrompt(
    context: String,
    statements: List<String>,
): String = render("noise_nli_statement", "context" to jsonString(context), "statements" to jsonList(statements))

fun responseGroundednessJudge1Prompt(
    response: String,
    context: String,
): String = render("response_groundedness_judge1", "response" to response, "context" to context)

fun responseGroundednessJudge2Prompt(
    response: String,
    context: String,
): String = render("response_groundedness_judge2", "response" to response, "context" to context)

fun extractKeyphrasesPrompt(text: String): String = render("extract_keyphrases", "text" to jsonString(text))

fun generateQuestionsPrompt(
    text: String,
    keyphrases: List<String>,
): String = render("generate_questions", "text" to jsonString(text), "keyphrases" to jsonList(keyphrases))

fun generateAnswersPrompt(
    summary: String,
    questions: List<String>,
): String = render("generate_answers", "summary" to jsonString(summary), "questions" to jsonList(questions))
