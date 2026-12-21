package com.robanik.bonsaichat.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.robanik.bonsaichat.data.AppSettings
import com.robanik.bonsaichat.data.EngineConfig
import com.robanik.bonsaichat.data.ModelCatalog
import com.robanik.bonsaichat.data.ModelInfo
import com.robanik.bonsaichat.data.SamplingConfig
import com.robanik.bonsaichat.data.SettingsStore
import com.robanik.bonsaichat.engine.ChatClient
import com.robanik.bonsaichat.engine.DeviceProfile
import com.robanik.bonsaichat.engine.DeviceTuner
import com.robanik.bonsaichat.engine.ServerManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

enum class Screen { Models, Chat, Settings }

data class ModelRow(
    val info: ModelInfo,
    val installed: Boolean,
    val file: File?,
    val localSize: Long,
    val imported: Boolean = false,
)

data class DownloadState(
    val active: Boolean = false,
    val progress: Float = 0f,
    val receivedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val error: String? = null,
)

data class ChatMessage(
    val id: Long,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val streaming: Boolean = false,
    val tg: Double? = null,
    val pp: Double? = null,
)

data class UiState(
    val screen: Screen = Screen.Models,
    val profile: DeviceProfile? = null,
    val settings: AppSettings = AppSettings(),
    val rows: List<ModelRow> = emptyList(),
    val downloads: Map<String, DownloadState> = emptyMap(),
    val server: ServerManager.Status = ServerManager.Status(),
    val messages: List<ChatMessage> = emptyList(),
    val generating: Boolean = false,
    val chatModelId: String? = null,
    val lastTimings: ChatClient.Timings? = null,
    val benchRunning: Boolean = false,
    val benchResult: String? = null,
    val message: String? = null,
)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val settingsStore = SettingsStore(app)
    private val server = ServerManager(app)
    private val chatClient = ChatClient(server.baseUrl)
    private val modelsDir = File(app.filesDir, "models").apply { mkdirs() }
    private val http = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var generationJob: Job? = null
    private var downloadJobs = mutableMapOf<String, Job>()
    private var msgSeq = 1L

    init {
        viewModelScope.launch {
            val profile = withContext(Dispatchers.IO) { DeviceTuner.detect(getApplication()) }
            val settings = settingsStore.load()
            _state.update { it.copy(profile = profile, settings = settings) }
            refreshModels()
            launch {
                server.status.collect { st -> _state.update { it.copy(server = st) } }
            }
        }
    }

    // ---------- Модели ----------

    fun refreshModels() {
        val files = modelsDir.listFiles { f -> f.isFile && f.name.endsWith(".gguf", true) }?.associateBy { it.name } ?: emptyMap()
        val catalogNames = ModelCatalog.all.map { it.fileName }.toSet()
        val rows = ModelCatalog.all.map { info ->
            val f = files[info.fileName]
            ModelRow(info, f != null, f, f?.length() ?: 0L)
        } + files.values.filter { it.name !in catalogNames }.map { f ->
            ModelRow(ModelCatalog.imported(f.name, f.length()), true, f, f.length(), imported = true)
        }
        _state.update { it.copy(rows = rows) }
    }

    fun download(info: ModelInfo) {
        val cur = _state.value.downloads[info.id]
        if (cur?.active == true) return
        val file = File(modelsDir, info.fileName)
        if (file.exists()) return
        val part = File(modelsDir, info.fileName + ".part")
        runCatching { part.delete() }
        _state.update {
            it.copy(downloads = it.downloads + (info.id to DownloadState(active = true, totalBytes = info.sizeBytes)))
        }
        val job = viewModelScope.launch(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(info.url).header("User-Agent", "BonsaiChat/1.0").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body ?: throw IllegalStateException("Пустой ответ")
                    val total = body.contentLength().takeIf { it > 0 } ?: info.sizeBytes
                    var received = 0L
                    var lastPct = -1
                    part.outputStream().use { out ->
                        body.byteStream().use { input ->
                            val buf = ByteArray(256 * 1024)
                            while (true) {
                                if (!coroutineContextActive()) throw IllegalStateException("Отменено")
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                received += n
                                val pct = ((received * 100) / total).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    _state.update { st ->
                                        st.copy(downloads = st.downloads + (info.id to DownloadState(
                                            active = true, progress = (received.toFloat() / total).coerceIn(0f, 1f),
                                            receivedBytes = received, totalBytes = total,
                                        )))
                                    }
                                }
                            }
                        }
                    }
                }
                if (part.length() < 1024 * 1024) throw IllegalStateException("Файл слишком маленький, скачивание сорвалось")
                if (!part.renameTo(file)) throw IllegalStateException("Не удалось переименовать файл")
                _state.update { st ->
                    st.copy(
                        downloads = st.downloads - info.id,
                        message = "Модель скачана: ${info.name}",
                    )
                }
                refreshModels()
            } catch (t: Throwable) {
                runCatching { part.delete() }
                _state.update { st ->
                    st.copy(
                        downloads = st.downloads + (info.id to DownloadState(active = false, error = t.message ?: "Ошибка")),
                        message = "Ошибка загрузки: ${t.message}",
                    )
                }
            }
        }
        downloadJobs[info.id] = job
    }

    private suspend fun coroutineContextActive(): Boolean =
        kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive ?: true

    fun cancelDownload(info: ModelInfo) {
        downloadJobs.remove(info.id)?.cancel()
        runCatching { File(modelsDir, info.fileName + ".part").delete() }
        _state.update { it.copy(downloads = it.downloads - info.id) }
    }

    fun deleteModel(info: ModelInfo) {
        val file = File(modelsDir, info.fileName)
        if (_state.value.server.modelId == info.id || _state.value.chatModelId == info.id) {
            stopServer()
            _state.update { it.copy(chatModelId = null, messages = emptyList(), generating = false) }
            generationJob?.cancel()
        }
        runCatching { file.delete() }
        runCatching { File(modelsDir, info.fileName + ".part").delete() }
        refreshModels()
        _state.update { it.copy(message = "Удалено: ${info.fileName}") }
    }

    fun importModel(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val resolver = getApplication<Application>().contentResolver
                var name = "imported.gguf"
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) c.getString(idx)?.let { name = it }
                    }
                }
                if (!name.endsWith(".gguf", true)) name += ".gguf"
                val safe = name.replace(Regex("[^A-Za-z0-9._\\-]"), "_")
                val dst = File(modelsDir, safe)
                resolver.openInputStream(uri)?.use { input ->
                    dst.outputStream().use { out -> input.copyTo(out, 512 * 1024) }
                } ?: throw IllegalStateException("Не удалось открыть файл")
                withContext(Dispatchers.Main) {
                    refreshModels()
                    _state.update { it.copy(message = "Импортировано: $safe") }
                }
            } catch (t: Throwable) {
                _state.update { it.copy(message = "Ошибка импорта: ${t.message}") }
            }
        }
    }

    // ---------- Настройки ----------

    fun updateEngine(cfg: EngineConfig, fromAuto: Boolean = false) {
        val newSettings = _state.value.settings.copy(engine = cfg, autoTune = if (fromAuto) true else false)
        setSettings(newSettings)
        // Менялись параметры движка — старый процесс больше не подходит.
        stopServer()
    }

    fun updateSampling(s: SamplingConfig) {
        setSettings(_state.value.settings.copy(sampling = s))
    }

    fun setAutoTune(enabled: Boolean) {
        val st = _state.value
        if (enabled) {
            val info = activeModelInfo(st)
            val profile = st.profile
            if (info != null && profile != null) {
                val cfg = DeviceTuner.autoConfig(profile, info.sizeGb, info.hasMtp)
                setSettings(st.settings.copy(autoTune = true, engine = cfg))
                stopServer()
                _state.update { it.copy(message = "Авто-подбор включён") }
            } else {
                setSettings(st.settings.copy(autoTune = true))
            }
        } else {
            setSettings(st.settings.copy(autoTune = false))
        }
    }

    private fun activeModelInfo(st: UiState): ModelInfo? {
        val id = st.chatModelId ?: st.settings.activeModelId ?: return null
        return st.rows.firstOrNull { it.info.id == id }?.info
    }

    private fun setSettings(s: AppSettings) {
        _state.update { it.copy(settings = s) }
        viewModelScope.launch { settingsStore.save(s) }
    }

    // ---------- Навигация / чат ----------

    fun navigate(screen: Screen) {
        _state.update { it.copy(screen = screen) }
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    fun openChat(row: ModelRow) {
        val st = _state.value
        if (!row.installed || row.file == null) return
        val switching = st.chatModelId != row.info.id
        var cfg = st.settings.engine
        val profile = st.profile
        if (st.settings.autoTune && profile != null) {
            cfg = DeviceTuner.autoConfig(profile, row.info.sizeGb, row.info.hasMtp)
            setSettings(st.settings.copy(engine = cfg, activeModelId = row.info.id))
        } else {
            setSettings(st.settings.copy(activeModelId = row.info.id))
        }
        if (switching) stopServer()
        _state.update {
            it.copy(
                screen = Screen.Chat,
                chatModelId = row.info.id,
                messages = if (switching) emptyList() else it.messages,
                generating = false,
                lastTimings = null,
                benchResult = null,
            )
        }
        if (switching) generationJob?.cancel()
    }

    fun newChat() {
        generationJob?.cancel()
        _state.update { it.copy(messages = emptyList(), generating = false, lastTimings = null) }
    }

    fun sendMessage(text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || _state.value.generating) return
        val userMsg = ChatMessage(id = msgSeq++, role = "user", content = trimmed)
        val assistantMsg = ChatMessage(id = msgSeq++, role = "assistant", content = "", streaming = true)
        val historyBefore = _state.value.messages.filter { it.content.isNotBlank() }
            .map { ChatClient.ChatMessage(it.role, it.content) } + ChatClient.ChatMessage("user", trimmed)
        _state.update { it.copy(messages = it.messages + userMsg + assistantMsg, generating = true, lastTimings = null) }

        generationJob = viewModelScope.launch {
            try {
                val started = ensureServer()
                if (started.isFailure) {
                    val err = started.exceptionOrNull()?.message ?: "Ошибка запуска"
                    updateAssistant(assistantMsg.id) { it.copy(content = "Не удалось запустить движок.\n\n$err", streaming = false) }
                    _state.update { it.copy(generating = false) }
                    return@launch
                }
                val sampling = _state.value.settings.sampling
                var gotAnything = false
                chatClient.streamChat(historyBefore, sampling).collect { d ->
                    if (d.content.isNotEmpty() || d.reasoning.isNotEmpty()) {
                        gotAnything = true
                        updateAssistant(assistantMsg.id) {
                            it.copy(content = it.content + d.content, reasoning = it.reasoning + d.reasoning)
                        }
                    }
                    if (d.timings != null) {
                        _state.update { it.copy(lastTimings = d.timings) }
                        updateAssistant(assistantMsg.id) {
                            it.copy(tg = d.timings.predictedPerSecond, pp = d.timings.promptPerSecond)
                        }
                    }
                }
                if (!gotAnything) {
                    updateAssistant(assistantMsg.id) { it.copy(content = it.content.ifEmpty { "(пустой ответ)" }) }
                }
                updateAssistant(assistantMsg.id) { it.copy(streaming = false) }
            } catch (t: Throwable) {
                val cancelled = t is kotlinx.coroutines.CancellationException
                updateAssistant(assistantMsg.id) {
                    if (cancelled) it.copy(streaming = false)
                    else it.copy(
                        content = it.content.ifEmpty { "Ошибка: ${t.message}" },
                        streaming = false,
                    )
                }
            } finally {
                _state.update { it.copy(generating = false) }
            }
        }
    }

    fun stopGeneration() {
        generationJob?.cancel()
        generationJob = null
        _state.update { st ->
            st.copy(generating = false, messages = st.messages.map { if (it.streaming) it.copy(streaming = false) else it })
        }
    }

    private fun updateAssistant(id: Long, transform: (ChatMessage) -> ChatMessage) {
        _state.update { st ->
            st.copy(messages = st.messages.map { if (it.id == id) transform(it) else it })
        }
    }

    // ---------- Движок ----------

    fun stopServer() {
        server.stop()
    }

    fun hasVulkanLib(): Boolean = server.hasVulkanLib

    fun retryStart() {
        viewModelScope.launch {
            val res = ensureServer()
            if (res.isFailure) {
                _state.update { it.copy(message = "Не удалось запустить: ${res.exceptionOrNull()?.message?.take(200)}") }
            }
        }
    }

    suspend fun ensureServer(): Result<Unit> {
        val st = _state.value
        val modelId = st.chatModelId ?: st.settings.activeModelId
        val row = st.rows.firstOrNull { it.info.id == modelId && it.installed && it.file != null }
            ?: return Result.failure(IllegalStateException("Модель не найдена. Скачайте или импортируйте GGUF."))
        var cfg = st.settings.engine
        val profile = st.profile
        if (st.settings.autoTune && profile != null) {
            cfg = DeviceTuner.autoConfig(profile, row.info.sizeGb, row.info.hasMtp)
            if (cfg != st.settings.engine) setSettings(st.settings.copy(engine = cfg))
        }
        val sig = server.signature(row.info.id, cfg)
        val cur = server.status.value
        if (cur.running && cur.signature == sig && cur.modelId == row.info.id) return Result.success(Unit)
        server.stop()
        return server.start(row.info.id, row.file!!, cfg)
    }

    fun runBenchmark() {
        if (_state.value.benchRunning) return
        _state.update { it.copy(benchRunning = true, benchResult = "Запуск модели и замер…") }
        viewModelScope.launch {
            try {
                val started = ensureServer()
                if (started.isFailure) {
                    _state.update { it.copy(benchRunning = false, benchResult = "Ошибка: ${started.exceptionOrNull()?.message?.take(300)}") }
                    return@launch
                }
                val res = chatClient.benchmark()
                res.fold(
                    onSuccess = { t ->
                        val text = String.format("Генерация: %.2f ток/с · Промпт: %.1f ток/с (сгенерировано %d токенов)", t.predictedPerSecond, t.promptPerSecond, t.predictedN)
                        _state.update { it.copy(benchRunning = false, benchResult = text) }
                        withContext(Dispatchers.IO) {
                            runCatching {
                                File(getApplication<Application>().filesDir, "logs/bench.log").appendText(
                                    "${System.currentTimeMillis()} model=${_state.value.chatModelId} cfg=${_state.value.settings.engine} -> $text\n"
                                )
                            }
                        }
                    },
                    onFailure = { e ->
                        _state.update { it.copy(benchRunning = false, benchResult = "Ошибка: ${e.message?.take(300)}") }
                    }
                )
            } catch (t: Throwable) {
                _state.update { it.copy(benchRunning = false, benchResult = "Ошибка: ${t.message?.take(300)}") }
            }
        }
    }

    /**
     * Авто-тюнинг на телефоне: по очереди запускает варианты (все ядра / только A78 /
     * 2 больших + 2 малых / MTP вкл-выкл), меряет ток/с и сохраняет самый быстрый.
     * После этого авто-подбор выключается, чтобы сохранённые настройки не перезаписывались.
     */
    fun autoTuneNow() {
        val st0 = _state.value
        if (st0.benchRunning) return
        val info = activeModelInfo(st0)
        val row = info?.let { i -> st0.rows.firstOrNull { it.info.id == i.id && it.installed && it.file != null } }
        val profile = st0.profile
        if (row == null || profile == null) {
            _state.update { it.copy(benchResult = "Сначала откройте установленную модель в чате, затем нажмите авто-тюнинг.") }
            return
        }
        _state.update { it.copy(benchRunning = true, benchResult = "Авто-тюнинг: готовлю варианты…") }
        viewModelScope.launch {
            val base = if (st0.settings.autoTune) DeviceTuner.autoConfig(profile, row.info.sizeGb, row.info.hasMtp) else st0.settings.engine
            val candidates = DeviceTuner.tuneCandidates(profile, row.info.sizeGb, row.info.hasMtp, base)
            val sb = StringBuilder("Авто-тюнинг «${row.info.name}»:\n")
            var best: Pair<String, EngineConfig>? = null
            var bestTg = -1.0
            try {
                for ((name, cfg) in candidates) {
                    _state.update { it.copy(benchResult = "$sb\nПроверяю: $name …") }
                    server.stop()
                    val started = server.start(row.info.id, row.file!!, cfg)
                    if (started.isFailure) {
                        sb.append("• $name: не запустилось\n")
                        continue
                    }
                    val t = chatClient.benchmark().getOrNull()
                    if (t == null || t.predictedPerSecond <= 0.0) {
                        sb.append("• $name: замер не удался\n")
                        continue
                    }
                    sb.append(String.format("• %s: %.2f ток/с (промпт %.1f)\n", name, t.predictedPerSecond, t.promptPerSecond))
                    if (t.predictedPerSecond > bestTg) {
                        bestTg = t.predictedPerSecond
                        best = name to cfg
                    }
                }
            } finally {
                server.stop()
            }
            val chosen = best
            if (chosen != null) {
                setSettings(_state.value.settings.copy(engine = chosen.second, autoTune = false))
                val text = "$sb\nЛучший вариант: ${chosen.first} — ${String.format("%.2f", bestTg)} ток/с.\nНастройки сохранены (авто-подбор выключен, чтобы их не перезаписать)."
                _state.update { it.copy(benchRunning = false, benchResult = text) }
                withContext(Dispatchers.IO) {
                    runCatching {
                        File(getApplication<Application>().filesDir, "logs/bench.log").appendText(
                            "${System.currentTimeMillis()} autotune model=${row.info.id} best=${chosen.first} tg=$bestTg cfg=${chosen.second}\n"
                        )
                    }
                }
            } else {
                _state.update { it.copy(benchRunning = false, benchResult = "$sb\nНе удалось замерить ни один вариант.") }
            }
        }
    }

    override fun onCleared() {
        generationJob?.cancel()
        downloadJobs.values.forEach { it.cancel() }
        server.stop()
        super.onCleared()
    }
}
