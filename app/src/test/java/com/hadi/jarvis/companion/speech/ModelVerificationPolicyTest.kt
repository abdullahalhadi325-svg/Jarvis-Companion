package com.hadi.jarvis.companion.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelVerificationPolicyTest {

    @Test
    fun `sha256 mismatch deletes part file and does not create target`() {
        val tempDir = createTempDirCompat("sha-mismatch")
        try {
            val partFile = File(tempDir, "model.onnx.part").apply {
                writeText("hello-jarvis-model")
            }
            val targetFile = File(tempDir, "model.onnx")
            val wrongSha = "0".repeat(64)

            val outcome = ModelVerificationPolicy.finalizePartFile(
                partFile = partFile,
                targetFile = targetFile,
                expectedSha256 = wrongSha,
            )

            assertTrue(outcome is VerificationOutcome.Mismatch)
            assertTrue("Part file must be kept on mismatch for resume (audit P0)", partFile.exists())
            assertFalse("Target file must not be created on mismatch", targetFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `sha256 match atomically promotes part file to target`() {
        val tempDir = createTempDirCompat("sha-match")
        try {
            val partFile = File(tempDir, "model.onnx.part").apply {
                writeText("verified-payload")
            }
            val targetFile = File(tempDir, "model.onnx")
            val actualSha = ModelVerificationPolicy.computeSha256(partFile)

            val outcome = ModelVerificationPolicy.finalizePartFile(
                partFile = partFile,
                targetFile = targetFile,
                expectedSha256 = actualSha.uppercase(),
            )

            assertEquals(VerificationOutcome.Verified(actualSha), outcome)
            assertFalse(partFile.exists())
            assertTrue(targetFile.exists())
            assertEquals("verified-payload", targetFile.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `null sha256 returns unverified hash and promotes part file`() {
        val tempDir = createTempDirCompat("sha-null")
        try {
            val partFile = File(tempDir, "model.onnx.part").apply {
                writeText("unpinned-payload")
            }
            val targetFile = File(tempDir, "model.onnx")
            val actualSha = ModelVerificationPolicy.computeSha256(partFile)

            val outcome = ModelVerificationPolicy.finalizePartFile(
                partFile = partFile,
                targetFile = targetFile,
                expectedSha256 = null,
            )

            assertEquals(VerificationOutcome.Unverified(actualSha), outcome)
            assertFalse(partFile.exists())
            assertTrue(targetFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `storage space check enforces model size plus 500 MB margin`() {
        val margin = ModelVerificationPolicy.FREE_SPACE_MARGIN_BYTES
        val modelSize = 120L * 1024L * 1024L
        val exactRequired = modelSize + margin

        val okResult = ModelVerificationPolicy.checkFreeSpace(
            availableBytes = exactRequired,
            expectedSizeBytes = modelSize,
        )
        assertTrue(okResult.allowed)
        assertEquals(exactRequired, okResult.requiredBytes)

        val shortResult = ModelVerificationPolicy.checkFreeSpace(
            availableBytes = exactRequired - 1L,
            expectedSizeBytes = modelSize,
        )
        assertFalse(shortResult.allowed)
        assertTrue(shortResult.reason!!.contains("Insufficient storage"))

        val nullSizeOk = ModelVerificationPolicy.checkFreeSpace(
            availableBytes = margin,
            expectedSizeBytes = null,
        )
        assertTrue(nullSizeOk.allowed)
        assertEquals(margin, nullSizeOk.requiredBytes)

        val nullSizeShort = ModelVerificationPolicy.checkFreeSpace(
            availableBytes = margin - 1L,
            expectedSizeBytes = null,
        )
        assertFalse(nullSizeShort.allowed)
    }

    private fun createTempDirCompat(prefix: String): File {
        return File(System.getProperty("java.io.tmpdir"), "$prefix-${System.nanoTime()}").apply {
            mkdirs()
        }
    }
}
