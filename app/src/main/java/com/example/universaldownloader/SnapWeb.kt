package com.example.universaldownloader

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONTokener
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object SnapWeb {
    private val script = """
        (function(){
          var list = document.querySelectorAll('script[type="application/ld+json"]');
          for (var i = 0; i < list.length; i++) {
            var m = list[i].textContent.match(/"contentUrl"\s*:\s*"([^"]+)"/);
            if (m) return JSON.parse('"' + m[1] + '"');
          }
          var v = document.querySelector('video');
          var u = v ? (v.currentSrc || v.src) : '';
          if (u && u.indexOf('http') == 0) return u;
          var t = document.querySelector('meta[property="og:video"]');
          return t ? t.content : '';
        })()
    """

    @JvmStatic
    fun find(context: Context, url: String): String {
        val latch = CountDownLatch(1)
        val main = Handler(Looper.getMainLooper())
        var web: WebView? = null
        var done = false
        var result = ""

        main.post {
            val view = WebView(context.applicationContext)
            web = view
            view.settings.javaScriptEnabled = true
            view.settings.domStorageEnabled = true
            view.webViewClient = WebViewClient()
            view.loadUrl(url)

            val check = object : Runnable {
                override fun run() {
                    if (done) return
                    val again = this
                    view.evaluateJavascript(script) { value ->
                        if (value != null && value.startsWith("\"http")) {
                            result = JSONTokener(value).nextValue() as String
                            latch.countDown()
                        } else if (!done) {
                            main.postDelayed(again, 1000)
                        }
                    }
                }
            }
            main.postDelayed(check, 2000)
        }

        latch.await(30, TimeUnit.SECONDS)
        main.post {
            done = true
            web?.destroy()
        }
        return result
    }
}
