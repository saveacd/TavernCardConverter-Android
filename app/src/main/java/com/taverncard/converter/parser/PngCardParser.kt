package com.taverncard.converter.parser

import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.InflaterInputStream

enum class CardSpec(val label: String, val fileSuffix: String) {
    V3("V3 (ccv3)", "v3"),
    V2("V2 (chara)", "v2"),
    V1("V1 (chara)", "v1")
}

data class ParsedCardPayload(
    val spec: CardSpec,
    val chunkKeyword: String,
    val characterName: String,
    val descriptionPreview: String,
    val prettyJson: String,
    val rawJson: String
)

data class ParsedPngCard(
    val sourceFileName: String,
    val v3Payload: ParsedCardPayload?,
    val v2OrV1Payload: ParsedCardPayload?
) {
    val defaultPayload: ParsedCardPayload
        get() = v3Payload ?: v2OrV1Payload
            ?: error("PNG 中未包含有效的角色卡数据")

    val hasBothV3AndV2: Boolean
        get() = v3Payload != null && v2OrV1Payload != null
}

object PngCardParser {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47,
        0x0D, 0x0A, 0x1A, 0x0A
    )

    private const val MAX_CHUNK_BYTES = 50 * 1024 * 1024 // 50 MB safety cap

    /**
     * 直接按 PNG 字节流解析 tEXt / zTXt / iTXt 块中的 ccv3 与 chara 数据，
     * 不经过 Bitmap 解码，保证元数据完整无损。
     */
    fun parse(inputStream: InputStream, sourceFileName: String = "character.png"): ParsedPngCard {
        val dataIn = DataInputStream(inputStream)
        val header = ByteArray(8)
        try {
            dataIn.readFully(header)
        } catch (e: EOFException) {
            throw IllegalArgumentException("文件过短，不是有效的 PNG 图片", e)
        }
        if (!header.contentEquals(PNG_SIGNATURE)) {
            throw IllegalArgumentException("文件头校验失败：不是标准 PNG 文件（可能已被转为 JPG/WebP）")
        }

        val extractedChunks = linkedMapOf<String, String>()

        while (true) {
            val length = try {
                dataIn.readInt()
            } catch (_: EOFException) {
                break
            }

            if (length < 0 || length > MAX_CHUNK_BYTES) {
                throw IllegalArgumentException("PNG 数据块长度异常：$length")
            }

            val typeBytes = ByteArray(4)
            dataIn.readFully(typeBytes)
            val chunkType = String(typeBytes, StandardCharsets.US_ASCII)

            val chunkData = ByteArray(length)
            if (length > 0) {
                dataIn.readFully(chunkData)
            }
            // 跳过 4 字节 CRC32
            dataIn.readInt()

            when (chunkType) {
                "tEXt" -> parseTextChunk(chunkData)?.let { (k, v) ->
                    extractedChunks[k.lowercase()] = v
                }
                "zTXt" -> parseZtxtChunk(chunkData)?.let { (k, v) ->
                    extractedChunks[k.lowercase()] = v
                }
                "iTXt" -> parseItxtChunk(chunkData)?.let { (k, v) ->
                    extractedChunks[k.lowercase()] = v
                }
                "IEND" -> break
            }
        }

        val v3Raw = extractedChunks["ccv3"]
        val charaRaw = extractedChunks["chara"]

        val v3Payload = v3Raw?.let { decodeToPayload(it, "ccv3", forceV3 = true) }
        val charaPayload = charaRaw?.let { decodeToPayload(it, "chara", forceV3 = false) }

        if (v3Payload == null && charaPayload == null) {
            throw IllegalArgumentException(
                "未在 PNG 中找到 ccv3 或 chara 元数据。请确认原图未被微信/QQ/相册压缩或二次保存。"
            )
        }

        return ParsedPngCard(
            sourceFileName = sourceFileName,
            v3Payload = v3Payload,
            v2OrV1Payload = charaPayload
        )
    }

    private fun parseTextChunk(data: ByteArray): Pair<String, String>? {
        val nullIndex = data.indexOf(0.toByte())
        if (nullIndex <= 0) return null
        val keyword = String(data, 0, nullIndex, StandardCharsets.ISO_8859_1)
        val text = String(data, nullIndex + 1, data.size - nullIndex - 1, StandardCharsets.ISO_8859_1)
        return keyword to text
    }

    private fun parseZtxtChunk(data: ByteArray): Pair<String, String>? {
        val nullIndex = data.indexOf(0.toByte())
        if (nullIndex <= 0 || nullIndex + 2 > data.size) return null
        val keyword = String(data, 0, nullIndex, StandardCharsets.ISO_8859_1)
        val compressionMethod = data[nullIndex + 1].toInt() and 0xFF
        if (compressionMethod != 0) return null
        val compressed = data.copyOfRange(nullIndex + 2, data.size)
        val inflated = inflateZlib(compressed)
        return keyword to String(inflated, StandardCharsets.ISO_8859_1)
    }

    private fun parseItxtChunk(data: ByteArray): Pair<String, String>? {
        val keywordEnd = data.indexOf(0.toByte())
        if (keywordEnd <= 0 || keywordEnd + 3 >= data.size) return null
        val keyword = String(data, 0, keywordEnd, StandardCharsets.ISO_8859_1)
        val compressionFlag = data[keywordEnd + 1].toInt() and 0xFF
        val compressionMethod = data[keywordEnd + 2].toInt() and 0xFF

        // 跳过 languageTag\0 和 translatedKeyword\0
        var cursor = keywordEnd + 3
        val langEnd = indexOfZero(data, cursor)
        if (langEnd < 0) return null
        cursor = langEnd + 1
        val translatedEnd = indexOfZero(data, cursor)
        if (translatedEnd < 0) return null
        cursor = translatedEnd + 1

        val payloadBytes = data.copyOfRange(cursor, data.size)
        val finalBytes = if (compressionFlag == 1) {
            if (compressionMethod != 0) return null
            inflateZlib(payloadBytes)
        } else {
            payloadBytes
        }
        return keyword to String(finalBytes, StandardCharsets.UTF_8)
    }

    private fun indexOfZero(data: ByteArray, start: Int): Int {
        for (i in start until data.size) {
            if (data[i] == 0.toByte()) return i
        }
        return -1
    }

    private fun inflateZlib(compressed: ByteArray): ByteArray {
        return InflaterInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
    }

    private fun decodeToPayload(
        rawValue: String,
        keyword: String,
        forceV3: Boolean
    ): ParsedCardPayload {
        val trimmed = rawValue.trim()
        val jsonText = if (trimmed.startsWith("{")) {
            trimmed
        } else {
            val cleanedBase64 = trimmed.replace("\\s+".toRegex(), "")
            val decodedBytes = try {
                Base64.getDecoder().decode(cleanedBase64)
            } catch (_: IllegalArgumentException) {
                Base64.getMimeDecoder().decode(cleanedBase64)
            }
            String(decodedBytes, StandardCharsets.UTF_8)
        }

        val jsonObject = JSONObject(jsonText)
        val specString = jsonObject.optString("spec", "")
        val detectedSpec = when {
            forceV3 || specString.equals("chara_card_v3", ignoreCase = true) -> CardSpec.V3
            specString.equals("chara_card_v2", ignoreCase = true) || jsonObject.has("data") -> CardSpec.V2
            else -> CardSpec.V1
        }

        val dataObj = jsonObject.optJSONObject("data")
        val name = (dataObj?.optString("name", "")?.takeIf { it.isNotBlank() }
            ?: jsonObject.optString("name", "").takeIf { it.isNotBlank() }
            ?: "未命名角色").trim()

        val description = (dataObj?.optString("description", "")?.takeIf { it.isNotBlank() }
            ?: jsonObject.optString("description", "")).trim()

        val pretty = jsonObject.toString(2)

        return ParsedCardPayload(
            spec = detectedSpec,
            chunkKeyword = keyword,
            characterName = name,
            descriptionPreview = description.take(240),
            prettyJson = pretty,
            rawJson = jsonText
        )
    }

    fun buildSafeJsonFileName(payload: ParsedCardPayload, fallbackBaseName: String): String {
        val base = payload.characterName
            .ifBlank { fallbackBaseName.removeSuffix(".png").removeSuffix(".PNG") }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifBlank { "character" }
        return "${base}_${payload.spec.fileSuffix}.json"
    }
}
