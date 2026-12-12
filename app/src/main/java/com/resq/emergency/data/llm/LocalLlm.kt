package com.resq.emergency.data.llm

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

fun interface PieceSink { fun onPiece(bytes: ByteArray): Boolean }

object LlamaNative {
    external fun load(path: String, threads: Int): Long
    external fun generate(handle: Long, prompt: ByteArray, maxTokens: Int, sink: PieceSink): Int
    external fun free(handle: Long)
}

enum class ModelStatus(val label: String) {
    LOADING("Loading model"), READY("Model ready"), GENERATING("Generating response"), UNAVAILABLE("Model unavailable")
}

private const val MODEL = "qwen2.5-0.5b-instruct-q4_k_m.gguf"

/** One per process. All native calls run on a single thread. */
object LocalLlm : ComponentCallbacks2 {
    val status = MutableStateFlow(ModelStatus.LOADING)
    var error: String? = null
        private set
    @OptIn(ExperimentalCoroutinesApi::class)
    private val thread = Dispatchers.IO.limitedParallelism(1)
    private var handle = 0L
    private var registered = false

    suspend fun load(context: Context) = withContext(thread) {
        if (handle != 0L) return@withContext
        status.value = ModelStatus.LOADING
        try {
            val app = context.applicationContext
            val memory = ActivityManager.MemoryInfo()
            app.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
            check(memory.availMem > 800_000_000L) { "Not enough free memory for the AI model." }
            System.loadLibrary("resqllm")
            val file = File(app.noBackupFilesDir, MODEL)
            val size = app.assets.openFd("models/$MODEL").use { it.length }
            if (file.length() != size) {
                check(app.noBackupFilesDir.usableSpace > size + 100_000_000L) { "Not enough storage to unpack the AI model." }
                val part = File(file.path + ".part")
                app.assets.open("models/$MODEL").use { input -> part.outputStream().use { input.copyTo(it, 1 shl 20) } }
                check(part.length() == size && part.renameTo(file)) { "The AI model could not be unpacked." }
            }
            handle = LlamaNative.load(file.path, (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4))
            check(handle != 0L) { "The AI model could not be loaded." }
            if (!registered) { app.registerComponentCallbacks(this@LocalLlm); registered = true }
            error = null
            status.value = ModelStatus.READY
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) { // includes UnsatisfiedLinkError on unsupported devices
            error = e.message ?: "This device cannot run the AI model."
            status.value = ModelStatus.UNAVAILABLE
        }
    }

    /** Returns false if the prompt does not fit. Cancelling the caller stops generation. */
    suspend fun generate(prompt: String, onText: (String) -> Unit): Boolean = withContext(thread) {
        check(handle != 0L) { "Model unavailable" }
        val job = coroutineContext.job
        val out = ByteArrayOutputStream()
        status.value = ModelStatus.GENERATING
        try {
            val result = LlamaNative.generate(handle, prompt.toByteArray(), 140, PieceSink {
                if (it.isNotEmpty()) { out.write(it); onText(out.toString("UTF-8").trimEnd('\uFFFD')) }
                job.isActive
            })
            ensureActive()
            check(result != -1) { "The model failed while generating." }
            result != -2
        } finally {
            status.value = ModelStatus.READY
        }
    }

    @OptIn(DelicateCoroutinesApi::class)
    override fun onTrimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) GlobalScope.launch(thread) {
            if (handle != 0L) { LlamaNative.free(handle); handle = 0L; status.value = ModelStatus.LOADING }
        }
    }
    override fun onConfigurationChanged(newConfig: Configuration) = Unit
    @Deprecated("Deprecated in Java")
    override fun onLowMemory() = onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
}
