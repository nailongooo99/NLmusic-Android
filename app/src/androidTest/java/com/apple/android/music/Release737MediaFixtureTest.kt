package com.apple.android.music

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Uses only self-generated silent WAV fixtures; no catalog service, entitlement, or external recording. */
@RunWith(AndroidJUnit4::class)
class Release737MediaFixtureTest {
    private fun wave(file: File, seconds: Int) {
        val size = seconds * 8_000 * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
        header.putInt(16).putShort(1.toShort()).putShort(1.toShort()).putInt(8_000).putInt(16_000)
        header.putShort(2.toShort()).putShort(16.toShort()).put("data".toByteArray()).putInt(size)
        file.outputStream().use { out -> out.write(header.array()); out.write(ByteArray(size)) }
    }
    @Test fun generatedFullAndKnownPreviewDurations() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val directory = File(context.cacheDir, "playback-recovery").apply { mkdirs() }
        for (seconds in listOf(6, 24, 44)) {
            val file = File.createTempFile("fixture-", ".wav", directory)
            try {
                wave(file, seconds)
                val song = MusicTrack("test-$seconds", "Own fixture", "Test", Platform.QQ,
                    playableUri = PlaybackRecoveryFiles.uri(context, file), duration = 180_000L)
                assertEquals(SourceMediaCheck.Result.PREVIEW, SourceMediaCheck.check(context, song))
                assertEquals(SourceMediaCheck.Result.FULL, SourceMediaCheck.check(context, song.copy(duration = seconds * 1000L)))
            } finally { file.delete() }
        }
    }
}
