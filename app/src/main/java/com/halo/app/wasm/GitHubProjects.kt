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
import org.json.JSONArray
import java.io.File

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
                if (headOnly && output.size() >= 1024) break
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
        return verify(token, json.optLong("expires_in", 3600), allowed)
    }

    fun verify(token: String, lifetime: Long, allowed: () -> Boolean): Account {
        require(token.length in 16..512 && token.all { it.isLetterOrDigit() || it == '_' })
        val now = SystemClock.elapsedRealtime()
        val user = JSONObject(get(Request.Builder().url("https://api.github.com/user")
            .header("Authorization", "Bearer $token"), 65536, allowed).decodeToString())
        return Account(user.getString("login"), token, now + lifetime.coerceIn(1, 28800) * 1000)
    }

    class Repository(val slug: String, val privateRepo: Boolean)
    private fun api(path: String, account: Account?, allowed: () -> Boolean): String {
        val request = Request.Builder().url("https://api.github.com/$path").header("Accept", "application/vnd.github+json")
        if (account != null) {
            if (!account.valid()) throw Problem(401)
            request.header("Authorization", "Bearer " + account.token)
        }
        return get(request, 2097152, allowed).decodeToString()
    }

    fun repos(account: Account, page: Int, allowed: () -> Boolean): List<Repository> {
        require(page in 1..100)
        val items = JSONArray(api("user/repos?per_page=30&page=$page&sort=pushed&visibility=all", account, allowed))
        return List(items.length()) {
            val obj = items.getJSONObject(it)
            Repository(obj.getString("full_name"), obj.getBoolean("private"))
        }.filter { validRepository(it.slug) }
    }

    fun branches(slug: String, account: Account?, allowed: () -> Boolean): List<String> {
        require(validRepository(slug))
        val items = JSONArray(api("repos/$slug/branches?per_page=100", account, allowed))
        return List(items.length()) { items.getJSONObject(it).getString("name") }.filter(::validBranch)
    }

    private fun git(slug: String, path: String, account: Account?): Request.Builder {
        require(validRepository(slug))
        val request = Request.Builder().url("https://github.com/$slug.git/$path")
        if (account != null) {
            if (!account.valid()) throw Problem(401)
            request.header("Authorization", Credentials.basic("x-access-token", account.token))
        }
        return request
    }

    private fun remote(slug: String, branch: String, account: Account?, allowed: () -> Boolean): String {
        require(validRepository(slug) && validBranch(branch))
        val ref = JSONObject(api("repos/$slug/git/ref/heads/$branch", account, allowed))
        require(ref.getString("ref") == "refs/heads/$branch")
        return ref.getJSONObject("object").getString("sha").also { it.gitBytes() }
    }

    private fun fetch(slug: String, head: String, account: Account?, allowed: () -> Boolean): ByteArray {
        head.gitBytes()
        val want = "want $head ofs-delta no-progress\n"
        val body = ((want.length + 4).toString(16).padStart(4, '0') + want + "000ddeepen 1\n00000009done\n")
        val bytes = get(git(slug, "git-upload-pack", account).header("Accept", "application/x-git-upload-pack-result")
            .post(body.toRequestBody("application/x-git-upload-pack-request".toMediaType())), 12 * 1024 * 1024, allowed)
        val prefix = bytes.decodeToString(0, minOf(bytes.size, 160))
        val offset = prefix.indexOf("PACK")
        require(offset >= 8 && prefix.substring(0, offset).endsWith("0008NAK\n"))
        return bytes.copyOfRange(offset, bytes.size)
    }

    fun clone(store: ProjectStore, slug: String, account: Account?, branch: String? = null,
              allowed: () -> Boolean): ProjectStore.Folder {
        require(validRepository(slug))
        val selected: String
        val head: String
        if (branch == null) {
            val refs = get(git(slug, "info/refs?service=git-upload-pack", account), 32768, allowed, headOnly = true)
            val prefix = refs.decodeToString()
            head = requireNotNull(Regex("^001e# service=git-upload-pack\n0000[0-9a-f]{4}([a-f0-9]{40}) HEAD\\x00")
                .find(prefix)).groupValues[1]
            selected = requireNotNull(Regex("symref=HEAD:refs/heads/([^\\s]+)").find(prefix)).groupValues[1]
            require(validBranch(selected))
        } else {
            selected = branch
            head = remote(slug, branch, account, allowed)
        }
        val pack = fetch(slug, head, account, allowed)
        return store.create(slug.substringAfter('/').take(90).let { if (it.first().isLetterOrDigit()) it else "Repo $it" },
            allowed) { dir ->
            ShallowCheckout(dir, allowed).unpack(head, pack, slug)
            LocalGit.attach(File(dir, ".git"), selected, head)
        }
    }

    fun pull(repo: LocalGit, state: LocalGit.State, account: Account?, allowed: () -> Boolean): String {
        val slug = requireNotNull(state.origin)
        require(state.clean && state.head != null && state.tracking == state.head)
        val next = remote(slug, state.branch, account, allowed)
        if (next != state.head) {
            val compare = JSONObject(api("repos/$slug/compare/" + state.head + "..." + next + "?per_page=1", account, allowed))
            if (compare.getString("status") != "ahead" ||
                compare.getJSONObject("merge_base_commit").getString("sha") != state.head) throw Problem(409)
            val pack = fetch(slug, next, account, allowed)
            check(allowed())
            repo.pull(state, next, pack)
        }
        return next
    }

    fun push(repo: LocalGit, state: LocalGit.State, account: Account, allowed: () -> Boolean) {
        val slug = requireNotNull(state.origin)
        val id = requireNotNull(state.head)
        val current = try { remote(slug, state.branch, account, allowed) }
            catch (e: Problem) { if (e.status == 404 || e.status == 409 && state.tracking == null) null else throw e }
        repo.checkCurrent(state)
        if (current != id) {
            if (current != state.tracking) throw Problem(409)
            val payload = GitTransfer.push(repo, state)
            val request = git(slug, "git-receive-pack", account)
                .header("Accept", "application/x-git-receive-pack-result")
                .post(payload.toRequestBody("application/x-git-receive-pack-request".toMediaType()))
            val result = get(request, 32768, allowed)
            if (!GitTransfer.confirmed(result, state.branch)) throw Problem(409)
            if (remote(slug, state.branch, account, allowed) != id) throw Problem(409)
        }
        check(allowed())
        File(repo.git, "refs/remotes/origin/" + state.branch).gitLine(id)
    }
}
