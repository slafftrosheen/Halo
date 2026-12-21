package com.halo.app.di

/** Opaque local receipt. Never send a Bluetooth address into a conversation. */
internal class GlassesBatterySamples {
    private var connection: Any? = null
    private var time = 0L
    private var value = -1
    private var token = ""

    @Synchronized fun read(identity: Any?, timestamp: Long, level: Int, now: Long): Pair<String, Int>? {
        if (identity == null || level !in 0..100 || now - timestamp !in 0L..300_000L) return null
        if (connection !== identity || time != timestamp || value != level) {
            connection = identity
            time = timestamp
            value = level
            token = java.util.UUID.randomUUID().toString()
        }
        return token to value
    }
}
