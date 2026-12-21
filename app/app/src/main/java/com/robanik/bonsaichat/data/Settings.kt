package com.robanik.bonsaichat.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class EngineConfig(
    val ctx: Int = 4096,
    val threads: Int = 4,
    val threadsBatch: Int = 4,
    val batch: Int = 256,
    val ubatch: Int = 128,
    val kvTypeK: String = "q8_0",
    val kvTypeV: String = "q8_0",
    val flashAttn: Boolean = true,
    val mmap: Boolean = true,
    val mtp: Boolean = false,
    val specNMax: Int = 2,
    val specNMin: Int = 0,
    val specPMin: Float = 0.1f,
    val cacheReuse: Int = 256,
    val useVulkan: Boolean = false,
    val gpuLayers: Int = 0,
    // --- v1.1: управление потоками и запуском ---
    val cpuMask: String = "",       // hex-маска ядер для генерации, пусто = все ядра
    val cpuStrict: Boolean = false, // --cpu-strict 1: жёсткая привязка потоков к ядрам маски
    val poll: Int = 50,             // --poll: 100 = потоки ждут работу в горячем цикле
    val prio: Int = 0,              // --prio: 0 обычный, 2 высокий
    val noWarmup: Boolean = true,   // --no-warmup: не тратить время на прогрев при старте
)

@Serializable
data class SamplingConfig(
    val temperature: Float = 1.0f,
    val topP: Float = 0.95f,
    val topK: Int = 20,
    val minP: Float = 0.0f,
    val presencePenalty: Float = 0.0f,
    val thinking: Boolean = false,
    val reasoningEffort: String = "medium",
    val maxTokens: Int = 2048,
    val systemPrompt: String = "You are a helpful assistant",
)

@Serializable
data class AppSettings(
    val autoTune: Boolean = true,
    val engine: EngineConfig = EngineConfig(),
    val sampling: SamplingConfig = SamplingConfig(),
    val activeModelId: String? = null,
)

/**
 * JSON-кодек настроек, отделённый от DataStore, чтобы его можно было тестировать
 * обычным JUnit-тестом без Android. Требует плагин kotlinx.serialization
 * (id("org.jetbrains.kotlin.plugin.serialization")): без него сериализатор
 * AppSettings не генерируется и в рантайме летит SerializationException.
 */
object SettingsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun encode(settings: AppSettings): String = json.encodeToString(settings)

    /** Битый или чужой JSON не роняет приложение: возвращаются настройки по умолчанию. */
    fun decode(raw: String?): AppSettings {
        if (raw.isNullOrBlank()) return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }
}

private val Context.dataStore by preferencesDataStore(name = "bonsai_settings")
private val KEY = stringPreferencesKey("settings_json")

class SettingsStore(private val context: Context) {
    suspend fun load(): AppSettings {
        val raw = context.dataStore.data.first()[KEY]
        return SettingsCodec.decode(raw)
    }

    suspend fun save(settings: AppSettings) {
        val encoded = SettingsCodec.encode(settings)
        context.dataStore.edit { it[KEY] = encoded }
    }
}
