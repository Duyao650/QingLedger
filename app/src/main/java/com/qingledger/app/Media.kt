package com.qingledger.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.ThumbnailUtils
import android.net.Uri
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class Attachment(val file: String, val mime: String) {
    val video: Boolean get() = mime.startsWith("video/")
}
object AttachmentCodec {
    fun encode(items: List<Attachment>): String = JSONArray().apply { items.forEach { put(JSONObject().put("file", it.file).put("mime", it.mime)) } }.toString()
    fun decode(value: String): List<Attachment> {
        val array = JSONArray(value); require(array.length() <= 6)
        return (0 until array.length()).map { i ->
            val item = array.getJSONObject(i); val file = item.getString("file"); val mime = item.getString("mime")
            require(file.matches(Regex("[a-f0-9-]{36}\\.media")) && (mime.startsWith("image/") || mime.startsWith("video/")) && mime.length <= 100)
            Attachment(file, mime)
        }.also { require(it.map(Attachment::file).distinct().size == it.size) }
    }
}
val Entry.media: List<Attachment> get() = AttachmentCodec.decode(attachments)
object LocalMedia {
    fun file(context: Context, item: Attachment): File {
        AttachmentCodec.decode(AttachmentCodec.encode(listOf(item)))
        return File(File(context.filesDir, "media").apply { mkdirs() }, item.file)
    }
    fun import(context: Context, uri: Uri): Attachment {
        val mime = context.contentResolver.getType(uri).orEmpty()
        require(mime.startsWith("image/") || mime.startsWith("video/")) { "请选择图片或视频" }
        val item = Attachment("${UUID.randomUUID()}.media", mime)
        val target = file(context, item)
        try {
            context.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "无法读取附件" }
                target.outputStream().use { output -> copyLimited(input, output, if (item.video) 100L * 1024 * 1024 else 20L * 1024 * 1024) }
            }
            require(target.length() > 0) { "附件为空" }
            return item
        } catch (e: Exception) { target.delete(); throw e }
    }
    fun thumbnail(context: Context, item: Attachment, size: Int = 1024): Bitmap? {
        val path = file(context, item).absolutePath
        if (item.video) return ThumbnailUtils.createVideoThumbnail(path, MediaStore.Video.Thumbnails.MINI_KIND)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > size * 2 || bounds.outHeight / sample > size * 2) sample *= 2
        val bitmap = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val orientation = runCatching { ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply { when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { postRotate(90f); postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { postRotate(270f); postScale(-1f, 1f) }
        } }
        return if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also { if (it !== bitmap) bitmap.recycle() }
    }
}
private fun copyLimited(input: InputStream, output: OutputStream, limit: Long): Long {
    val buffer = ByteArray(64 * 1024); var total = 0L
    while (true) {
        val count = input.read(buffer); if (count == -1) return total
        total += count; require(total <= limit) { "附件超过大小限制" }
        output.write(buffer, 0, count)
    }
}
// ZIP streams videos without loading their entire contents into memory. Older JSON backups remain readable.
object MediaBackup {
    fun write(context: Context, backup: Backup, output: OutputStream) {
        val json = BackupCodec.encode(backup).toByteArray(Charsets.UTF_8)
        val attachments = backup.entries.flatMap { it.media }.distinctBy { it.file }
        require(json.size <= 64 * 1024 * 1024 && attachments.sumOf { LocalMedia.file(context, it).length() } + json.size <= 2L * 1024 * 1024 * 1024) { "备份超过 2GB，请分批保存附件" }
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("ledger.json")); zip.write(json); zip.closeEntry()
            attachments.forEach { item ->
                val file = LocalMedia.file(context, item); require(file.isFile) { "附件文件缺失" }
                zip.putNextEntry(ZipEntry("media/${item.file}")); file.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
    }
    fun read(context: Context, input: InputStream): Backup {
        val stream = PushbackInputStream(input.buffered(), 4)
        val prefix = ByteArray(4); val count = stream.read(prefix); if (count > 0) stream.unread(prefix, 0, count)
        if (count < 2 || prefix[0] != 80.toByte() || prefix[1] != 75.toByte()) {
            val output = java.io.ByteArrayOutputStream(); copyLimited(stream, output, 20L * 1024 * 1024)
            return BackupCodec.decode(output.toString("UTF-8")).also { require(it.entries.all { e -> e.media.isEmpty() }) { "带附件的备份请使用 ZIP 文件" } }
        }
        val stage = File(context.cacheDir, "restore-${UUID.randomUUID()}").apply { mkdirs() }
        val imported = mutableListOf<Attachment>()
        try {
            var json: String? = null; var total = 0L; val names = mutableSetOf<String>()
            ZipInputStream(stream).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    require(!entry.isDirectory && names.add(entry.name)) { "备份文件结构不正确" }
                    if (entry.name == "ledger.json") {
                        val output = java.io.ByteArrayOutputStream(); total += copyLimited(zip, output, 64L * 1024 * 1024); json = output.toString("UTF-8")
                    } else {
                        val name = entry.name.removePrefix("media/")
                        require(entry.name == "media/$name" && name.matches(Regex("[a-f0-9-]{36}\\.media")))
                        File(stage, name).outputStream().use { total += copyLimited(zip, it, 100L * 1024 * 1024) }
                    }
                    require(total <= 2L * 1024 * 1024 * 1024 && names.size <= 100_001) { "备份过大" }
                    zip.closeEntry()
                }
            }
            val backup = BackupCodec.decode(requireNotNull(json) { "缺少账本数据" })
            val attachments = backup.entries.flatMap { it.media }.distinctBy { it.file }
            require(names == (attachments.map { "media/${it.file}" } + "ledger.json").toSet()) { "附件与账本不匹配" }
            val mapping = attachments.associate { old ->
                val fresh = Attachment("${UUID.randomUUID()}.media", old.mime)
                File(stage, old.file).copyTo(LocalMedia.file(context, fresh)); imported.add(fresh); old.file to fresh
            }
            return backup.copy(entries = backup.entries.map { e -> e.copy(attachments = AttachmentCodec.encode(e.media.map { requireNotNull(mapping[it.file]) })) })
        } catch (e: Exception) {
            imported.forEach { LocalMedia.file(context, it).delete() }; throw e
        } finally { stage.deleteRecursively() }
    }
}
