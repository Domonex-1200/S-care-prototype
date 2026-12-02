package com.scare.app.data.profile

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Base64
import com.google.gson.Gson
import com.scare.app.data.remote.AccessTokenProvider
import com.scare.app.data.remote.UserApiTransport
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class ProfilePhotoTooLarge : IOException()

internal class ProfilePhotoRepository(
    private val transport: UserApiTransport,
    private val session: AccessTokenProvider,
) {
    private class Payload(val imageBase64: String)
    private val json = Gson()

    suspend fun load(account: String): Bitmap? = withContext(Dispatchers.IO) {
        val result = transport.profilePhoto("GET", tokenFor(account), null)
        when (result.status) {
            204 -> null
            200 -> {
                val payload = json.fromJson(result.body, Payload::class.java)
                val bytes = Base64.decode(payload.imageBase64, Base64.DEFAULT)
                if (bytes.size > MaxUploadBytes) throw IOException("Invalid server photo")
                decodePhoto(bytes)
            }
            else -> throw IOException("Could not load profile photo")
        }
    }

    suspend fun save(account: String, resolver: ContentResolver, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
        val source = resolver.openInputStream(uri)?.use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (output.size() + count > MaxSourceBytes) throw ProfilePhotoTooLarge()
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        } ?: throw IOException("Could not open profile photo")
        val image = decodePhoto(source)
        val encoded = ByteArrayOutputStream()
        if (!image.compress(Bitmap.CompressFormat.JPEG, 88, encoded)) throw IOException("Could not encode profile photo")
        if (encoded.size() > MaxUploadBytes) throw ProfilePhotoTooLarge()
        val body = json.toJson(Payload(Base64.encodeToString(encoded.toByteArray(), Base64.NO_WRAP)))
        ensureActive()
        val result = transport.profilePhoto("PUT", tokenFor(account), body)
        if (result.status == 413) throw ProfilePhotoTooLarge()
        if (result.status != 204) throw IOException("Could not save profile photo")
        image
    }

    suspend fun remove(account: String) = withContext(Dispatchers.IO) {
        if (transport.profilePhoto("DELETE", tokenFor(account), null).status != 204) {
            throw IOException("Could not remove profile photo")
        }
    }

    private fun tokenFor(account: String): String = session.accessToken()
        ?.takeIf { session.accountScope(it) == account } ?: throw IOException("Profile account changed")

    private fun decodePhoto(bytes: ByteArray): Bitmap {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
                val longest = maxOf(info.size.width, info.size.height)
                if (longest > MaxPhotoEdge) {
                    val scale = MaxPhotoEdge.toDouble() / longest
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1),
                    )
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
            }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val longest = maxOf(options.outWidth, options.outHeight)
        if (longest <= 0) throw IOException("Invalid profile photo")
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (longest / options.inSampleSize > MaxPhotoEdge) options.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: throw IOException("Could not decode profile photo")
    }

    private companion object {
        const val MaxPhotoEdge = 512
        const val MaxSourceBytes = 15_000_000
        const val MaxUploadBytes = 512 * 1024
    }
}
