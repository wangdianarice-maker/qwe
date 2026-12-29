package com.smarthome.panel

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val connExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var socket: Socket? = null
    @Volatile private var writer: BufferedWriter? = null
    @Volatile private var running = false
    @Volatile private var readerThread: Thread? = null

    private val prefsName = "smarthome_cfg"

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Match Mi-Home light status bar
        window.statusBarColor = Color.parseColor("#EEF2F6")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        webView = WebView(this)
        setContentView(webView)

        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.allowFileAccess = true

        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(JsBridge(), "AndroidBridge")
        webView.loadUrl("file:///android_asset/index.html")
    }

    override fun onDestroy() {
        super.onDestroy()
        closeSocketInternal(notify = false, reason = "closed")
        sendExecutor.shutdownNow()
        connExecutor.shutdownNow()
    }

    private fun findWifiNetwork(): Network? {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
        @Suppress("DEPRECATION")
        val networks = cm.allNetworks
        for (net in networks) {
            val caps = cm.getNetworkCapabilities(net)
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                return net
            }
        }
        return null
    }

    private fun connectTcp(host: String, port: Int) {
        connExecutor.execute {
            closeSocketInternal(notify = false, reason = "reconnect")
            notifyJsState(false, "正在连接...")
            try {
                val wifiNet = findWifiNetwork()
                val s = wifiNet?.socketFactory?.createSocket() ?: Socket()
                s.connect(InetSocketAddress(host, port), 3500)
                s.tcpNoDelay = true

                val bw = BufferedWriter(OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8))
                val br = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8))

                socket = s
                writer = bw
                running = true

                // Save last successful config
                getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
                    .putString("host", host)
                    .putInt("port", port)
                    .apply()

                notifyJsState(true, "已连接 $host:$port")

                // Request full state sync right after connecting
                sendRaw("STAT")

                val t = Thread {
                    try {
                        while (running) {
                            val line = br.readLine() ?: break
                            val trimmed = line.trim()
                            if (trimmed.isNotEmpty()) {
                                if (trimmed.startsWith("[ALARM]")) {
                                    vibrateAlarm()
                                }
                                notifyJsLine(trimmed)
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        if (running) {
                            closeSocketInternal(notify = true, reason = "连接已断开")
                        }
                    }
                }
                readerThread = t
                t.start()
            } catch (e: Exception) {
                closeSocketInternal(notify = true, reason = "连接失败，请确认已连 ESP826_15")
            }
        }
    }

    private fun closeSocketInternal(notify: Boolean, reason: String) {
        running = false
        try { writer?.close() } catch (_: Exception) {}
        try { socket?.close() } catch (_: Exception) {}
        writer = null
        socket = null
        if (notify) {
            notifyJsState(false, reason)
        }
    }

    private fun sendRaw(cmd: String) {
        sendExecutor.execute {
            val w = writer
            if (!running || w == null) {
                notifyJsToast("未连接到设备，请先点击右上角连接")
                return@execute
            }
            try {
                w.write(cmd)
                w.write("\r\n")
                w.flush()
            } catch (_: Exception) {
                closeSocketInternal(notify = true, reason = "发送失败，连接已断开")
            }
        }
    }

    private fun notifyJsState(connected: Boolean, msg: String) {
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onTcpState && window.onTcpState($connected, ${JSONObject.quote(msg)});",
                null
            )
        }
    }

    private fun notifyJsLine(line: String) {
        runOnUiThread {
            webView.evaluateJavascript(
                "window.onTcpLine && window.onTcpLine(${JSONObject.quote(line)});",
                null
            )
        }
    }

    private fun notifyJsToast(msg: String) {
        runOnUiThread {
            webView.evaluateJavascript(
                "window.showToast && window.showToast(${JSONObject.quote(msg)});",
                null
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateShort() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(18, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            v.vibrate(18)
        }
    }

    @Suppress("DEPRECATION")
    private fun vibrateAlarm() {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        val pattern = longArrayOf(0, 260, 140, 260, 140, 420)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            v.vibrate(pattern, -1)
        }
    }

    inner class JsBridge {
        @JavascriptInterface
        fun connect(host: String, port: Int) {
            connectTcp(host.trim(), port)
        }

        @JavascriptInterface
        fun disconnect() {
            connExecutor.execute {
                closeSocketInternal(notify = true, reason = "已手动断开")
            }
        }

        @JavascriptInterface
        fun sendCmd(cmd: String) {
            vibrateShort()
            sendRaw(cmd.trim())
        }

        @JavascriptInterface
        fun getSavedHost(): String {
            return getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getString("host", "192.168.4.1") ?: "192.168.4.1"
        }

        @JavascriptInterface
        fun getSavedPort(): Int {
            return getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .getInt("port", 5000)
        }
    }
}
