package io.github.deathtone214.radarnav

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object Net {
    const val UA = "RadarNav-Android/0.1 (personal app; github.com/Deathtone214/radarnav)"

    private fun open(url: String, timeout: Int): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept-Language", "en-US,en")
        return c
    }

    fun get(url: String, accept: String = "application/json", timeout: Int = 15000): String {
        val c = open(url, timeout)
        c.setRequestProperty("Accept", accept)
        try {
            val code = c.responseCode
            if (code !in 200..299) throw IOException("HTTP $code for $url")
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    fun bitmap(url: String): Bitmap? {
        val c = open(url, 12000)
        return try {
            if (c.responseCode !in 200..299) null
            else c.inputStream.use { BitmapFactory.decodeStream(it) }
        } catch (e: Exception) {
            null
        } finally {
            c.disconnect()
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}
