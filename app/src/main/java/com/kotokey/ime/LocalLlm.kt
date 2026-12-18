package com.kotokey.ime

import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.MessageCallback
import com.google.ai.edge.litertlm.SamplerConfig
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The downloadable natural-translation model, run with Google's LiteRT-LM runtime.
 *
 * Unlike Gemini Nano (AICore), this runs inside KotoKey itself, so Android does not block it while
 * the keyboard is in the background. It only ever runs in KotoKey's separate ":llm" process
 * ([LlmService]), so a crash or out-of-memory kill there cannot take the keyboard down.
 */
object LocalLlm {
    private var engine: Engine? = null
    private var loadedPath: String? = null
    private var backend = ""

    /** Load the model (GPU first, then CPU). Returns "GPU" or "CPU". */
    @JvmStatic
    @Synchronized
    fun load(path: String, cacheDir: String?): String {
        if (engine != null && loadedPath == path) return backend
        close()
        var last: Throwable? = null
        for (gpu in listOf(true, false)) {
            try {
                val e = Engine(
                    EngineConfig(
                        modelPath = path,
                        backend = if (gpu) Backend.GPU() else Backend.CPU(),
                        maxNumTokens = 2048,
                        cacheDir = cacheDir,
                    )
                )
                e.initialize()
                engine = e
                loadedPath = path
                backend = if (gpu) "GPU" else "CPU"
                return backend
            } catch (t: Throwable) {
                last = t
            }
        }
        throw RuntimeException("Could not load the model: " + (last?.message ?: "unknown error"), last)
    }

    /** One prompt → one answer, with no memory of earlier requests. Greedy decoding. */
    @JvmStatic
    @Synchronized
    fun generate(prompt: String): String {
        val e = engine ?: throw IllegalStateException("The model is not loaded")
        val conversation = e.createConversation(
            ConversationConfig(samplerConfig = SamplerConfig(topK = 1, topP = 1.0, temperature = 0.1))
        )
        try {
            val answer = StringBuilder()
            var failure: Throwable? = null
            val done = CountDownLatch(1)
            conversation.sendMessageAsync(
                Contents.of(listOf<Content>(Content.Text(prompt))),
                object : MessageCallback {
                    override fun onMessage(message: Message) { answer.append(message.toString()) }
                    override fun onDone() { done.countDown() }
                    override fun onError(throwable: Throwable) { failure = throwable; done.countDown() }
                },
            )
            if (!done.await(90, TimeUnit.SECONDS)) throw RuntimeException("The model took too long")
            failure?.let { throw it }
            return answer.toString()
        } finally {
            try { conversation.close() } catch (_: Throwable) {}
        }
    }

    @JvmStatic
    @Synchronized
    fun loaded(): Boolean = engine != null

    @JvmStatic
    @Synchronized
    fun close() {
        try { engine?.close() } catch (_: Throwable) {}
        engine = null
        loadedPath = null
    }
}
