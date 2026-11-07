package com.qingledger.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class MediaTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun importedImageSurvivesSourceDeletionAndZipBackupRestoresBytes() {
        val png = ByteArrayOutputStream()
        Bitmap.createBitmap(20, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.GREEN); compress(Bitmap.CompressFormat.PNG, 100, png); recycle() }
        val bytes = png.toByteArray()
        val uri = requireNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ledger-test-${UUID.randomUUID()}.png"); put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        }))
        var imported: Attachment? = null
        var restored: Attachment? = null
        try {
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            imported = LocalMedia.import(context, uri)
            context.contentResolver.delete(uri, null, null)
            assertArrayEquals(bytes, LocalMedia.file(context, imported).readBytes())
            assertNotNull(LocalMedia.thumbnail(context, imported))
            val entry = Entry(cents = 2500, income = false, category = "餐饮", day = "2026-10-06", note = "一起吃饭", attachments = AttachmentCodec.encode(listOf(imported)))
            val backup = Backup(listOf(entry), emptyList())
            val output = ByteArrayOutputStream(); MediaBackup.write(context, backup, output)
            val decoded = MediaBackup.read(context, ByteArrayInputStream(output.toByteArray()))
            restored = decoded.entries.single().media.single()
            assertNotEquals(imported.file, restored.file)
            assertArrayEquals(bytes, LocalMedia.file(context, restored).readBytes())
            assertEquals("一起吃饭", decoded.entries.single().note)
            assertEquals(2500L, decoded.entries.single().cents)
            assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup)))
        } finally {
            runCatching { context.contentResolver.delete(uri, null, null) }
            imported?.let { LocalMedia.file(context, it).delete() }; restored?.let { LocalMedia.file(context, it).delete() }
        }
    }
    @Test fun unsafeOrMissingAttachmentArchivesAreRejectedAndLegacyJsonLoads() {
        val zip = ByteArrayOutputStream()
        ZipOutputStream(zip).use { it.putNextEntry(ZipEntry("media/../../bad.media")); it.write(byteArrayOf(1)); it.closeEntry() }
        assertTrue(runCatching { MediaBackup.read(context, ByteArrayInputStream(zip.toByteArray())) }.isFailure)
        val entry = Entry(cents = 100, income = false, category = "其他", day = "2026-10-06", attachments = AttachmentCodec.encode(listOf(Attachment("${UUID.randomUUID()}.media", "image/png"))))
        val broken = ByteArrayOutputStream()
        ZipOutputStream(broken).use { it.putNextEntry(ZipEntry("ledger.json")); it.write(BackupCodec.encode(Backup(listOf(entry), emptyList())).toByteArray()); it.closeEntry() }
        assertTrue(runCatching { MediaBackup.read(context, ByteArrayInputStream(broken.toByteArray())) }.isFailure)
        assertTrue(runCatching { AttachmentCodec.decode("[{\"file\":\"../bad\",\"mime\":\"image/png\"}]") }.isFailure)
        val legacy = Backup(listOf(entry.copy(attachments = "[]")), emptyList())
        assertEquals(legacy, MediaBackup.read(context, ByteArrayInputStream(BackupCodec.encode(legacy).toByteArray())))
    }
}
