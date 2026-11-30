package com.taverncard.converter

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import com.taverncard.converter.parser.CardSpec
import com.taverncard.converter.parser.ParsedPngCard
import com.taverncard.converter.parser.PngCardParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.nio.charset.StandardCharsets

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TavernConverterScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TavernConverterScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var parsedCard by remember { mutableStateOf<ParsedPngCard?>(null) }
    var useV3IfAvailable by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf("请选择一张或多张 SillyTavern 角色卡 PNG 文件") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var pendingBatchUris by remember { mutableStateOf<List<Uri>>(emptyList()) }

    val activePayload = remember(parsedCard, useV3IfAvailable) {
        val card = parsedCard ?: return@remember null
        if (useV3IfAvailable && card.v3Payload != null) {
            card.v3Payload
        } else {
            card.v2OrV1Payload ?: card.v3Payload
        }
    }

    // 单张选择 PNG
    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            errorMessage = null
            statusMessage = "正在解析 PNG 元数据…"
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val fileName = queryDisplayName(context, uri) ?: "character.png"
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        PngCardParser.parse(stream, fileName)
                    } ?: error("无法读取所选文件")
                }
            }
            result.onSuccess { card ->
                parsedCard = card
                useV3IfAvailable = card.v3Payload != null
                statusMessage = "解析成功：${card.defaultPayload.characterName}"
            }.onFailure { err ->
                parsedCard = null
                errorMessage = err.message ?: "解析失败"
                statusMessage = "解析失败"
            }
        }
    }

    // 保存单个 JSON 文件
    val saveJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { targetUri ->
        val payload = activePayload ?: return@rememberLauncherForActivityResult
        if (targetUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(targetUri)?.use { out ->
                        out.write(payload.prettyJson.toByteArray(StandardCharsets.UTF_8))
                    } ?: error("无法写入目标文件")
                }
            }
            result.onSuccess {
                Toast.makeText(context, "JSON 已导出成功", Toast.LENGTH_SHORT).show()
                statusMessage = "已导出：${payload.characterName} (${payload.spec.label})"
            }.onFailure { err ->
                errorMessage = "导出失败：${err.message}"
            }
        }
    }

    // 批量导出：选择输出目录
    val batchFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        val uris = pendingBatchUris
        pendingBatchUris = emptyList()
        if (treeUri == null || uris.isEmpty()) return@rememberLauncherForActivityResult

        scope.launch {
            errorMessage = null
            statusMessage = "正在批量转换 ${uris.size} 张角色卡…"
            val summary = withContext(Dispatchers.IO) {
                val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                    ?: return@withContext Result.failure<Pair<Int, List<String>>>(
                        IllegalStateException("无法访问所选文件夹")
                    )

                var successCount = 0
                val failedItems = mutableListOf<String>()

                for (uri in uris) {
                    val fileName = queryDisplayName(context, uri) ?: "card.png"
                    try {
                        val card = context.contentResolver.openInputStream(uri)?.use { stream ->
                            PngCardParser.parse(stream, fileName)
                        } ?: error("读取失败")

                        val payload = card.defaultPayload
                        val outName = PngCardParser.buildSafeJsonFileName(payload, fileName)
                        val existing = rootDir.findFile(outName)
                        existing?.delete()
                        val targetDoc = rootDir.createFile("application/json", outName)
                            ?: error("无法创建 $outName")

                        context.contentResolver.openOutputStream(targetDoc.uri)?.use { out ->
                            out.write(payload.prettyJson.toByteArray(StandardCharsets.UTF_8))
                        } ?: error("写入失败")

                        successCount++
                    } catch (e: Exception) {
                        failedItems.add("$fileName：${e.message}")
                    }
                }
                Result.success(successCount to failedItems)
            }

            summary.onSuccess { (ok, fails) ->
                statusMessage = "批量完成：成功 $ok 个，失败 ${fails.size} 个"
                if (fails.isNotEmpty()) {
                    errorMessage = fails.joinToString("\n")
                } else {
                    Toast.makeText(context, "全部 $ok 张角色卡已导出", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { err ->
                errorMessage = err.message ?: "批量导出失败"
            }
        }
    }

    // 批量选择多张 PNG
    val batchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        pendingBatchUris = uris
        Toast.makeText(context, "已选 ${uris.size} 张，请选择 JSON 保存文件夹", Toast.LENGTH_SHORT).show()
        batchFolderLauncher.launch(null)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("酒馆 PNG → JSON 转换器") }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    modifier = Modifier.weight(1f),
                    onClick = { singlePicker.launch(arrayOf("image/png")) }
                ) {
                    Text("选择单张 PNG")
                }
                OutlinedButton(
                    modifier = Modifier.weight(1f),
                    onClick = { batchPicker.launch(arrayOf("image/png")) }
                ) {
                    Text("批量转换")
                }
            }

            Text(
                text = statusMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            errorMessage?.let { err ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (parsedCard != null && activePayload != null) {
                val card = parsedCard!!

                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = activePayload.characterName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(
                                onClick = {},
                                label = { Text("当前规范：${activePayload.spec.label}") }
                            )
                            AssistChip(
                                onClick = {},
                                label = { Text("字段：${activePayload.chunkKeyword}") }
                            )
                        }

                        if (card.hasBothV3AndV2) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = useV3IfAvailable,
                                    onClick = { useV3IfAvailable = true },
                                    label = { Text("导出 V3 (ccv3)") }
                                )
                                FilterChip(
                                    selected = !useV3IfAvailable,
                                    onClick = { useV3IfAvailable = false },
                                    label = { Text("导出 V2 (chara)") }
                                )
                            }
                        }

                        if (activePayload.descriptionPreview.isNotBlank()) {
                            Text(
                                text = "简介预览：${activePayload.descriptionPreview}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val defaultName = PngCardParser.buildSafeJsonFileName(
                                        activePayload,
                                        card.sourceFileName
                                    )
                                    saveJsonLauncher.launch(defaultName)
                                }
                            ) {
                                Text("导出 .json")
                            }
                            OutlinedButton(
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(
                                        ClipData.newPlainText(
                                            activePayload.characterName,
                                            activePayload.prettyJson
                                        )
                                    )
                                    Toast.makeText(context, "已复制格式化 JSON", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("复制 JSON")
                            }
                        }
                    }
                }

                Text(
                    text = "JSON 内容预览",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Text(
                        text = activePayload.prettyJson.take(6000) +
                            if (activePayload.prettyJson.length > 6000) "\n...（完整内容请点击导出或复制）" else "",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier
                            .padding(12.dp)
                            .horizontalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return cursor.getString(idx)
        }
    }
    return null
}
