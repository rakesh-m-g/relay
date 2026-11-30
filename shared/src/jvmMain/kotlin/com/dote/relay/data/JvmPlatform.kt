package com.dote.relay.data

import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer

/**
 * The Java pieces the shared code asks [Platform] for, used by the Android app and the Windows app.
 * The iPhone app sets its own from Foundation.
 */
fun Platform.useJavaDefaults() {
    foldAccents = { Normalizer.normalize(it, Normalizer.Form.NFD) }
    httpGet = { url, userAgent ->
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", userAgent)
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            c.disconnect()
        }
    }
}
