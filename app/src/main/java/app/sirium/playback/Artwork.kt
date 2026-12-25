package app.sirium.playback

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.palette.graphics.Palette
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** A decoded cover, its bytes for the system media controls, and a colour to build the theme from. */
class Artwork(val bitmap: Bitmap, val jpeg: ByteArray, val seed: Int?) {
    companion object {
        private const val MAX_BYTES = 8 * 1024 * 1024
        private const val MAX_SIDE = 1024

        /** Null when there is no usable picture. Blocks. */
        fun load(source: String): Artwork? = runCatching {
            val bytes = when {
                source.startsWith("/") -> File(source).inputStream().use(::readLimited)
                source.startsWith("http://") || source.startsWith("https://") ->
                    (URL(source).openConnection() as HttpURLConnection).run {
                        connectTimeout = 5000
                        readTimeout = 10_000
                        inputStream.use(::readLimited)
                    }
                else -> return null
            }
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            var sample = 1
            while (maxOf(size.outWidth, size.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?: return null
            val palette = Palette.from(bitmap).maximumColorCount(16).generate()
            val swatch = palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch ?: palette.dominantSwatch
            val small = Bitmap.createScaledBitmap(bitmap, 512, 512 * bitmap.height / bitmap.width, true)
            val jpeg = ByteArrayOutputStream().also { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
            Artwork(bitmap, jpeg, swatch?.rgb)
        }.getOrNull()

        private fun readLimited(input: InputStream): ByteArray {
            val out = ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(chunk)
                if (n < 0) return out.toByteArray()
                out.write(chunk, 0, n)
                require(out.size() <= MAX_BYTES) { "picture too large" }
            }
        }
    }
}
