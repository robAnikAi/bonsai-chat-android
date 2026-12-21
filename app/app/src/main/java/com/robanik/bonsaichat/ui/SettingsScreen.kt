package com.robanik.bonsaichat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.robanik.bonsaichat.data.EngineConfig
import com.robanik.bonsaichat.data.SamplingConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: AppViewModel, state: UiState, onBack: () -> Unit) {
    val profile = state.profile
    val settings = state.settings
    val cfg = settings.engine
    val sampling = settings.sampling
    val activeRow = state.rows.firstOrNull { it.info.id == (state.chatModelId ?: settings.activeModelId) }
    val hasVulkan = vm.hasVulkanLib()
    var showLog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Назад")
                    }
                },
                title = { Text("Настройки", fontWeight = FontWeight.SemiBold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // ---------- Устройство ----------
            SectionTitle("Устройство")
            SettingsCard {
                if (profile != null) {
                    Text(profile.summary(), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "dotprod: ${if (profile.hasDotprod) "да" else "нет"} · fp16: ${if (profile.hasFp16) "да" else "нет"} · " +
                            if (profile.isSnapdragon695) "профиль Snapdragon 695" else "универсальный профиль",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text("Определение…", style = MaterialTheme.typography.bodySmall)
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Авто-подбор настроек", fontWeight = FontWeight.Medium)
                        Text(
                            "Потоки, контекст, KV-кеш и MTP под модель и это устройство",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = settings.autoTune, onCheckedChange = { vm.setAutoTune(it) })
                }
                if (activeRow != null) {
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { vm.setAutoTune(true) }) {
                        Text("Пересчитать под «${activeRow.info.name}»")
                    }
                } else {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Откройте модель в чате, чтобы авто-подбор учёл её размер.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // ---------- Движок ----------
            SectionTitle("Движок llama-server")
            SettingsCard {
                SliderRow(
                    label = "Потоки (-t)",
                    valueText = "${cfg.threads}",
                    value = cfg.threads.toFloat(),
                    range = 1f..(profile?.cores ?: 8).toFloat(),
                    steps = ((profile?.cores ?: 8) - 2).coerceAtLeast(0),
                ) {
                    val t = it.toInt().coerceIn(1, profile?.cores ?: 8)
                    vm.updateEngine(cfg.copy(threads = t, threadsBatch = t))
                }
                Text(
                    if (profile?.isSnapdragon695 == true) "Для Snapdragon 695: 4 потока (2× A78 + 2× A55) обычно быстрее 6." else "Обычно число больших ядер или в 2 раза больше.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text("Контекст (-c)", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                OptionRow(listOf(1024, 2048, 4096, 8192, 16384), cfg.ctx, { "ctx $it" }) {
                    vm.updateEngine(cfg.copy(ctx = it))
                }
                Spacer(Modifier.height(8.dp))
                Text("Батч (-b / -ub)", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                OptionRow(listOf(128, 256, 512), cfg.batch, { "$it" }) {
                    vm.updateEngine(cfg.copy(batch = it, ubatch = minOf(it, 128).let { ub -> if (it <= 128) it else 128 }))
                }
                Spacer(Modifier.height(8.dp))
                Text("KV-кеш", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                OptionRow(listOf("f16", "q8_0"), cfg.kvTypeK, { it }) {
                    vm.updateEngine(cfg.copy(kvTypeK = it, kvTypeV = it))
                }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Flash attention (-fa on)", cfg.flashAttn, "Быстрее и меньше памяти на full-attention слоях") {
                    vm.updateEngine(cfg.copy(flashAttn = it))
                }
                SwitchRow("mmap", cfg.mmap, "Загружать веса по требованию; отключение — только если не хватает памяти") {
                    vm.updateEngine(cfg.copy(mmap = it))
                }
                SwitchRow("MTP draft head / спекулятивное декодирование", cfg.mtp, "Только для файлов *-mtp / *-MTP. Ускоряет генерацию в 1.2–1.8×") {
                    vm.updateEngine(cfg.copy(mtp = it))
                }
                SwitchRow("Постоянный опрос потоков (--poll 100)", cfg.poll >= 100, "Потоки не засыпают между токенами: меньше задержка, больше расход батареи") {
                    vm.updateEngine(cfg.copy(poll = if (it) 100 else 50))
                }
                if (cfg.cpuMask.isNotBlank()) {
                    Text(
                        "Привязка потоков: маска ${cfg.cpuMask}${if (cfg.cpuStrict) " (жёсткая)" else ""} — сбросьте авто-тюнингом или вручную",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (cfg.mtp) {
                    SliderRow(
                        label = "Черновик токенов за шаг (--spec-draft-n-max)",
                        valueText = "${cfg.specNMax}",
                        value = cfg.specNMax.toFloat(),
                        range = 1f..4f,
                        steps = 2,
                    ) { vm.updateEngine(cfg.copy(specNMax = it.toInt())) }
                    SliderRow(
                        label = "Порог уверенности (--spec-draft-p-min)",
                        valueText = String.format("%.2f", cfg.specPMin),
                        value = cfg.specPMin,
                        range = 0f..0.9f,
                        steps = 8,
                    ) { vm.updateEngine(cfg.copy(specPMin = (it * 100).toInt() / 100f)) }
                }
                SliderRow(
                    label = "Повтор промпта (--cache-reuse)",
                    valueText = if (cfg.cacheReuse == 0) "выкл" else "${cfg.cacheReuse}",
                    value = cfg.cacheReuse.toFloat(),
                    range = 0f..512f,
                    steps = 0,
                ) { vm.updateEngine(cfg.copy(cacheReuse = (it / 32).toInt() * 32)) }
                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    "Vulkan (Adreno 619, эксперимент)",
                    cfg.useVulkan && hasVulkan,
                    if (hasVulkan) "Только если Vulkan-библиотека вошла в сборку; для тернарных упаковок на Adreno обычно медленнее CPU"
                    else "Vulkan-библиотека не входит в эту сборку",
                ) { on ->
                    if (on) {
                        vm.updateEngine(cfg.copy(useVulkan = true, gpuLayers = 99))
                    } else {
                        vm.updateEngine(cfg.copy(useVulkan = false, gpuLayers = 0))
                    }
                }
            }

            // ---------- Сэмплинг ----------
            SectionTitle("Генерация")
            SettingsCard {
                SliderRow("Температура", String.format("%.2f", sampling.temperature), sampling.temperature, 0f..1.5f, 14) {
                    vm.updateSampling(sampling.copy(temperature = (it * 100).toInt() / 100f))
                }
                SliderRow("Top-p", String.format("%.2f", sampling.topP), sampling.topP, 0.1f..1f, 8) {
                    vm.updateSampling(sampling.copy(topP = (it * 100).toInt() / 100f))
                }
                SliderRow("Top-k", "${sampling.topK}", sampling.topK.toFloat(), 0f..100f, 19) {
                    vm.updateSampling(sampling.copy(topK = it.toInt()))
                }
                SliderRow("Min-p", String.format("%.2f", sampling.minP), sampling.minP, 0f..0.5f, 9) {
                    vm.updateSampling(sampling.copy(minP = (it * 100).toInt() / 100f))
                }
                SliderRow("Presence penalty", String.format("%.2f", sampling.presencePenalty), sampling.presencePenalty, 0f..2f, 19) {
                    vm.updateSampling(sampling.copy(presencePenalty = (it * 100).toInt() / 100f))
                }
                SwitchRow("Размышления (thinking)", sampling.thinking, "Медленнее, но точнее на сложных задачах") {
                    vm.updateSampling(sampling.copy(thinking = it))
                }
                if (sampling.thinking) {
                    Text("Усилие размышлений", fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    OptionRow(listOf("medium", "xhigh"), sampling.reasoningEffort, { if (it == "medium") "medium (быстрее)" else "xhigh (точнее)" }) {
                        vm.updateSampling(sampling.copy(reasoningEffort = it))
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text("Максимум токенов ответа", fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(4.dp))
                OptionRow(listOf(512, 1024, 2048, 4096, 8192), sampling.maxTokens, { "$it" }) {
                    vm.updateSampling(sampling.copy(maxTokens = it))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = sampling.systemPrompt,
                    onValueChange = { vm.updateSampling(sampling.copy(systemPrompt = it)) },
                    label = { Text("Системный промпт") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 4,
                )
            }

            // ---------- Замер ----------
            SectionTitle("Замер скорости")
            SettingsCard {
                Text(
                    if (activeRow != null) "Модель: ${activeRow.info.name}" else "Сначала откройте модель в чате",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { vm.runBenchmark() },
                    enabled = !state.benchRunning && activeRow != null,
                ) {
                    Text(if (state.benchRunning) "Замер…" else "Замерить скорость")
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.autoTuneNow() },
                    enabled = !state.benchRunning && activeRow != null,
                ) {
                    Text("Авто-тюнинг: замерить варианты и выбрать лучший")
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    "Проверит: потоки на всех ядрах, только большие ядра (A78), 2 больших + 2 малых, MTP вкл/выкл. " +
                        "Занимает 1–4 минуты, всё пишется в logs/bench.log.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.benchResult != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(state.benchResult, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { showLog = !showLog }) {
                    Text(if (showLog) "Скрыть лог движка" else "Показать лог движка")
                }
                if (showLog) {
                    Spacer(Modifier.height(6.dp))
                    SelectionContainer {
                        Text(
                            state.server.logTail.takeLast(4000).ifBlank { "Лог пуст" },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 6.dp),
    )
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) { content() }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(valueText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps.coerceAtLeast(0),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, subtitle: String, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> OptionRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { opt ->
            FilterChip(
                selected = opt == selected,
                onClick = { onSelect(opt) },
                label = { Text(label(opt), style = MaterialTheme.typography.labelMedium) },
            )
        }
    }
}
