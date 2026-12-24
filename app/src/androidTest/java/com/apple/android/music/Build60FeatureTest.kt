package com.apple.android.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.AtomicFile
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class Build60FeatureTest {
    @Test fun offsetStoreSurvivesReopenAndBackupRoundTrip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "build60_offset_test_${UUID.randomUUID()}"
        try {
            val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            assertTrue(prefs.edit().putString("alias:wy:fixture", "kg:fixture")
                .putInt("offset:kg:fixture", -350).commit())
            val reopened = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val key = LyricOffsetLookup.exactKey(reopened.all, "wy:fixture", "kg:fixture")
            assertEquals("kg:fixture", key)
            assertEquals(-350, LyricOffsetLookup.value(reopened.all, key, "wy:fixture"))
            val backup = BackupPersonalization.decode(BackupPersonalization.encode(
                PersonalizationBackup(mapOf("lyricPush.protocol" to "LYRIC_INFO",
                    "lyricPush.translation" to true), reopened.all.mapValues { requireNotNull(it.value) })))
            assertEquals(-350, backup.lyricOffsets["offset:kg:fixture"])
            assertEquals(true, backup.preferences["lyricPush.translation"])
            assertTrue(reopened.edit().putInt("offset:kg:fixture", 0).commit())
            assertEquals(0, LyricOffsetLookup.value(reopened.all, key, "wy:fixture"))
        } finally { context.deleteSharedPreferences(name) }
    }

    @Test fun invalidDownloadDoesNotReplaceLastValidImage() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = AtomicFile(File(context.cacheDir, "build60-fixture-${UUID.randomUUID()}.png"))
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        try {
            val png = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            assertNotNull(DonationQrCache.storeValidated(file, png))
            val bytes = file.readFully()
            assertNull(DonationQrCache.storeValidated(file, "invalid HTTP image".toByteArray()))
            assertArrayEquals(bytes, file.readFully())
            assertNull(DonationQrCache.storeValidated(file, ByteArray(2_000_001)))
            assertArrayEquals(bytes, file.readFully())
        } finally { image.recycle(); file.delete() }
    }

    @Test fun pushDefaultsOffsetFieldsAndTranslationPriority() {
        val setting = LyricPushPreferences()
        assertEquals(LyricPushProtocol.LYRIC_INFO, setting.protocol)
        assertTrue(setting.colorOs && setting.translation)
        assertFalse(setting.romanization || setting.preferTranslation)
        val track = MusicTrack("fixture", "Test track", "Test artist", Platform.KUGOU, duration = 10_000)
        val lines = listOf(
            LyricLine(1000, "test", listOf(LyricWord("test", 1000, 500)), "测试", "test-roman"),
            LyricLine(3000, "next"))
        val doc = requireNotNull(LyricPushDocument.build(track, 10_000, lines, -1500,
            setting.copy(romanization = true), "kg:fixture"))
        assertEquals(0L, doc.lines.first().begin)
        assertEquals(0L, doc.lines.first().words.first().begin)
        val info = JSONObject(LyricPushDocument.info(doc, true))
        assertTrue(info.getString("lyric").contains("[00:00.000]test"))
        assertTrue(info.getString("rawLyric").contains("<00:00.000>test"))
        assertTrue(info.getString("translationLyric").contains("测试"))
        assertTrue(info.getString("roma").contains("test-roman"))
        assertEquals("com.apple.android.music", info.getString("provider"))
        val standard = JSONObject(LyricPushDocument.info(doc, false))
        assertTrue(standard.has("translation")); assertFalse(standard.has("translationLyric"))
        val preferred = requireNotNull(LyricPushDocument.build(track, 10_000, lines, 100,
            setting.copy(preferTranslation = true), "kg:fixture"))
        assertEquals("测试", preferred.lines.first().text)
        assertTrue(preferred.lines.first().words.isEmpty())
        assertEquals(1100L, preferred.lines.first().begin)
        assertEquals("next", preferred.lines.last().text)
        assertEquals(1000L, lines.first().startMs)
    }
}
