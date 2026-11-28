package com.halo.wear

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.HapticFeedbackConstants
import android.widget.*
import com.google.android.gms.wearable.*
import org.json.JSONObject

/** Lifecycle-bound, transient interaction surface. The phone validates every response. */
class MainActivity : Activity(), MessageClient.OnMessageReceivedListener {
    private lateinit var layout: LinearLayout
    private var phone: String? = null
    private var lastHapticId: String? = null
    private var lastSurface: String? = null
    private var interactive = false
    private var connectionCheck = 0L
    private var surfaceCheck = 0L
    private var pendingResponse: String? = null
    private val foreground = Handler(Looper.getMainLooper())
    private val expireSurface = Runnable { showIdle(R.string.wear_expired) }
    private val presence = object : Runnable {
        override fun run() {
            if (!interactive) return
            if (screenReady()) refreshPhone()
            foreground.postDelayed(this, 15_000)
        }
    }
    private fun refreshPhone() {
        val check = ++connectionCheck
        Wearable.getCapabilityClient(this).getCapability("halo_phone_endpoint", CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { capability ->
                if (check != connectionCheck || !screenReady()) return@addOnSuccessListener
                val nearby = capability.nodes.filter { it.isNearby }
                val node = nearby.firstOrNull { it.id == phone } ?: nearby.minByOrNull { it.id }
                if (phone != node?.id) unavailable()
                phone = node?.id
                if (node != null) Wearable.getMessageClient(this).sendMessage(node.id, "/halo/ready", byteArrayOf())
                    .addOnFailureListener { if (check == connectionCheck && phone == node.id) disconnectPhone() }
            }.addOnFailureListener { if (check == connectionCheck) disconnectPhone() }
    }
    private fun disconnectPhone() {
        phone = null
        surfaceCheck++
        unavailable()
    }
    private fun screenReady() = interactive && getSystemService(PowerManager::class.java)?.isInteractive == true &&
        getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked != true
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val inset = (resources.displayMetrics.widthPixels * .12f).toInt()
        layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(inset, inset, inset, inset) }
        setContentView(ScrollView(this).apply { addView(layout) })
        unavailable()
    }
    override fun onStart() {
        super.onStart()
        Wearable.getMessageClient(this).addListener(this)
    }
    override fun onResume() {
        super.onResume()
        interactive = true
        foreground.removeCallbacks(presence)
        foreground.post(presence)
    }
    override fun onPause() {
        interactive = false
        connectionCheck++
        foreground.removeCallbacks(presence)
        disconnectPhone()
        super.onPause()
    }
    override fun onStop() { Wearable.getMessageClient(this).removeListener(this); phone = null; unavailable(); super.onStop() }
    private fun unavailable() = showIdle(R.string.wear_phone_unavailable)
    private fun showIdle(label: Int) {
        foreground.removeCallbacks(expireSurface)
        lastSurface = null
        pendingResponse = null
        layout.removeAllViews()
        text(getString(label))
    }
    private fun text(value: String) { layout.addView(TextView(this).apply { text = value }) }
    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != "/halo/surface" || event.data.size > 12_000 || event.sourceNodeId != phone) return
        val check = ++surfaceCheck
        Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { nodes ->
            if (check != surfaceCheck || !screenReady() || nodes.none { it.id == event.sourceNodeId && it.isNearby } || event.sourceNodeId != phone) return@addOnSuccessListener
            val payload = event.data.toString(Charsets.UTF_8)
            val json = runCatching { JSONObject(payload) }.getOrNull() ?: return@addOnSuccessListener
            if (json.optInt("version") != 1) return@addOnSuccessListener
            runOnUiThread {
                if (check != surfaceCheck || !screenReady() || event.sourceNodeId != phone) return@runOnUiThread
                foreground.removeCallbacks(expireSurface)
                val id = (json.opt("id") as? String)?.takeIf { it.isNotBlank() }
                if (id != null) {
                    val remaining = json.optLong("expiresAt", Long.MAX_VALUE) - System.currentTimeMillis()
                    if (remaining <= 0L) {
                        showIdle(R.string.wear_expired)
                        return@runOnUiThread
                    }
                    // A repeated nearby delivery renews freshness without replacing pending controls.
                    foreground.postDelayed(expireSurface, remaining.coerceAtMost(60_000L))
                }
                if (payload == lastSurface) return@runOnUiThread
                lastSurface = payload
                layout.removeAllViews()
                text(getString(R.string.wear_connected))
                if (id != pendingResponse) pendingResponse = null
                if (id == null) {
                    text(getString(R.string.wear_no_interaction))
                    return@runOnUiThread
                }
                text(json.optString("title").take(160)); text(json.optString("prompt").take(1500))
                if (json.optString("kind") == "CONFIRMATION") {
                    if (json.optBoolean("canConfirm", false)) {
                        button(getString(R.string.wear_yes), id, "CONFIRM")
                        button(getString(R.string.wear_no), id, "DENY")
                    } else text(getString(R.string.wear_review_on_phone))
                }
                if (pendingResponse == id) text(getString(R.string.wear_waiting_response))
                layout.addView(Button(this).apply { setText(R.string.wear_open_on_phone); setOnClickListener {
                    val node = phone ?: return@setOnClickListener
                    Wearable.getNodeClient(this@MainActivity).connectedNodes.addOnSuccessListener { nearby ->
                        if (screenReady() && phone == node && lastSurface == payload && nearby.any { it.id == node && it.isNearby })
                            Wearable.getMessageClient(this@MainActivity).sendMessage(node, "/halo/open", byteArrayOf())
                    }
                } })
                if (lastHapticId != id) { layout.performHapticFeedback(HapticFeedbackConstants.CONFIRM); lastHapticId = id }
            }
        }
    }
    private fun button(label: String, id: String, response: String) {
        layout.addView(Button(this).apply {
            text = label
            isEnabled = pendingResponse != id
            setOnClickListener {
                if (pendingResponse == id || !screenReady()) return@setOnClickListener
                pendingResponse = id
                val actions = this@MainActivity.layout
                for (i in 0 until actions.childCount) {
                    val action = actions.getChildAt(i)
                    if (action.tag == id) action.isEnabled = false
                }
                this@MainActivity.text(getString(R.string.wear_waiting_response))
                sendResponse(id, response)
            }
            tag = id
        })
    }
    private fun sendResponse(id: String, response: String) {
        val node = phone ?: return unavailable()
        fun stillCurrent() = screenReady() && phone == node && pendingResponse == id
        Wearable.getNodeClient(this).connectedNodes.addOnSuccessListener { nodes ->
            if (!stillCurrent()) return@addOnSuccessListener
            if (nodes.none { it.id == node && it.isNearby }) { disconnectPhone(); return@addOnSuccessListener }
            val bytes = JSONObject().put("version", 1).put("id", id).put("response", response).toString().toByteArray(Charsets.UTF_8)
            if (bytes.size > 4096) { unavailable(); return@addOnSuccessListener }
            Wearable.getMessageClient(this).sendMessage(node, "/halo/response", bytes)
                .addOnFailureListener { if (stillCurrent()) unavailable() }
        }.addOnFailureListener { if (stillCurrent()) unavailable() }
    }
}
