package com.qingsr.app

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.InflaterInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 纯 JVM 单测（不依赖 Robolectric）：分块打包、2× 下采样、流式 PNG、计划校验。
 * 像素期望值与 Mochi v2.0.4 的 SuperResolutionTest 一致。
 */
class SuperResolutionTest {

    private fun argb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun corePackingUsesNchwChannelsAndExactOffsets() {
        val tileW = 8
        val tileH = 8
        val plane = tileW * tileH
        val tensor = FloatArray(plane * 3)
        // 位置 (3,4) 放唯一已知颜色，其余像素放不可混淆的颜色
        val p = 4 * tileW + 3
        tensor[p] = 0.2f
        tensor[plane + p] = 0.4f
        tensor[2 * plane + p] = 0.8f

        val out = IntArray(16)
        SuperResolutionMath.writeCorePixels(
            outputFloat = tensor,
            modelTileW = tileW,
            modelTileH = tileH,
            coreModelX = 3,
            coreModelY = 4,
            coreW = 1,
            coreH = 1,
            targetScale = 4,
            dest = out,
            destOffset = 0,
            destStride = 4,
        )
        assertEquals(argb(51, 102, 204), out[0])
    }

    @Test
    fun scale2AveragesTwoByTwoModelOutputForAntialiasing() {
        val tileW = 8
        val tileH = 8
        val plane = tileW * tileH
        val tensor = FloatArray(plane * 3)
        val indices = listOf(2, 3, 2 + tileW, 3 + tileW, 2 + 2 * tileW, 3 + 2 * tileW, 2 + 3 * tileW, 3 + 3 * tileW)
        indices.forEach { i ->
            tensor[i] = 0f
            tensor[plane + i] = 0.5f
            tensor[2 * plane + i] = 1f
        }
        tensor[2] = 1f
        tensor[2 + 2 * tileW] = 1f
        for (yy in 0 until 4) {
            for (xx in 4 until 6) {
                val i = yy * tileW + xx
                tensor[i] = 1f
                tensor[plane + i] = 0.5f
                tensor[2 * plane + i] = 1f
            }
        }
        val out = IntArray(4)
        SuperResolutionMath.writeCorePixels(
            outputFloat = tensor,
            modelTileW = tileW,
            modelTileH = tileH,
            coreModelX = 2,
            coreModelY = 0,
            coreW = 1,
            coreH = 1,
            targetScale = 2,
            dest = out,
            destOffset = 0,
            destStride = 2,
        )
        assertEquals(argb(64, 128, 255), out[0])
        assertEquals(argb(255, 128, 255), out[1])
        assertEquals(argb(64, 128, 255), out[2])
    }

    @Test
    fun streamingPngDecodesBackWithExactPixels() {
        val width = 37
        val height = 19
        val source = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            argb((x * 7) % 256, (y * 13) % 256, (x * y) % 256)
        }
        val bytes = ByteArrayOutputStream()
        PngStreamWriter(bytes, width, height).use { writer ->
            for (y in 0 until height) writer.writeRowArgb(source, y * width)
            writer.finish()
        }

        // Android 单测 classpath 没有 javax.imageio，手动解析 PNG：
        // 校验签名与 IHDR 尺寸，拼接 IDAT 后 zlib 解压，按 filter=0 的 RGBA 行还原像素。
        val png = bytes.toByteArray()
        val signature = byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10)
        assertTrue(png.copyOfRange(0, 8).contentEquals(signature))

        fun intAt(offset: Int): Int =
            ((png[offset].toInt() and 0xFF) shl 24) or
                ((png[offset + 1].toInt() and 0xFF) shl 16) or
                ((png[offset + 2].toInt() and 0xFF) shl 8) or
                (png[offset + 3].toInt() and 0xFF)

        val idat = ByteArrayOutputStream()
        var pos = 8
        var sawIend = false
        while (pos + 8 <= png.size) {
            val length = intAt(pos)
            val type = String(png, pos + 4, 4, Charsets.US_ASCII)
            when (type) {
                "IHDR" -> {
                    assertEquals(width, intAt(pos + 8))
                    assertEquals(height, intAt(pos + 12))
                    assertEquals(8, png[pos + 16].toInt()) // bit depth
                    assertEquals(6, png[pos + 17].toInt()) // RGBA
                }
                "IDAT" -> idat.write(png, pos + 8, length)
                "IEND" -> sawIend = true
            }
            pos += 12 + length // 长度字段 + 类型 + 数据 + CRC
        }
        assertTrue(sawIend)

        val raw = InflaterInputStream(ByteArrayInputStream(idat.toByteArray())).readBytes()
        val stride = 1 + width * 4
        assertEquals(stride * height, raw.size)
        for (y in 0 until height) {
            assertEquals(0, raw[y * stride].toInt()) // 每行 filter 类型为 0
            for (x in 0 until width) {
                val p = y * stride + 1 + x * 4
                val r = raw[p].toInt() and 0xFF
                val g = raw[p + 1].toInt() and 0xFF
                val b = raw[p + 2].toInt() and 0xFF
                val a = raw[p + 3].toInt() and 0xFF
                assertEquals(source[y * width + x], (a shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
    }

    @Test
    fun planGuardProtectsHugeOutputsAndJpgCap() {
        assertNull(SuperResolutionMath.validatePlan(4000, 3000, 2))
        assertNull(SuperResolutionMath.validatePlan(400, 300, 4))
        assertEquals(6, SuperResolutionMath.totalBlocks(400, 300))

        val blocked = SuperResolutionMath.validatePlan(4000, 3000, 4)
        assertTrue(blocked != null && blocked.contains("上限"))

        // 3500×3000 的 2× 输出 7000×6000 = 4200 万像素：PNG 放行，JPG 拦截
        assertNull(SuperResolutionMath.validatePlan(3500, 3000, 2, SrFormat.PNG))
        val jpgBlocked = SuperResolutionMath.validatePlan(3500, 3000, 2, SrFormat.JPG)
        assertTrue(jpgBlocked != null && jpgBlocked.contains("JPG"))

        assertTrue(SuperResolutionMath.validatePlan(100, 100, 3) != null)
        assertTrue(SuperResolutionMath.validatePlan(0, 100, 2) != null)
    }

    @Test
    fun outputFileNamingCarriesModeAndScale() {
        // 命名规则在引擎内部，这里只验证 cleanBaseName 的清洗行为
        assertEquals("my photo", ImageSupport.cleanBaseName("my photo.jpg"))
        assertEquals("a_b_c", ImageSupport.cleanBaseName("a/b:c.png"))
        assertEquals("image", ImageSupport.cleanBaseName(".png"))
    }
}
