package com.robanik.bonsaichat.engine

import android.content.Context
import com.robanik.bonsaichat.data.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Запускает и останавливает llama-server (PrismML fork) как дочерний процесс.
 *
 * Бинарник и библиотеки лежат в nativeLibraryDir (из APK):
 *   libllama-server.so             — лаунчер llama-server
 *   libllama-server-impl.so, libllama-common.so, libmtmd.so, libllama.so,
 *   libggml.so, libggml-base.so, libggml-cpu-android_armv8.2_*.so и др.
 */
class ServerManager(private val context: Context) {

    data class Status(
        val running: Boolean = false,
        val loading: Boolean = false,
        val error: String? = null,
        val modelId: String? = null,
        val logTail: String = "",
        val signature: String = "",
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val port = 8090
    val baseUrl = "http://127.0.0.1:$port"

    private val http = OkHttpClient.Builder()
        .connectTimeout(1, TimeUnit.SECONDS)
        .readTimeout(2, TimeUnit.SECONDS)
        .build()

    private val nativeDir = File(context.applicationInfo.nativeLibraryDir)
    private val logsDir = File(context.filesDir, "logs").apply { mkdirs() }

    @Volatile
    private var process: Process? = null
    @Volatile
    private var logBuffer = StringBuilder()
    private val logLock = Any()

    val hasVulkanLib: Boolean
        get() = File(nativeDir, "libggml-vulkan.so").exists()

    fun signature(modelId: String, cfg: EngineConfig): String =
        "$modelId|${cfg.copy(useVulkan = cfg.useVulkan && hasVulkanLib)}".hashCode().toString()

    fun currentLogTail(maxChars: Int = 4000): String = synchronized(logLock) {
        val s = logBuffer.toString()
        if (s.length <= maxChars) s else s.substring(s.length - maxChars)
    }

    /** Запуск с автоматическим fallback: если MTP не поддержан сборкой — пробуем без него. */
    suspend fun start(modelId: String, modelFile: File, cfg: EngineConfig): Result<Unit> =
        withContext(Dispatchers.IO) {
            stopInternal()
            val effective = cfg.copy(useVulkan = cfg.useVulkan && hasVulkanLib)
            val first = startOnce(modelId, modelFile, effective)
            if (first.isSuccess) return@withContext Result.success(Unit)

            if (effective.mtp) {
                // MTP-флаги не приняты движком — запускаем без спекулятивного декодирования.
                val log = currentLogTail()
                if (log.contains("draft-mtp", true) || log.contains("spec-type", true) ||
                    log.contains("unknown argument", true) || log.contains("invalid argument", true) ||
                    log.contains("not supported", true)
                ) {
                    val second = startOnce(modelId, modelFile, effective.copy(mtp = false))
                    if (second.isSuccess) return@withContext Result.success(Unit)
                    return@withContext second
                }
            }
            first
        }

    private suspend fun startOnce(modelId: String, modelFile: File, cfg: EngineConfig): Result<Unit> {
        val bin = File(nativeDir, "libllama-server.so")
        if (!bin.exists()) {
            val msg = "Движок не найден: ${bin.absolutePath}"
            _status.value = Status(error = msg, logTail = currentLogTail())
            return Result.failure(IllegalStateException(msg))
        }
        runCatching { bin.setExecutable(true) }

        synchronized(logLock) { logBuffer = StringBuilder() }
        val stamp = System.currentTimeMillis()
        val logFile = File(logsDir, "server-$stamp.log")
        val args = buildArgs(modelFile, cfg)
        val cmd = listOf(bin.absolutePath) + args

        _status.value = Status(
            running = false,
            loading = true,
            modelId = modelId,
            logTail = "",
            signature = signature(modelId, cfg),
        )

        val pb = ProcessBuilder(cmd)
        pb.directory(context.filesDir)
        pb.redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = nativeDir.absolutePath
        pb.environment()["GGML_BACKEND_PATH"] = nativeDir.absolutePath
        pb.environment()["HOME"] = context.filesDir.absolutePath
        pb.environment()["TMPDIR"] = context.cacheDir.absolutePath

        val p = try {
            pb.start()
        } catch (t: Throwable) {
            val msg = "Не удалось запустить llama-server: ${t.message}"
            _status.value = Status(error = msg, modelId = modelId, logTail = currentLogTail())
            return Result.failure(t)
        }
        process = p

        // Читаем stdout/stderr в буфер и файл, чтобы не блокировать процесс и видеть ошибки.
        val reader = Thread {
            try {
                logFile.outputStream().bufferedWriter().use { out ->
                    p.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { line ->
                            synchronized(logLock) {
                                if (logBuffer.length > 64_000) logBuffer.delete(0, 16_000)
                                logBuffer.append(line).append('\n')
                            }
                            runCatching { out.write(line); out.newLine(); out.flush() }
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }.apply { isDaemon = true; name = "llama-server-log"; start() }

        // Ждём готовности /health (до 4 минут: 27B на телефоне грузится долго).
        val deadline = System.currentTimeMillis() + 240_000
        var lastHealth = ""
        while (System.currentTimeMillis() < deadline) {
            if (!p.isAlive) {
                reader.join(500)
                val tail = currentLogTail()
                val msg = "llama-server завершился (код ${runCatching { p.exitValue() }.getOrDefault(-1)}).\n$tail"
                _status.value = Status(
                    running = false, loading = false, error = msg, modelId = modelId,
                    logTail = tail, signature = signature(modelId, cfg)
                )
                return Result.failure(IllegalStateException(msg))
            }
            val ok = checkHealth()
            when {
                ok.first -> {
                    val tail = currentLogTail()
                    _status.value = Status(
                        running = true, loading = false, error = null, modelId = modelId,
                        logTail = tail, signature = signature(modelId, cfg)
                    )
                    return Result.success(Unit)
                }
                ok.second.isNotBlank() -> lastHealth = ok.second
            }
            Thread.sleep(350)
        }
        stopInternal()
        val msg = "Модель не загрузилась за 4 минуты. $lastHealth\n${currentLogTail()}"
        _status.value = Status(loading = false, error = msg, modelId = modelId, logTail = currentLogTail())
        return Result.failure(IllegalStateException(msg))
    }

    private fun checkHealth(): Pair<Boolean, String> {
        return try {
            val req = Request.Builder().url("$baseUrl/health").get().build()
            http.newCall(req).execute().use { resp ->
                if (resp.code == 200) true to "" else false to "HTTP ${resp.code}: ${resp.body?.string()?.take(200) ?: ""}"
            }
        } catch (t: Throwable) {
            false to (t.message ?: "")
        }
    }

    /** Аргументы llama-server. Вынесены отдельно, чтобы их можно было проверить и повторить в скриптах. */
    fun buildArgs(modelFile: File, cfg: EngineConfig): List<String> {
        val a = mutableListOf<String>()
        a += listOf("-m", modelFile.absolutePath)
        a += listOf("--alias", "bonsai")
        a += listOf("--host", "127.0.0.1", "--port", port.toString())
        a += listOf("-c", cfg.ctx.toString())
        a += listOf("-t", cfg.threads.toString(), "-tb", cfg.threadsBatch.toString())
        a += listOf("-b", cfg.batch.toString(), "-ub", cfg.ubatch.toString())
        a += listOf("-fa", if (cfg.flashAttn) "on" else "off")
        a += listOf("-np", "1")
        a += listOf("--jinja")
        a += listOf("--cache-reuse", cfg.cacheReuse.toString())
        if (cfg.noWarmup) a += listOf("--no-warmup")
        a += listOf("--poll", cfg.poll.coerceIn(0, 100).toString())
        if (cfg.prio != 0) a += listOf("--prio", cfg.prio.toString())
        if (cfg.cpuMask.isNotBlank()) {
            a += listOf("-C", cfg.cpuMask.trim(), "--cpu-strict", if (cfg.cpuStrict) "1" else "0")
        }
        if (!cfg.mmap) a += listOf("--no-mmap")
        if (cfg.kvTypeK != "f16") a += listOf("--cache-type-k", cfg.kvTypeK)
        if (cfg.kvTypeV != "f16") a += listOf("--cache-type-v", cfg.kvTypeV)

        if (cfg.useVulkan && hasVulkanLib) {
            a += listOf("-ngl", cfg.gpuLayers.coerceAtLeast(1).toString())
        } else {
            a += listOf("-ngl", "0")
        }

        if (cfg.mtp) {
            a += listOf(
                "--spec-type", "draft-mtp",
                "--spec-draft-n-max", cfg.specNMax.toString(),
                "--spec-draft-n-min", cfg.specNMin.toString(),
                "--spec-draft-p-min", cfg.specPMin.toString(),
            )
        }
        return a
    }

    fun stop() {
        stopInternal()
        if (_status.value.running || _status.value.loading) {
            _status.value = _status.value.copy(running = false, loading = false, modelId = null)
        }
    }

    private fun stopInternal() {
        val p = process
        process = null
        if (p != null) {
            runCatching {
                p.destroy()
                if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
            }
        }
    }
}
