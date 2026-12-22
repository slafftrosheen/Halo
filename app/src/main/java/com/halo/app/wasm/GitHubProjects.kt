package com.halo.app.wasm

import android.os.SystemClock
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** All calls are foreground, user initiated, on IO. Credentials never enter intents, Git config or chat. */
internal class GitHubProjects {
    class Challenge(val code: String, val client: String, internal val device: String,
                    internal val expires: Long, internal var interval: Long, internal var next: Long)
    class Account(val login: String, internal val token: String, private val expires: Long) {
        fun valid() = SystemClock.elapsedRealtime() < expires
    }
    class Problem(val status: Int) : Exception()
    private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .callTimeout(50, TimeUnit.SECONDS).retryOnConnectionFailure(false).build()

    private fun get(request: Request.Builder, limit: Int, allowed: () -> Boolean, headOnly: Boolean = false): ByteArray {
        check(allowed())
        return http.newCall(request.header("User-Agent", "Halo-Android").build()).execute().use { response ->
            if (!response.isSuccessful) throw Problem(response.code)
            val body = requireNotNull(response.body)
            require(headOnly || body.contentLength() <= limit)
            val input = body.byteStream()
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (true) {
                check(allowed())
                val n = input.read(buffer)
                if (n < 0) break
                require(output.size() + n <= limit)
                output.write(buffer, 0, n)
                if (headOnly && output.size() >= 128) break
            }
            output.toByteArray()
        }
    }

    private fun oauth(endpoint: String, form: FormBody.Builder, allowed: () -> Boolean): JSONObject =
        JSONObject(get(Request.Builder().url("https://github.com/login/$endpoint")
            .header("Accept", "application/json").post(form.build()), 32768, allowed).decodeToString())

    fun begin(client: String, allowed: () -> Boolean): Challenge {
        require(client.matches(Regex("[a-zA-Z0-9_]{10,40}")))
        val json = oauth("device/code", FormBody.Builder().add("client_id", client), allowed)
        val now = SystemClock.elapsedRealtime()
        val interval = json.getLong("interval").coerceIn(5, 120) * 1000
        return Challenge(json.getString("user_code"), client, json.getString("device_code"),
            now + json.getLong("expires_in").coerceIn(1, 900) * 1000, interval, now + interval)
    }

    fun finish(challenge: Challenge, allowed: () -> Boolean): Account? {
        val now = SystemClock.elapsedRealtime()
        if (now >= challenge.expires) throw Problem(410)
        if (now < challenge.next) return null
        challenge.next = now + challenge.interval
        val json = oauth("oauth/access_token", FormBody.Builder().add("client_id", challenge.client)
            .add("device_code", challenge.device).add("grant_type", "urn:ietf:params:oauth:grant-type:device_code"), allowed)
        when (json.optString("error")) {
            "authorization_pending" -> return null
            "slow_down" -> { challenge.interval += 5000; challenge.next += 5000; return null }
            "" -> Unit
            else -> throw Problem(410)
        }
        val token = json.getString("access_token")
        val user = JSONObject(get(Request.Builder().url("https://api.github.com/user")
            .header("Authorization", "Bearer $token"), 65536, allowed).decodeToString())
        return Account(user.getString("login"), token, now + json.optLong("expires_in", 3600).coerceIn(1, 28800) * 1000)
    }

    fun clone(store: ProjectStore, slug: String, account: Account?, allowed: () -> Boolean): ProjectStore.Folder {
        require(validRepository(slug))
        fun git(path: String): Request.Builder {
            val request = Request.Builder().url("https://github.com/$slug.git/$path")
            if (account != null) {
                if (!account.valid()) throw Problem(401)
                request.header("Authorization", Credentials.basic("x-access-token", account.token))
            }
            return request
        }
        val refs = get(git("info/refs?service=git-upload-pack"), 32768, allowed, headOnly = true)
        val head = requireNotNull(Regex("^001e# service=git-upload-pack\n0000[0-9a-f]{4}([a-f0-9]{40}) HEAD\\x00")
            .find(refs.decodeToString(0, minOf(128, refs.size)))).groupValues[1]
        val want = "want $head ofs-delta no-progress\n"
        val body = ((want.length + 4).toString(16).padStart(4, '0') + want + "000ddeepen 1\n00000009done\n")
        val bytes = get(git("git-upload-pack").header("Accept", "application/x-git-upload-pack-result")
            .post(body.toRequestBody("application/x-git-upload-pack-request".toMediaType())), 12 * 1024 * 1024, allowed)
        val prefix = bytes.decodeToString(0, minOf(bytes.size, 160))
        val offset = prefix.indexOf("PACK")
        require(offset >= 8 && prefix.substring(0, offset).endsWith("0008NAK\n"))
        return store.create(slug.substringAfter('/').take(90).let { if (it.first().isLetterOrDigit()) it else "Repo $it" },
            allowed) { dir -> ShallowCheckout(dir, allowed).unpack(head, bytes.copyOfRange(offset, bytes.size), slug) }
    }
}
