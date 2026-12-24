package com.example.ai

import android.graphics.Bitmap
import com.example.model.AiProviderType
import com.example.model.AppSettings
import com.example.model.PairedAiProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** The whole path from a picture to a checked answer, against a local server that behaves like the real ones. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AiConnectionTest {
    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<String, JSONObject>>()

    /** Reply for a path and body; null means 404. */
    private var reply: (path: String, body: JSONObject) -> MockResponse? = { _, _ -> null }
    private val picture = Bitmap.createBitmap(40, 20, Bitmap.Config.ARGB_8888)

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = runCatching { JSONObject(request.body.readUtf8()) }.getOrDefault(JSONObject())
                val path = request.path.orEmpty()
                requests += path to body
                return reply(path, body) ?: MockResponse().setResponseCode(404).setBody("""{"error":{"message":"not found"}}""")
            }
        }
        server.start()
        AiEndpoints.useTestServer(server.url("/").toString())
    }

    @After
    fun stop() {
        AiEndpoints.useTestServer(null)
        // A reply that was still being held back makes this complain
        runCatching { server.shutdown() }
    }

    private fun gemini(text: String) = MockResponse().setBody(
        JSONObject().put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP").put("content", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", text)))))).toString(),
    )
    private fun solution(readAs: String, answer: String) = JSONObject().put("read_as", readAs).put("answer_text", answer).toString()
    private fun problem(code: Int, message: String) = MockResponse().setResponseCode(code).setBody(JSONObject().put("error", JSONObject().put("message", message)).toString())

    private fun key(provider: AiProviderType, id: String = provider.name) = PairedAiProvider(id, provider, "key-$id")
    private fun settings(vararg keys: PairedAiProvider, change: (AppSettings) -> AppSettings = { it }) =
        change(AppSettings(activeProviderId = keys.firstOrNull()?.id.orEmpty(), pairedProviders = keys.toList()))
    private fun solve(settings: AppSettings, careful: Boolean = false) = runBlocking { HybridMathSolver().solve(picture, settings, careful) }
    private fun modelsAsked() = requests.map { it.first.substringAfterLast("/models/").substringBefore(':') }

    @Test
    fun `a correct answer is ticked off by the phone`() {
        reply = { _, _ -> gemini(solution("7*8", "56")) }
        val result = solve(settings(key(AiProviderType.GOOGLE_GEMINI))) as MathSolveResult.Success
        assertEquals("56", result.answerText)
        assertTrue(result.checkedOnDevice)
        val (path, body) = requests.single()
        assertTrue(path, path.startsWith("/generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"))
        assertFalse("the key belongs in a header, never in the address", path.contains("key-"))
        assertTrue(body.toString().contains("inlineData"))
    }

    @Test
    fun `a wrong answer is corrected by the phone`() {
        reply = { _, _ -> gemini("```json\n" + solution("12*7", "82") + "\n```") }
        val result = solve(settings(key(AiProviderType.GOOGLE_GEMINI))) as MathSolveResult.Success
        assertEquals("84", result.answerText)
        assertTrue(result.checkedOnDevice)
    }

    @Test
    fun `a model that refuses an option is asked again without it`() {
        reply = { _, body -> if (body.has("generationConfig")) problem(400, "Unknown name thinkingConfig") else gemini(solution("7*8", "56")) }
        assertEquals("56", (solve(settings(key(AiProviderType.GOOGLE_GEMINI))) as MathSolveResult.Success).answerText)
    }

    @Test
    fun `another model takes over from one that has run out`() {
        reply = { path, _ -> if (path.contains("flash-lite")) problem(429, "Quota exceeded") else gemini(solution("7*8", "56")) }
        assertEquals("56", (solve(settings(key(AiProviderType.GOOGLE_GEMINI))) as MathSolveResult.Success).answerText)
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"), modelsAsked().distinct())
    }

    @Test
    fun `another key takes over, but never one that costs money unasked`() {
        reply = { path, _ ->
            when {
                path.contains("googleapis") -> problem(401, "bad key")
                path.contains("groq") -> MockResponse().setBody("""{"choices":[{"message":{"content":${JSONObject.quote(solution("7*8", "56"))}}}]}""")
                else -> error("asked $path")
            }
        }
        val free = settings(key(AiProviderType.GOOGLE_GEMINI), key(AiProviderType.OPENAI), key(AiProviderType.GROQ))
        assertEquals("56", (solve(free) as MathSolveResult.Success).answerText)
        assertTrue(requests.none { it.first.contains("openai.com") })
    }

    @Test
    fun `problems are explained in plain words`() {
        for ((code, words) in listOf(401 to "did not accept this key", 402 to "no credit", 429 to "limiting how often", 500 to "busy", 404 to "no longer offers")) {
            reply = { _, _ -> problem(code, "raw provider text") }
            val result = solve(settings(key(AiProviderType.GOOGLE_GEMINI)) { it.copy(autoFailoverEnabled = false) }) as MathSolveResult.Error
            assertTrue("$code: ${result.message}", result.message.contains(words))
        }
        assertTrue((solve(settings()) as MathSolveResult.Error).message.contains("Add an AI key"))
    }

    @Test
    fun `the name of a theorem is answered with its proof`() {
        reply = { _, body ->
            if (body.toString().contains("student's notebook")) gemini("**Statement:** If f is continuous on [a, b], then ...\n\n**Proof:** Let c be ... ∎")
            else gemini(JSONObject().put("needs_note", true).put("read_as", "Rolle's theorem =").put("answer_text", "").toString())
        }
        val result = solve(settings(key(AiProviderType.GOOGLE_GEMINI))) as MathSolveResult.Explanation
        assertEquals("Rolle's theorem", result.question)
        assertEquals("Statement:\nIf f is continuous on [a, b], then ...\n\nProof:\nLet c be ... ∎", result.text)
        assertEquals("the stronger model writes proofs", listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen"), modelsAsked())
        val (_, second) = requests.last()
        assertTrue(second.toString().contains("Rolle's theorem"))
        assertFalse("the picture isn't needed twice", second.toString().contains("inlineData"))
        assertFalse("a proof is text, not JSON", second.toString().contains("application/json"))
    }

    @Test
    fun `short facts are answered on the line, long ones below it`() {
        fun parsed(answer: String, note: Boolean = false) =
            MathSolverContract.parseSolutionJson(JSONObject().put("read_as", "capital of France =").put("answer_text", answer).put("needs_note", note).toString())
        assertEquals("Paris", (parsed("Paris") as MathSolveResult.Success).answerText)
        assertEquals(MathSolveResult.Question("capital of France"), parsed("", note = true))
        val long = "Paris has been the capital of France, with short breaks, since the tenth century, when Hugh Capet made it the seat of his kingdom."
        assertEquals(long, (parsed(long) as MathSolveResult.Explanation).text)
    }

    @Test
    fun `solutions come in many shapes`() {
        fun parsed(text: String) = MathSolverContract.parseSolutionJson(text)
        assertEquals("5/6", (parsed("Let me think {x}. ${solution("", "\\frac{5}{6}")} Done.") as MathSolveResult.Success).answerText)
        assertEquals("84", (parsed("84") as MathSolveResult.Success).answerText)
        assertEquals(MathSolveResult.Definition, parsed("""{"is_definition": true}"""))
        val matrix = parsed("""{"is_matrix":true,"matrix_rows":[["1","2"],["3"]],"answer_text":""}""") as MathSolveResult.Success
        assertEquals(listOf(listOf("1", "2"), listOf("3", "")), matrix.matrixRows)
        assertTrue(parsed("""{"answer_text":"","error":"Too blurry"}""") is MathSolveResult.Error)
        assertTrue(parsed("") is MathSolveResult.Error)
    }

    @Test
    fun `every provider gets the request it expects`() {
        fun sent(provider: AiProviderType, model: String) =
            AiRequests.build(AiCall(provider, "secret", model, "be brief", listOf(AiMessage(true, "hi", "AAAA"))), plain = false)
        val anthropic = sent(AiProviderType.ANTHROPIC, "claude-haiku-5-5")
        assertEquals("secret", anthropic.header("x-api-key"))
        assertEquals("secret", sent(AiProviderType.GOOGLE_GEMINI, "gemini-3.5-flash-lite").header("x-goog-api-key"))
        assertEquals("Bearer secret", sent(AiProviderType.GROQ, "qwen/qwen3.8-27b").header("Authorization"))
        assertNull(anthropic.url.queryParameter("key"))
        for (provider in AiProviderType.entries) assertTrue(sent(provider, provider.defaultFastModel).url.toString().startsWith(server.url("/").toString()))
    }

    @Test
    fun `pairing a key finds the models that can read pictures`() {
        reply = { path, _ ->
            when {
                path.contains("/models?") -> MockResponse().setBody(
                    """{"models":[{"name":"models/gemini-3.5-flash-lite"},{"name":"models/gemini-4-hydrogen"},{"name":"models/gemini-embedding-2"},{"name":"models/gemini-3.1-flash-image"}]}""",
                )
                path.contains("hydrogen") -> problem(429, "limit: 0")
                else -> gemini("56")
            }
        }
        val result = runBlocking { HybridMathSolver().autoDetectAndPairKey("AIzaSyExample0123456789", null) } as AutoPairResult.Success
        assertEquals(AiProviderType.GOOGLE_GEMINI, result.provider)
        assertEquals("gemini-3.5-flash-lite", result.fastModelId)
        assertFalse("a model with no free allowance is left out", "gemini-4-hydrogen" in result.availableModels)
        assertTrue(result.availableModels.none { it.contains("embedding") || it.contains("image") })
    }

    @Test
    fun `copied keys are cleaned up`() {
        assertEquals("AIzaSyA1", AiProviderDetector.sanitizeApiKey(" GEMINI_API_KEY=\"AIzaSyA1\"\n"))
        assertEquals("sk-abc", AiProviderDetector.sanitizeApiKey("Authorization: Bearer sk-abc"))
        assertEquals(AiProviderType.OPENROUTER, AiProviderDetector.detectFromPrefix("sk-or-v1-123456"))
        assertEquals(AiProviderType.ANTHROPIC, AiProviderDetector.detectFromPrefix("sk-ant-123456"))
        assertNull(AiProviderDetector.detectFromPrefix("hello"))
    }

    @Test
    fun `stopping stops the request itself`() = runBlocking {
        reply = { _, _ -> gemini("late").setBodyDelay(20, TimeUnit.SECONDS) }
        val job = async(kotlinx.coroutines.Dispatchers.IO) { HybridMathSolver().solve(picture, settings(key(AiProviderType.GOOGLE_GEMINI)), false) }
        while (requests.isEmpty()) delay(20)
        val started = System.nanoTime()
        job.cancel()
        runCatching { job.await() }
        assertTrue("cancelling must not wait for the reply", System.nanoTime() - started < 3_000_000_000L)
    }

    // --- The assistant ---

    @Test
    fun `research reads the steps format and keeps its sources`() {
        val state = StudioParsing.interaction(
            """{"id":"v1_x","status":"completed","steps":[{"type":"thought","summary":[{"type":"text","text":"**Looking**"}]},
               {"type":"model_output","content":[{"type":"text","text":"The answer.","annotations":[{"type":"url_citation","url":"https://example.org/a","title":"A"},{"url":"https://example.org/a"}]}]}]}""",
        )!!
        assertTrue(state.isFinished)
        assertEquals("The answer.", state.text)
        assertEquals(listOf("https://example.org/a"), state.sources.map { it.url })
        assertEquals(listOf("Looking"), state.progress)
    }

    @Test
    fun `drawings survive odd replies`() {
        val drawing = VectorDiagramRenderer.renderFromAiText(
            """Here you go: {"title":"T","caption":"A circle","shapes":[{"type":"circle","cx":600,"cy":450,"r":200,"stroke":"#2563EB"},{"type":"mystery"},{"type":"text","x":600,"y":450,"text":"r = 2"}]}""", "circle",
        )
        assertEquals("A circle", drawing!!.caption)
        assertNull(VectorDiagramRenderer.renderFromAiText("I can't draw that.", "circle"))
    }
}
