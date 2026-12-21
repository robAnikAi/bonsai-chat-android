package com.robanik.bonsaichat.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.robanik.bonsaichat.data.ModelCatalog
import com.robanik.bonsaichat.data.ModelInfo
import com.robanik.bonsaichat.engine.DeviceProfile
import com.robanik.bonsaichat.engine.DeviceTuner

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsScreen(
    state: UiState,
    onOpenChat: (ModelRow) -> Unit,
    onDownload: (ModelInfo) -> Unit,
    onCancelDownload: (ModelInfo) -> Unit,
    onDelete: (ModelInfo) -> Unit,
    onImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BonsaiChat", fontWeight = FontWeight.Bold)
                        Text(
                            "Ternary Bonsai · llama.cpp",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Настройки")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onImport,
                icon = { Icon(Icons.Default.FileOpen, contentDescription = null) },
                text = { Text("Импорт GGUF") },
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        },
    ) { padding ->
        val rows = state.rows
        val groups = listOf("27B", "9B", "4B", "2B")
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "device") { DeviceHeader(state.profile, state.settings.autoTune) }
            groups.forEach { params ->
                val items = rows.filter { !it.imported && it.info.params == params }
                if (items.isNotEmpty()) {
                    item(key = "hdr-$params") {
                        Text(
                            if (params == "27B") "Bonsai 2.5 · 27B" else "Bonsai 2 · $params",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    items(items, key = { it.info.id }) { row ->
                        ModelCard(row, state, onOpenChat, onDownload, onCancelDownload, onDelete)
                    }
                }
            }
            val imported = rows.filter { it.imported }
            if (imported.isNotEmpty()) {
                item(key = "hdr-imported") {
                    Text(
                        "Импортированные",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                items(imported, key = { "imp-${it.info.id}" }) { row ->
                    ModelCard(row, state, onOpenChat, onDownload, onCancelDownload, onDelete)
                }
            }
        }
    }
}

@Composable
private fun DeviceHeader(profile: DeviceProfile?, autoTune: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Устройство", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(8.dp))
                Badge(if (autoTune) "авто-подбор включён" else "ручные настройки")
            }
            Spacer(Modifier.height(6.dp))
            if (profile == null) {
                Text("Определение…", style = MaterialTheme.typography.bodySmall)
            } else {
                Text(profile.summary(), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    (if (profile.isSnapdragon695) "Профиль Snapdragon 695: 4 потока, ctx по размеру модели, KV q8_0, MTP для файлов с draft head"
                    else "Универсальный профиль: ${profile.bigCores * 2} потоков, KV q8_0") +
                        " · dotprod ${if (profile.hasDotprod) "да" else "нет"}, fp16 ${if (profile.hasFp16) "да" else "нет"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ModelCard(
    row: ModelRow,
    state: UiState,
    onOpenChat: (ModelRow) -> Unit,
    onDownload: (ModelInfo) -> Unit,
    onCancelDownload: (ModelInfo) -> Unit,
    onDelete: (ModelInfo) -> Unit,
) {
    val info = row.info
    val dl = state.downloads[info.id]
    val profile = state.profile
    val ctx = state.settings.engine.ctx
    val fits = if (profile == null) true else DeviceTuner.fitsInRam(profile, info.sizeGb, ctx, state.settings.engine.kvTypeK)

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        info.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Badge(info.quant)
                        if (info.hasMtp) Badge("MTP", accent = true)
                        if (info.recommended) Badge("советуем", accent = true)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        info.sizeLabel + if (row.installed) " · установлена" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (info.note.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(info.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (!row.installed && profile != null && !fits) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Может не поместиться в ${String.format("%.0f", profile.ramGb)} ГБ ОЗУ. Для 27B берите PTQ1_0 и контекст 2048.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(10.dp))
            when {
                dl?.active == true -> {
                    val total = if (dl.totalBytes > 0) dl.totalBytes else info.sizeBytes
                    LinearProgressIndicator(progress = { dl.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${(dl.progress * 100).toInt()}% · ${ModelCatalog.formatBytes(dl.receivedBytes)} из ${ModelCatalog.formatBytes(total)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { onCancelDownload(info) }) { Text("Отмена") }
                    }
                }
                row.installed -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(onClick = { onOpenChat(row) }, enabled = row.file != null) {
                            Icon(Icons.Outlined.ChatBubbleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Открыть чат")
                        }
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = { onDelete(info) }) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Удалить")
                        }
                    }
                }
                else -> {
                    if (dl?.error != null) {
                        Text(dl.error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(6.dp))
                    }
                    Button(onClick = { onDownload(info) }) {
                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (dl?.error != null) "Повторить" else "Скачать")
                    }
                }
            }
        }
    }
}

@Composable
fun Badge(text: String, accent: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (accent) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = if (accent) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
