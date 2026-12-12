package com.hist.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

class FloatingService : Service() {
    private lateinit var wm: WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var root: FrameLayout? = null
    private var panel: LinearLayout? = null
    private var bubble: TextView? = null
    private var wv: WebView? = null
    private var sr: SpeechRecognizer? = null
    private lateinit var lp: WindowManager.LayoutParams
    private var pw = 0
    private var ph = 0

    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i?.action == "STOP") { stopSelf(); return START_NOT_STICKY }
        startFg()
        if (root == null) {
            if (!Settings.canDrawOverlays(this)) { stopSelf(); return START_NOT_STICKY }
            build()
        }
        return START_STICKY
    }

    private fun startFg() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pv", "Hist", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, FloatingService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, "pv")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Hist is running")
            .setContentText("Floating window active")
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Close", stop)
            .build()
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun tv(t: String, size: Float, color: Int): TextView {
        val v = TextView(this); v.text = t; v.textSize = size; v.setTextColor(color); return v
    }

    private fun build() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = resources.displayMetrics
        pw = minOf(dm.widthPixels - dp(12), dp(190))
        ph = minOf((dm.heightPixels * 0.80).toInt(), dp(640))
        lp = WindowManager.LayoutParams(pw, ph, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT)
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(6); lp.y = dp(70)
        lp.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN

        val r = FrameLayout(this)
        val p = LinearLayout(this)
        p.orientation = LinearLayout.VERTICAL
        val bg = GradientDrawable()
        bg.setColor(0xFF10151C.toInt()); bg.cornerRadius = dp(12).toFloat(); bg.setStroke(dp(1), 0xFF2A3545.toInt())
        p.background = bg
        p.clipToOutline = true

        val hd = LinearLayout(this)
        hd.orientation = LinearLayout.HORIZONTAL
        hd.gravity = Gravity.CENTER_VERTICAL
        hd.setBackgroundColor(0xFF19212C.toInt())
        val title = tv("⠿ Hist", 12f, 0xFF8A98AA.toInt())
        title.setPadding(dp(10), 0, 0, 0)
        hd.addView(title, LinearLayout.LayoutParams(0, dp(34), 1f))
        for ((label, act) in listOf<Pair<String, () -> Unit>>("—" to { minimize(true) }, "✕" to { stopSelf() })) {
            val b = tv(label, 16f, 0xFFE8EEF6.toInt())
            b.gravity = Gravity.CENTER
            b.setOnClickListener { act() }
            hd.addView(b, LinearLayout.LayoutParams(dp(38), dp(34)))
        }
        drag(hd, null)
        p.addView(hd, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(34)))

        val w = WebView(this)
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.setBackgroundColor(0xFF10151C.toInt())
        w.addJavascriptInterface(Bridge(), "Android")
        w.loadUrl("file:///android_asset/index.html")
        p.addView(w, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        val b = tv("P", 22f, Color.WHITE)
        b.gravity = Gravity.CENTER
        val bb = GradientDrawable()
        bb.shape = GradientDrawable.OVAL; bb.setColor(0xFF3B9CFF.toInt())
        b.background = bb
        b.visibility = View.GONE
        drag(b) { minimize(false) }

        r.addView(p, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        r.addView(b, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root = r; panel = p; bubble = b; wv = w
        wm.addView(r, lp)
    }

    private fun drag(v: View, onTap: (() -> Unit)?) {
        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = lp.x; sy = lp.y; tx = e.rawX; ty = e.rawY; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) moved = true
                    if (moved) { lp.x = sx + dx; lp.y = sy + dy; wm.updateViewLayout(root, lp) }
                }
                MotionEvent.ACTION_UP -> if (!moved) onTap?.invoke()
            }
            true
        }
    }

    private fun setKb(on: Boolean) {
        lp.flags = if (on) lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        else lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        wm.updateViewLayout(root, lp)
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val w = wv ?: return
        if (on) h.postDelayed({ w.requestFocus(); imm.showSoftInput(w, 0) }, 150)
        else imm.hideSoftInputFromWindow(w.windowToken, 0)
    }

    private fun minimize(m: Boolean) {
        if (m) setKb(false)
        panel?.visibility = if (m) View.GONE else View.VISIBLE
        bubble?.visibility = if (m) View.VISIBLE else View.GONE
        lp.width = if (m) dp(52) else pw
        lp.height = if (m) dp(52) else ph
        if (!m) {
            val sw = resources.displayMetrics.widthPixels
            lp.x = maxOf(0, minOf(lp.x, sw - pw))
        }
        wm.updateViewLayout(root, lp)
    }

    private fun js(s: String) { h.post { wv?.evaluateJavascript(s, null) } }

    override fun onDestroy() {
        sr?.destroy()
        root?.let { try { wm.removeView(it) } catch (e: Exception) {} }
        wv?.destroy()
        root = null
        super.onDestroy()
    }

    inner class Bridge {
        @JavascriptInterface
        fun fetch(id: Int, url: String) {
            Thread {
                try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.setRequestProperty("User-Agent", "Mozilla/5.0")
                    c.connectTimeout = 15000; c.readTimeout = 15000
                    val t = c.inputStream.bufferedReader().readText()
                    js("window.__f($id,true," + JSONObject.quote(t) + ")")
                } catch (e: Exception) {
                    js("window.__f($id,false,'')")
                }
            }.start()
        }

        @JavascriptInterface
        fun copy(s: String) {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("pivot", s))
        }

        @JavascriptInterface
        fun open(url: String) {
            h.post {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Toast.makeText(this@FloatingService, "Cannot open link", Toast.LENGTH_SHORT).show()
                }
            }
        }

        @JavascriptInterface
        fun kb(on: Boolean) { h.post { setKb(on) } }

        @JavascriptInterface
        fun startVoice() {
            h.post {
                if (!SpeechRecognizer.isRecognitionAvailable(this@FloatingService)) {
                    Toast.makeText(this@FloatingService, "Voice not available", Toast.LENGTH_SHORT).show()
                    js("window.onVoiceEnd&&window.onVoiceEnd()")
                    return@post
                }
                sr?.destroy()
                val r = SpeechRecognizer.createSpeechRecognizer(this@FloatingService)
                sr = r
                r.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(b: Bundle?) {
                        val t = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                        js("window.onVoice(" + JSONObject.quote(t) + ")")
                    }
                    override fun onError(e: Int) {
                        Toast.makeText(this@FloatingService, "Didn't catch that", Toast.LENGTH_SHORT).show()
                        js("window.onVoiceEnd&&window.onVoiceEnd()")
                    }
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(v: Float) {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(b: Bundle?) {}
                    override fun onEvent(t: Int, b: Bundle?) {}
                })
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                r.startListening(i)
            }
        }
    }
}
