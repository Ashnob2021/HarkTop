package com.hark.dan

import libv2ray.CoreCallbackHandler
import libv2ray.Libv2ray
import org.json.JSONArray
import org.json.JSONObject

/**
 * Xray exit layer: a local Xray instance whose SOCKS inbound receives the Aether
 * core's own dials (the core runs with `--upstream socks5://127.0.0.1:<port>`)
 * and sends them out through a freedom outbound tagged "exit-node" carrying the
 * user-editable dialMode (Decoy222 by default), mirroring PattNG's exit-node.
 * User traffic never touches this: TUN -> hev -> Aether SOCKS is unchanged.
 */
object XrayExit {
    private var controller: libv2ray.CoreController? = null

    private val callback = object : CoreCallbackHandler {
        override fun startup(): Long = 0
        override fun shutdown(): Long = 0
        override fun onEmitStatus(code: Long, message: String?): Long {
            DanState.log("[xray-exit] $code ${message ?: ""}", fromDan = true)
            return 0
        }
    }

    /** Starts Xray on 127.0.0.1:[port]; returns true when it is running. */
    @Synchronized
    fun start(port: Int, dialMode: String): Boolean {
        stop()
        val freedom = JSONObject()
            .put("tag", "exit-node")
            .put("protocol", "freedom")
            // As PattNG's exit-node: a plain freedom outbound; the core hands it IP addresses.
        if (dialMode.isNotBlank()) {
            freedom.put(
                "streamSettings",
                JSONObject().put("sockopt", JSONObject().put("dialMode", dialMode.trim())),
            )
        }
        val config = JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put(
                "inbounds",
                JSONArray().put(
                    JSONObject()
                        .put("tag", "exit-in")
                        .put("listen", "127.0.0.1")
                        .put("port", port)
                        .put("protocol", "socks")
                        .put("settings", JSONObject().put("udp", true).put("auth", "noauth")),
                ),
            )
            .put("outbounds", JSONArray().put(freedom))
            .put(
                "routing",
                JSONObject().put("domainStrategy", "AsIs").put(
                    "rules",
                    JSONArray().put(
                        JSONObject()
                            .put("type", "field")
                            .put("inboundTag", JSONArray().put("exit-in"))
                            .put("outboundTag", "exit-node"),
                    ),
                ),
            )
        return try {
            val c = Libv2ray.newCoreController(callback)
            c.startLoop(config.toString(), 0)
            controller = c
            val running = c.isRunning
            DanState.log(
                "xray exit-node up on 127.0.0.1:$port dialMode=${dialMode.ifBlank { "(none)" }} version=${Libv2ray.checkVersionX()}",
                fromDan = true,
            )
            running
        } catch (e: Throwable) {
            DanState.log("xray exit-node failed: ${e.message ?: e.javaClass.simpleName}", fromDan = true)
            controller = null
            false
        }
    }

    @Synchronized
    fun stop() {
        try {
            controller?.stopLoop()
        } catch (_: Throwable) {
        }
        controller = null
    }
}
