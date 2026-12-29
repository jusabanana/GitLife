package jab.gitlife

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

object IconLoader {
    private val cache = object : LruCache<String, Bitmap>(64) {}
    private val pool = Executors.newFixedThreadPool(3)

    fun load(url: String, imageView: ImageView) {
        imageView.tag = url
        if (url.isBlank()) {
            imageView.setImageResource(R.mipmap.ic_launcher)
            return
        }
        val cached = cache.get(url)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageResource(R.mipmap.ic_launcher)
        pool.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 7000
                conn.readTimeout = 7000
                val bmp = conn.inputStream.use { BitmapFactory.decodeStream(it) }
                conn.disconnect()
                if (bmp != null) {
                    val scaled = Bitmap.createScaledBitmap(bmp, 128, 128, true)
                    cache.put(url, scaled)
                    imageView.post {
                        if (imageView.tag == url) {
                            imageView.setImageBitmap(scaled)
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
    }
}
