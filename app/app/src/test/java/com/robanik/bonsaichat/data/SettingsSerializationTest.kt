package com.robanik.bonsaichat.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSerializationTest {

    @Test
    fun defaultsRoundTrip() {
        val original = AppSettings()
        val decoded = SettingsCodec.decode(SettingsCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun allFieldsRoundTrip() {
        val original = AppSettings(
            autoTune = false,
            engine = EngineConfig(
                ctx = 2048,
                threads = 2,
                threadsBatch = 3,
                batch = 512,
                ubatch = 256,
                kvTypeK = "q4_0",
                kvTypeV = "q8_0",
                flashAttn = false,
                mmap = false,
                mtp = true,
                specNMax = 3,
                specNMin = 1,
                specPMin = 0.25f,
                cacheReuse = 512,
                useVulkan = true,
                gpuLayers = 12,
                cpuMask = "0xC0",
                cpuStrict = true,
                poll = 100,
                prio = 2,
                noWarmup = false,
            ),
            sampling = SamplingConfig(
                temperature = 0.7f,
                topP = 0.8f,
                topK = 40,
                minP = 0.05f,
                presencePenalty = 0.3f,
                thinking = true,
                reasoningEffort = "xhigh",
                maxTokens = 4096,
                systemPrompt = "Ты помощник",
            ),
            activeModelId = "4B-PQ2_0-MTP.gguf",
        )
        val decoded = SettingsCodec.decode(SettingsCodec.encode(original))
        assertEquals(original, decoded)
    }

    @Test
    fun nullAndBrokenJsonGiveDefaults() {
        assertEquals(AppSettings(), SettingsCodec.decode(null))
        assertEquals(AppSettings(), SettingsCodec.decode(""))
        assertEquals(AppSettings(), SettingsCodec.decode("{not json"))
    }

    @Test
    fun unknownKeysAreIgnored() {
        val decoded = SettingsCodec.decode("{\"autoTune\":false,\"futureField\":123}")
        assertEquals(false, decoded.autoTune)
        assertEquals(EngineConfig(), decoded.engine)
    }

    @Test
    fun missingFieldsUseDefaults() {
        val decoded = SettingsCodec.decode("{\"engine\":{\"threads\":6}}")
        assertEquals(6, decoded.engine.threads)
        assertEquals(2048, decoded.sampling.maxTokens)
        assertEquals("q8_0", decoded.engine.kvTypeK)
    }

    @Test
    fun serializerIsGeneratedForAppSettings() {
        // Именно этот сериализатор отсутствовал без плагина kotlinx.serialization.
        val serializer = AppSettings.serializer()
        assertNotNull(serializer)
        assertTrue(SettingsCodec.encode(AppSettings()).contains("\"engine\""))
    }
}
