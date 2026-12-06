package com.linguahub.interpreter.offline

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Remaps legacy May-2026 AngelSlim HY-MT1.5 `STQ1_0` GGUF enum IDs (`general.file_type` 41 -> 42,
 * tensor `ggml_type` 42 -> 43) in place so `llama.cpp` PR #22836 loads the model without offset errors.
 */
object HyMtGgufNormalizer {

    private const val GGUF_MAGIC = "GGUF"
    private const val GGUF_VERSION_3 = 3
    private const val LEGACY_FILE_TYPE = 41
    private const val MODERN_FILE_TYPE = 42
    private const val LEGACY_STQ1_TENSOR_TYPE = 42
    private const val MODERN_STQ1_TENSOR_TYPE = 43

    fun hasGgufHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 24L) return false
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                String(magic, Charsets.US_ASCII) == GGUF_MAGIC
            }
        } catch (_: Exception) {
            false
        }
    }

    fun normalize(file: File): Boolean {
        if (!file.isFile || file.length() < 24L) return false

        var ftypePos: Long = -1L
        var ftypeVal: Int = -1
        var generalName = ""
        var generalArch = ""
        val tensorTypePositions = mutableListOf<Long>()

        RandomAccessFile(file, "r").use { raf ->
            val magic = ByteArray(4)
            raf.readFully(magic)
            if (String(magic, Charsets.US_ASCII) != GGUF_MAGIC) return false

            val version = readU32Le(raf)
            if (version != GGUF_VERSION_3) return false

            val nTensors = readU64Le(raf)
            val nKv = readU64Le(raf)

            for (i in 0L until nKv) {
                val key = readGgufString(raf, keep = true)
                val valType = readU32Le(raf)
                if (key == "general.file_type" && (valType == 4 || valType == 5)) {
                    ftypePos = raf.filePointer
                    ftypeVal = readU32Le(raf)
                } else if (key == "general.name" && valType == 8) {
                    generalName = readGgufString(raf, keep = true)
                } else if (key == "general.architecture" && valType == 8) {
                    generalArch = readGgufString(raf, keep = true)
                } else {
                    skipGgufValue(raf, valType)
                }
            }

            if (ftypeVal != LEGACY_FILE_TYPE) return false
            if (!generalName.contains("Sherry") && generalArch != "hunyuan-dense") {
                return false
            }

            for (i in 0L until nTensors) {
                readGgufString(raf, keep = false)
                val nDims = readU32Le(raf)
                raf.seek(raf.filePointer + nDims.toLong() * 8L)
                val typePos = raf.filePointer
                val ggmlType = readU32Le(raf)
                raf.seek(raf.filePointer + 8L) // skip tensor offset u64
                if (ggmlType == LEGACY_STQ1_TENSOR_TYPE) {
                    tensorTypePositions.add(typePos)
                }
            }
        }

        if (ftypePos < 0L || tensorTypePositions.isEmpty()) return false

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(ftypePos)
            raf.write(u32LeBytes(MODERN_FILE_TYPE))
            val modernTensorBytes = u32LeBytes(MODERN_STQ1_TENSOR_TYPE)
            for (pos in tensorTypePositions) {
                raf.seek(pos)
                raf.write(modernTensorBytes)
            }
        }
        return true
    }

    private fun readU32Le(raf: RandomAccessFile): Int {
        val buf = ByteArray(4)
        raf.readFully(buf)
        return ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).int
    }

    private fun readU64Le(raf: RandomAccessFile): Long {
        val buf = ByteArray(8)
        raf.readFully(buf)
        return ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN).long
    }

    private fun u32LeBytes(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array()

    private fun readGgufString(raf: RandomAccessFile, keep: Boolean): String {
        val len = readU64Le(raf)
        if (!keep || len > 65_536L) {
            raf.seek(raf.filePointer + len)
            return ""
        }
        val bytes = ByteArray(len.toInt())
        raf.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun skipGgufValue(raf: RandomAccessFile, valueType: Int) {
        when (valueType) {
            0, 1, 7 -> raf.seek(raf.filePointer + 1L)
            2, 3 -> raf.seek(raf.filePointer + 2L)
            4, 5, 6 -> raf.seek(raf.filePointer + 4L)
            10, 11, 12 -> raf.seek(raf.filePointer + 8L)
            8 -> readGgufString(raf, keep = false)
            9 -> {
                val elemType = readU32Le(raf)
                val count = readU64Le(raf)
                for (i in 0L until count) {
                    skipGgufValue(raf, elemType)
                }
            }
            else -> throw IllegalStateException("Unsupported GGUF metadata value type: $valueType")
        }
    }
}
