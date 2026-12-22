package com.personalai.app.assistant

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps the app's own copies of photos sent in chats, so they still show after the original is deleted. */
class ImageStore(private val contentResolver: ContentResolver, private val dir: File) {

    fun file(name: String): File = File(dir, name)

    /** Copies the image at [source], shrunk to what the model can make use of, and returns its file name. */
    suspend fun import(source: Uri): String = withContext(Dispatchers.IO) {
        val original = decode(source)
        val scale = MAX_SIZE.toFloat() / max(original.width, original.height)
        val image = if (scale >= 1) original
        else Bitmap.createScaledBitmap(original, max(1, (original.width * scale).toInt()), max(1, (original.height * scale).toInt()), true)
        dir.mkdirs()
        val name = "${UUID.randomUUID()}.jpg"
        file(name).outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        name
    }

    fun delete(names: List<String>) = names.forEach { file(it).delete() }

    private fun decode(source: Uri): Bitmap {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, source)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                // Camera photos are huge; reading them at a fraction of their size saves memory.
                decoder.setTargetSampleSize(max(1, max(info.size.width, info.size.height) / MAX_SIZE))
            }
        }
        return contentResolver.openInputStream(source)?.use(BitmapFactory::decodeStream) ?: throw IOException("The photo couldn't be opened")
    }

    private companion object {
        const val MAX_SIZE = 1_024
    }
}
