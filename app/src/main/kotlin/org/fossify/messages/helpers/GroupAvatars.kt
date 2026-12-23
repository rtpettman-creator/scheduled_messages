package org.fossify.messages.helpers

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.provider.Telephony.MmsSms
import android.provider.Telephony.ThreadsColumns
import androidx.core.net.toUri
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import java.io.File

/**
 * What tells one group text from another in the lists: a picture you chose, and how many people are in it.
 * Pictures are files named "<thread id>_<time>.jpg"; the time makes a changed picture a new file, so image
 * caches never show the old one.
 */
object GroupAvatars {
    private const val DIR = "group_avatars"
    private const val SIZE = 384

    private var pictures: Map<Long, File>? = null

    @Volatile
    private var memberCounts: Map<Long, Int> = emptyMap()

    /** Goes up whenever a picture or a count changes, so lists know to redraw. */
    @Volatile
    var revision = 0
        private set

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun threadIdOf(file: File) = file.name.substringBefore('_').toLongOrNull()

    @Synchronized
    private fun pictures(context: Context): Map<Long, File> = pictures ?: dir(context).listFiles().orEmpty()
        .filter { it.extension == "jpg" }
        .sortedBy { it.name }
        .mapNotNull { f -> threadIdOf(f)?.let { it to f } }
        .toMap()
        .also { pictures = it }

    /** The chosen picture's file path, or null when the group has none. */
    fun path(context: Context, threadId: Long): String? = pictures(context)[threadId]?.absolutePath

    fun all(context: Context): Map<Long, File> = pictures(context)

    /** Crops the picked image to a square and saves it. Blocking. False if it can't be read. */
    fun set(context: Context, threadId: Long, image: Uri): Boolean = try {
        val bitmap = Glide.with(context.applicationContext).asBitmap().load(image)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .centerCrop()
            .submit(SIZE, SIZE)
            .get()
        write(context, threadId) { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out) }
    } catch (_: Exception) {
        false
    }

    /** Saves a picture from a backup. Blocking. False if the bytes aren't an image. */
    fun set(context: Context, threadId: Long, jpeg: ByteArray): Boolean = try {
        BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) != null &&
            write(context, threadId) { out -> out.write(jpeg); true }
    } catch (_: Exception) {
        false
    }

    @Synchronized
    private fun write(context: Context, threadId: Long, save: (java.io.OutputStream) -> Boolean): Boolean {
        val folder = dir(context).apply { mkdirs() }
        val temp = File(folder, "$threadId.tmp")
        val target = File(folder, "${threadId}_${System.currentTimeMillis()}.jpg")
        // The old picture goes only once the new one is safely written.
        if (!temp.outputStream().use(save) || !temp.renameTo(target)) {
            temp.delete()
            return false
        }
        deleteFiles(context, threadId, except = target)
        return true
    }

    @Synchronized
    fun remove(context: Context, threadId: Long) = deleteFiles(context, threadId, except = null)

    private fun deleteFiles(context: Context, threadId: Long, except: File?) {
        dir(context).listFiles().orEmpty()
            .filter { threadIdOf(it) == threadId && it != except }
            .forEach { it.delete() }
        pictures = null
        revision++
    }

    /** People in the group besides you, or null when not known yet. */
    fun memberCount(threadId: Long): Int? = memberCounts[threadId]

    /** Reads every thread's size in one query. Blocking. */
    fun loadMemberCounts(context: Context) {
        try {
            val counts = HashMap<Long, Int>()
            context.contentResolver.query(
                "${MmsSms.CONTENT_CONVERSATIONS_URI}?simple=true".toUri(),
                arrayOf(ThreadsColumns._ID, ThreadsColumns.RECIPIENT_IDS), null, null, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    counts[c.getLong(0)] = c.getString(1).orEmpty().split(' ').count { it.isNotBlank() }
                }
            }
            if (counts != memberCounts) {
                memberCounts = counts
                revision++
            }
        } catch (_: Exception) {
            // No permission yet, or the provider is busy: rows just show no count.
        }
    }

    /** The picture padded for a launcher/notification icon, whose outer edge gets masked off. */
    fun iconBitmap(context: Context, threadId: Long): Bitmap? = try {
        path(context, threadId)?.let(BitmapFactory::decodeFile)?.let { picture ->
            val full = picture.width * 3 / 2
            val inset = (full - picture.width) / 2
            Bitmap.createBitmap(full, full, Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.drawBitmap(picture, null, Rect(0, 0, full, full), null)
                canvas.drawBitmap(picture, null, Rect(inset, inset, inset + picture.width, inset + picture.width), null)
            }
        }
    } catch (_: Exception) {
        null
    }
}
