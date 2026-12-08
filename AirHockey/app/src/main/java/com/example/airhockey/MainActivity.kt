package com.example.airhockey

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.*
import org.json.JSONObject

class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var client: ConnectionsClient
    private var peer: String? = null
    private var pending: String? = null
    private val sid = "com.example.airhockey"
    private val strategy = Strategy.P2P_POINT_TO_POINT

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        client = Nearby.getConnectionsClient(this)
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl("file:///android_asset/index.html")
        setContentView(web)
    }

    private fun js(type: String, data: String = "") {
        runOnUiThread {
            web.evaluateJavascript("window.onNative(${JSONObject.quote(type)},${JSONObject.quote(data)})", null)
        }
    }

    private fun perms(): Array<String> = when {
        Build.VERSION.SDK_INT >= 33 -> arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.NEARBY_WIFI_DEVICES)
        Build.VERSION.SDK_INT >= 31 -> arrayOf(
            Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.ACCESS_FINE_LOCATION)
        else -> arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

    private fun withPerms(action: String) {
        val missing = perms().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) go(action) else { pending = action; requestPermissions(missing.toTypedArray(), 1) }
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        val a = pending; pending = null
        if (a != null && r.isNotEmpty() && r.all { it == PackageManager.PERMISSION_GRANTED }) go(a)
        else js("failed", "permission denied")
    }

    private fun go(action: String) {
        if (action == "host") {
            client.startAdvertising("host", sid, life, AdvertisingOptions.Builder().setStrategy(strategy).build())
                .addOnSuccessListener { js("status", "advertising") }
                .addOnFailureListener { js("failed", it.message ?: "advertise") }
        } else {
            client.startDiscovery(sid, disc, DiscoveryOptions.Builder().setStrategy(strategy).build())
                .addOnSuccessListener { js("status", "discovering") }
                .addOnFailureListener { js("failed", it.message ?: "discover") }
        }
    }

    private val payload = object : PayloadCallback() {
        override fun onPayloadReceived(id: String, p: Payload) {
            p.asBytes()?.let { js("msg", String(it, Charsets.UTF_8)) }
        }
        override fun onPayloadTransferUpdate(id: String, u: PayloadTransferUpdate) {}
    }

    private val life = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(id: String, info: ConnectionInfo) {
            client.acceptConnection(id, payload)
        }
        override fun onConnectionResult(id: String, res: ConnectionResolution) {
            if (res.status.isSuccess) {
                peer = id
                client.stopAdvertising(); client.stopDiscovery()
                js("connected")
            } else js("failed", "connection rejected")
        }
        override fun onDisconnected(id: String) { peer = null; js("disconnected") }
    }

    private val disc = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(id: String, info: DiscoveredEndpointInfo) {
            client.requestConnection("guest", id, life)
        }
        override fun onEndpointLost(id: String) {}
    }

    inner class Bridge {
        @JavascriptInterface fun host() { runOnUiThread { withPerms("host") } }
        @JavascriptInterface fun join() { runOnUiThread { withPerms("join") } }
        @JavascriptInterface fun send(s: String) {
            peer?.let { client.sendPayload(it, Payload.fromBytes(s.toByteArray(Charsets.UTF_8))) }
        }
        @JavascriptInterface fun stop() {
            client.stopAllEndpoints(); client.stopAdvertising(); client.stopDiscovery(); peer = null
        }
    }

    override fun onDestroy() { client.stopAllEndpoints(); super.onDestroy() }
}
