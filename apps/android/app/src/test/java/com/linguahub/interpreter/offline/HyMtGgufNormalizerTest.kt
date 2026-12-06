package com.linguahub.interpreter.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

class HyMtGgufNormalizerTest {

    @Test
    fun normalizesLegacyStq1HeaderIdempotently() {
        val dir = Files.createTempDirectory("hymt-gguf-test").toFile()
        try {
            val file = File(dir, "test.gguf")
            val out = ByteArrayOutputStream()

            fun writeU32(v: Int) {
                out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
            }

            fun writeU64(v: Long) {
                out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
            }

            fun writeStr(s: String) {
                val bytes = s.toByteArray(Charsets.UTF_8)
                writeU64(bytes.size.toLong())
                out.write(bytes)
            }

            out.write("GGUF".toByteArray(Charsets.US_ASCII))
            writeU32(3) // version
            writeU64(3L) // n_tensors
            writeU64(3L) // n_kv

            // kv 1: general.architecture = "hunyuan-dense"
            writeStr("general.architecture")
            writeU32(8)
            writeStr("hunyuan-dense")

            // kv 2: general.name = "MT1.5 Sherry Stride16"
            writeStr("general.name")
            writeU32(8)
            writeStr("MT1.5 Sherry Stride16")

            // kv 3: general.file_type = 41
            writeStr("general.file_type")
            writeU32(4)
            val ftypeOffset = out.size()
            writeU32(41)

            // tensor 0: type 0
            writeStr("output_norm.weight")
            writeU32(1)
            writeU64(2048L)
            val t0Offset = out.size()
            writeU32(0)
            writeU64(0L)

            // tensor 1: type 14
            writeStr("token_embd.weight")
            writeU32(2)
            writeU64(2048L)
            writeU64(1000L)
            val t1Offset = out.size()
            writeU32(14)
            writeU64(8192L)

            // tensor 2: type 42 (legacy STQ1_0)
            writeStr("blk.0.attn_k.weight")
            writeU32(2)
            writeU64(2048L)
            writeU64(512L)
            val t2Offset = out.size()
            writeU32(42)
            writeU64(202982432L)

            file.writeBytes(out.toByteArray())

            assertTrue(HyMtGgufNormalizer.hasGgufHeader(file))
            assertTrue(HyMtGgufNormalizer.normalize(file))

            val patched = file.readBytes()
            fun readU32(off: Int): Int =
                ByteBuffer.wrap(patched, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

            assertEquals(42, readU32(ftypeOffset))
            assertEquals(0, readU32(t0Offset))
            assertEquals(14, readU32(t1Offset))
            assertEquals(43, readU32(t2Offset))

            // Second call must be a no-op
            assertFalse(HyMtGgufNormalizer.normalize(file))
        } finally {
            dir.deleteRecursively()
        }
    }
}
