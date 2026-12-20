package io.legado.app.domain.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavProgressEmissionGateTest {

    @Test
    fun `emits stage changes first bytes every percent and completion`() {
        val gate = WebDavProgressEmissionGate()

        assertTrue(gate.shouldEmit(WebDavBackupStage.PREPARING, 1, 0L, 0L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 0L, 1000L))
        assertFalse(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 1L, 1000L))
        assertFalse(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 9L, 1000L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 10L, 1000L))
        assertFalse(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 15L, 1000L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 1000L, 1000L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.VERIFYING, 1, 1000L, 1000L))
    }

    @Test
    fun `retry attempt change and total becoming known always emit`() {
        val gate = WebDavProgressEmissionGate()
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 0L, 0L))
        assertFalse(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 8192L, 0L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 1, 8192L, 6_000_000L))
        assertTrue(gate.shouldEmit(WebDavBackupStage.UPLOADING, 2, 8192L, 6_000_000L))
    }

    @Test
    fun `unknown total falls back to 64k chunks`() {
        val gate = WebDavProgressEmissionGate()
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 0L, 0L))
        assertFalse(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 8192L, 0L))
        assertFalse(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 65_535L, 0L))
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 65_536L, 0L))
    }

    @Test
    fun `restore emits every one percent and all restore stages`() {
        val gate = WebDavProgressEmissionGate()
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 0L, 2_000_000L))
        assertFalse(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 8_192L, 2_000_000L))
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Downloading, 1, 20_000L, 2_000_000L))
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Restoring, 1, 2_000_000L, 2_000_000L))
        assertTrue(gate.shouldEmit(WebDavRestoreStage.Finishing, 1, 2_000_000L, 2_000_000L))
    }
}
