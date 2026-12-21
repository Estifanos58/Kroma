package com.example

import com.example.platform.media.MediaInspectorAndImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

class MediaImportLimitsTest {

    @Test
    fun copyStreamWithByteLimit_acceptsValidPayloadAndReportsActualSize() {
        val dest = File.createTempFile("kroma_import_ok_", ".bin")
        try {
            val payload = ByteArray(4096) { 0x2A }
            val result = MediaInspectorAndImporter.copyStreamWithByteLimit(
                input = ByteArrayInputStream(payload),
                destFile = dest,
                maxBytes = 8192L,
            )
            assertTrue(result.isSuccess)
            assertEquals(4096L, result.getOrThrow())
            assertEquals(4096L, dest.length())
        } finally {
            dest.delete()
        }
    }

    @Test
    fun copyStreamWithByteLimit_abortsOversizedStreamAndDeletesPartialFile() {
        val dest = File.createTempFile("kroma_import_big_", ".bin")
        try {
            val payload = ByteArray(100_000) { 0x7F }
            val result = MediaInspectorAndImporter.copyStreamWithByteLimit(
                input = ByteArrayInputStream(payload),
                destFile = dest,
                maxBytes = 32_768L,
            )
            assertTrue(result.isFailure)
            assertFalse(dest.exists())
        } finally {
            dest.delete()
        }
    }

    @Test
    fun copyStreamWithByteLimit_rejectsEmptyStream() {
        val dest = File.createTempFile("kroma_import_empty_", ".bin")
        try {
            val result = MediaInspectorAndImporter.copyStreamWithByteLimit(
                input = ByteArrayInputStream(ByteArray(0)),
                destFile = dest,
                maxBytes = 1024L,
            )
            assertTrue(result.isFailure)
            assertFalse(dest.exists())
        } finally {
            dest.delete()
        }
    }
}
