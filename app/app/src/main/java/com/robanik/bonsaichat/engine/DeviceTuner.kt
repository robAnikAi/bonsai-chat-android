package com.robanik.bonsaichat.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.robanik.bonsaichat.data.EngineConfig
import java.io.File

/** Что мы знаем о телефоне. */
data class DeviceProfile(
    val soc: String,
    val hardware: String,
    val totalRamMb: Long,
    val cores: Int,
    val bigCores: Int,
    val hasDotprod: Boolean,
    val hasFp16: Boolean,
    val androidSdk: Int,
    val abi: String,
) {
    val ramGb: Double get() = totalRamMb / 1024.0
    val isSnapdragon695: Boolean
        get() {
            val s = "$soc $hardware".lowercase()
            return s.contains("sm6375") || s.contains("695") || s.contains("veux") ||
                (cores == 6 && bigCores == 2 && ramGb >= 7.0 && ramGb <= 9.0)
        }

    fun summary(): String {
        val ram = String.format("%.1f", ramGb)
        return "$soc · $ram ГБ ОЗУ · $cores ядер (${bigCores} больших) · Android $androidSdk · $abi"
    }
}

/**
 * Авто-подбор настроек llama-server под устройство и размер модели.
 *
 * Snapdragon 695 = 2× Cortex-A78 (2.2 ГГц) + 4× Cortex-A55 (1.8 ГГц).
 * На маленьких ядрах барьер синхронизации съедает выигрыш, поэтому 4 потока
 * (2 больших + 2 малых) обычно быстрее, чем 6. Пользователь может поменять вручную.
 */
object DeviceTuner {

    fun detect(context: Context): DeviceProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val totalMb = mi.totalMem / (1024 * 1024)

        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val freqs = (0 until cores).mapNotNull { i ->
            readLong("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
        }
        val maxFreq = freqs.maxOrNull() ?: 0L
        val big = if (freqs.isEmpty() || maxFreq <= 0L) {
            (cores + 1) / 2
        } else {
            freqs.count { it >= maxFreq * 0.75 }.coerceAtLeast(1)
        }

        val features = readText("/proc/cpuinfo")
            .lineSequence()
            .firstOrNull { it.startsWith("Features") } ?: ""
        val hasDotprod = features.contains("asimddp")
        val hasFp16 = features.contains("asimdhp") || features.contains("fphp")

        val soc = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else null
        }.getOrNull()?.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
            ?: runCatching { readText("/sys/devices/soc0/machine").trim() }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: Build.HARDWARE

        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        return DeviceProfile(
            soc = soc,
            hardware = Build.HARDWARE,
            totalRamMb = totalMb,
            cores = cores,
            bigCores = big,
            hasDotprod = hasDotprod,
            hasFp16 = hasFp16,
            androidSdk = Build.VERSION.SDK_INT,
            abi = abi,
        )
    }

    /** Контекст по размеру модели: 27B на 8 ГБ — только небольшой контекст. */
    fun contextFor(profile: DeviceProfile, modelSizeGb: Double): Int {
        val ram = profile.ramGb
        return when {
            modelSizeGb >= 5.5 -> if (ram >= 11.0) 8192 else 2048
            modelSizeGb >= 1.8 -> if (ram >= 11.0) 8192 else 4096
            else -> if (ram >= 5.5) 8192 else 4096
        }
    }

    fun autoConfig(profile: DeviceProfile, modelSizeGb: Double, hasMtp: Boolean): EngineConfig {
        val ctx = contextFor(profile, modelSizeGb)
        val useGpu = false // Adreno 619: Vulkan для тернарных упаковок медленнее CPU; включается вручную
        // Замеры на ПК-сборщике: MTP ускоряет 4B (+28%), а на 27B draft head только отнимает время CPU.
        // Поэтому по умолчанию MTP включается для моделей меньше 5.5 ГБ и с глубиной черновика 1.
        val useMtp = hasMtp && modelSizeGb < 5.5
        return if (profile.isSnapdragon695) {
            val threads = 4.coerceAtMost(profile.cores)
            EngineConfig(
                ctx = ctx,
                threads = threads,
                threadsBatch = threads,
                batch = 256,
                ubatch = 128,
                kvTypeK = "q8_0",
                kvTypeV = "q8_0",
                flashAttn = true,
                mmap = true,
                mtp = useMtp,
                specNMax = 1,
                specNMin = 0,
                specPMin = 0.1f,
                cacheReuse = 256,
                useVulkan = useGpu,
                gpuLayers = 0,
            )
        } else {
            val threads = (profile.bigCores * 2).coerceIn(2, profile.cores)
            EngineConfig(
                ctx = ctx,
                threads = threads,
                threadsBatch = threads,
                batch = 256,
                ubatch = 128,
                kvTypeK = if (profile.ramGb >= 6.0) "q8_0" else "f16",
                kvTypeV = if (profile.ramGb >= 6.0) "q8_0" else "f16",
                flashAttn = true,
                mmap = true,
                mtp = useMtp,
                specNMax = 1,
                specNMin = 0,
                specPMin = 0.1f,
                cacheReuse = 256,
                useVulkan = useGpu,
                gpuLayers = 0,
            )
        }
    }

    /** Примерная оценка, поместится ли модель в ОЗУ (веса + KV-кеш + буферы). */
    fun fitsInRam(profile: DeviceProfile, modelSizeGb: Double, ctx: Int, kvType: String): Boolean {
        val kvPerTokenKb = when {
            modelSizeGb >= 5.5 -> if (kvType == "f16") 64.0 else 36.0
            modelSizeGb >= 1.8 -> if (kvType == "f16") 24.0 else 14.0
            else -> 8.0
        }
        val kvGb = kvPerTokenKb * ctx / 1024.0 / 1024.0
        val approx = modelSizeGb + kvGb + 0.9 // буферы вычислений и оверхед процесса
        return approx <= profile.ramGb * 0.88
    }

    private fun readLong(path: String): Long? = runCatching { File(path).readText().trim().toLong() }.getOrNull()

    private fun readText(path: String): String = runCatching { File(path).readText() }.getOrDefault("")
}
