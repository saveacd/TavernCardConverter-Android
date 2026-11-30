package com.taverncard.converter.parser

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream

class PngCardParserTest {

    private fun buildSyntheticPng(chunks: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        val dataOut = DataOutputStream(out)
        dataOut.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        for ((type, payload) in chunks) {
            val typeBytes = type.toByteArray(StandardCharsets.US_ASCII)
            dataOut.writeInt(payload.size)
            dataOut.write(typeBytes)
            dataOut.write(payload)
            val crc = CRC32().apply {
                update(typeBytes)
                update(payload)
            }.value.toInt()
            dataOut.writeInt(crc)
        }
        val iendType = "IEND".toByteArray(StandardCharsets.US_ASCII)
        dataOut.writeInt(0)
        dataOut.write(iendType)
        dataOut.writeInt(CRC32().apply { update(iendType) }.value.toInt())
        return out.toByteArray()
    }

    private fun textChunk(keyword: String, value: String): Pair<String, ByteArray> {
        val baos = ByteArrayOutputStream()
        baos.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        baos.write(0)
        baos.write(value.toByteArray(StandardCharsets.ISO_8859_1))
        return "tEXt" to baos.toByteArray()
    }

    private fun compressedItxtChunk(keyword: String, value: String): Pair<String, ByteArray> {
        val compressed = ByteArrayOutputStream().also { raw ->
            DeflaterOutputStream(raw).use { it.write(value.toByteArray(StandardCharsets.UTF_8)) }
        }.toByteArray()
        val baos = ByteArrayOutputStream()
        baos.write(keyword.toByteArray(StandardCharsets.ISO_8859_1))
        baos.write(0) // null after keyword
        baos.write(1) // compression flag = 1
        baos.write(0) // compression method = 0 (zlib)
        baos.write(0) // empty language tag
        baos.write(0) // empty translated keyword
        baos.write(compressed)
        return "iTXt" to baos.toByteArray()
    }

    @Test
    fun parsesDualV3AndV2CardWithChineseUtf8() {
        val v2Json = JSONObject().apply {
            put("spec", "chara_card_v2")
            put("spec_version", "2.0")
            put("data", JSONObject().apply {
                put("name", "爱弥斯")
                put("description", "星炬学院的电子幽灵")
            })
        }.toString()

        val v3Json = JSONObject().apply {
            put("spec", "chara_card_v3")
            put("spec_version", "3.0")
            put("data", JSONObject().apply {
                put("name", "爱弥斯 V3")
                put("description", "支持 CCv3 扩展资产的角色卡")
            })
        }.toString()

        val png = buildSyntheticPng(
            listOf(
                textChunk("chara", Base64.getEncoder().encodeToString(v2Json.toByteArray(StandardCharsets.UTF_8))),
                textChunk("ccv3", Base64.getEncoder().encodeToString(v3Json.toByteArray(StandardCharsets.UTF_8)))
            )
        )

        val parsed = PngCardParser.parse(ByteArrayInputStream(png), "aemeath.png")
        assertTrue(parsed.hasBothV3AndV2)
        assertEquals(CardSpec.V3, parsed.defaultPayload.spec)
        assertEquals("爱弥斯 V3", parsed.defaultPayload.characterName)
        assertNotNull(parsed.v2OrV1Payload)
        assertEquals(CardSpec.V2, parsed.v2OrV1Payload!!.spec)
        assertEquals("爱弥斯", parsed.v2OrV1Payload!!.characterName)
    }

    @Test
    fun parsesCompressedItxtCard() {
        val v3Json = JSONObject().apply {
            put("spec", "chara_card_v3")
            put("spec_version", "3.0")
            put("data", JSONObject().apply {
                put("name", "压缩测试角色")
                put("description", "使用 iTXt 压缩块保存")
            })
        }.toString()

        val b64 = Base64.getEncoder().encodeToString(v3Json.toByteArray(StandardCharsets.UTF_8))
        val png = buildSyntheticPng(listOf(compressedItxtChunk("ccv3", b64)))
        val parsed = PngCardParser.parse(ByteArrayInputStream(png), "itxt.png")
        assertEquals(CardSpec.V3, parsed.defaultPayload.spec)
        assertEquals("压缩测试角色", parsed.defaultPayload.characterName)
    }
}
