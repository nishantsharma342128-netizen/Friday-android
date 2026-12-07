package com.nishant.jarvis

import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder

/*
 * v1.60.1 — Instagram "API setup with Unified login" (Meta, Nov 2026: new apps no longer get "Instagram login").
 * The dashboard gives a system-user access token (SUAT, "EAA…", Expiration: Never) that works only on graph.facebook.com;
 * /me is the system user, so the Instagram account(s) come from /me/assigned_instagram_accounts (with two fallbacks).
 * The old Instagram-login token (IG…, graph.instagram.com, 60-day refresh) keeps its v1.60 path unchanged.
 * Pure Kotlin (JVM-tested in V1601Test). Tokens are never logged and only ever go to graph.facebook.com / graph.instagram.com / rupload.facebook.com.
 */
object IgKind {
    const val IG = "ig"        // Instagram API with Instagram Login (graph.instagram.com)
    const val SUAT = "suat"    // Instagram API with Unified Login — system-user token (graph.facebook.com)
    const val UNKNOWN = "?"
    /** By prefix: IG… = Instagram-login token, EAA… = Facebook/Unified token; anything else is probed. */
    fun detect(token: String): String {
        val t = token.trim()
        return when {
            t.startsWith("IG") -> IG
            t.startsWith("EAA") -> SUAT
            else -> UNKNOWN
        }
    }
}

object IgUnified {
    const val DEAD_LINE = "Insta token band ho gaya — Meta dashboard se naya Generate token karke paste karo"
    private val V = IgApi.VERSION
    private val FB = IgApi.FB_GRAPH
    private fun bearer(t: String) = mapOf("Authorization" to "Bearer $t")
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    // ---- probes for a token with no known prefix (one cheap GET per host)
    fun probeIgReq(token: String) = IgApi.meReq(token)
    fun probeFbReq(token: String) = SocialHttp.Req("GET", "$FB/$V/me?fields=id", bearer(token))

    // ---- account discovery for a system-user token
    fun assignedReq(token: String) = SocialHttp.Req("GET", "$FB/$V/me/assigned_instagram_accounts?fields=id,username", bearer(token))
    fun bizReq(token: String) = SocialHttp.Req("GET", "$FB/$V/me?fields=client_business_id", bearer(token))
    fun bizAccountsReq(token: String, biz: String) = SocialHttp.Req("GET", "$FB/$V/${enc(biz)}/instagram_accounts?fields=id,username", bearer(token))
    fun pagesReq(token: String) = SocialHttp.Req("GET", "$FB/$V/me/accounts?fields=" + enc("instagram_business_account{id,username}"), bearer(token))
    fun usernameReq(token: String, igId: String) = SocialHttp.Req("GET", "$FB/$V/${enc(igId)}?fields=username", bearer(token))

    /** {"data":[{"id","username"}]} → accounts (type unknown with this token). */
    fun parseList(body: String): List<IgApi.Account> = try {
        val a = JSONObject(body).optJSONArray("data") ?: return emptyList()
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
            val id = o.optString("id"); if (id.isBlank()) null else IgApi.Account(id, o.optString("username"), "")
        }
    } catch (_: Exception) { emptyList() }
    fun parseBiz(body: String): String? = try { JSONObject(body).optString("client_business_id").ifBlank { null } } catch (_: Exception) { null }
    fun parsePages(body: String): List<IgApi.Account> = try {
        val a = JSONObject(body).optJSONArray("data") ?: return emptyList()
        (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("instagram_business_account") }.mapNotNull { o ->
            val id = o.optString("id"); if (id.isBlank()) null else IgApi.Account(id, o.optString("username"), "")
        }
    } catch (_: Exception) { emptyList() }

    /** Reel upload target: Meta's returned uri when it is on rupload.facebook.com, else the documented one. Never another host. */
    fun ruploadUri(returned: String, containerId: String): String =
        if (Regex("^https://rupload\\.facebook\\.com/").containsMatchIn(returned)) returned else "${IgApi.RUPLOAD}/$V/$containerId"

    private fun send(http: SocialHttp.Client, req: SocialHttp.Req): SocialHttp.Resp {
        val host = Regex("^https://([^/]+)/").find(req.url)?.groupValues?.get(1).orEmpty()
        require(host in IgApi.TOKEN_HOSTS) { "token sirf Meta ko jaata hai" }
        return try { http.send(req) } catch (e: IOException) { throw SocialHttp.Failure("Net nahi — phir try karo.", 0, retryable = true) }
    }
    private fun dead(r: SocialHttp.Resp) = r.code == 401 || r.json().optJSONObject("error")?.optInt("code") == 190

    /**
     * Every Instagram account this system-user token can post to, in Meta's order, de-duplicated.
     * 1) /me/assigned_instagram_accounts  2) /me?fields=client_business_id → /{biz}/instagram_accounts  3) /me/accounts → instagram_business_account.
     */
    fun discover(http: SocialHttp.Client, token: String): List<IgApi.Account> {
        val t = token.trim()
        var lastErr = ""   // v1.60.2: Meta's own words from the last route that answered with an error (never the token)
        fun note(r: SocialHttp.Resp) { metaError(r, t)?.let { lastErr = it } }
        val r1 = send(http, assignedReq(t))
        if (dead(r1)) throw IgApi.failure(r1, IgKind.SUAT)
        note(r1)
        var accs = if (r1.code == 200) parseList(r1.body) else emptyList()
        if (accs.isEmpty()) {
            val rb = send(http, bizReq(t)); note(rb)
            val biz = if (rb.code == 200) parseBiz(rb.body) else null
            if (biz != null) send(http, bizAccountsReq(t, biz)).let { note(it); if (it.code == 200) accs = parseList(it.body) }
        }
        if (accs.isEmpty()) send(http, pagesReq(t)).let { note(it); if (it.code == 200) accs = parsePages(it.body) }
        if (accs.isEmpty()) throw NoAccount(noAccountLine(lastErr), lastErr)
        accs = accs.distinctBy { it.userId }.map { a ->
            if (a.username.isNotBlank()) a else try {
                val r = send(http, usernameReq(t, a.userId)); val u = if (r.code == 200) r.json().optString("username") else ""
                a.copy(username = u.ifBlank { a.userId })
            } catch (_: SocialHttp.Failure) { a.copy(username = a.userId) }
        }
        return accs
    }

    // ---------------------------------------------------------------- v1.60.2: connect by Instagram account ID
    /**
     * Discovery found nothing (a non-admin system user gets only instagram_* permissions — no pages_show_list / business_management,
     * so Meta lists no account). The token can still post to an account ID he copies from Business settings.
     */
    class NoAccount(line: String, val metaErr: String) : SocialHttp.Failure(line)
    const val ID_HINT = "Insta account ID daalo (Business settings › Accounts › Instagram accounts › phonetocode › ID: 1784…)"
    const val ID_LINK = "Account ID se jodo"
    const val ID_BAD = "Sirf number daalo — jaise 17841400000000000 (Business settings › Instagram accounts › account › ID)"
    fun noAccountLine(metaErr: String) = "Token sahi hai par koi Insta account nahi mila" + (if (metaErr.isNotBlank()) " (Meta: $metaErr)" else "") +
        " — neeche Insta account ID daalo (ya Meta app › Add account karke naya token)."

    /** Meta's error.message + code, short, with anything token-like scrubbed. Null when the answer carries no error. */
    fun metaError(r: SocialHttp.Resp, token: String = ""): String? {
        val e = r.json().optJSONObject("error") ?: return null
        var m = e.optString("message").trim()
        if (token.isNotBlank()) m = m.replace(token, "***")
        m = m.replace(Regex("\\b(EAA|IG)[A-Za-z0-9_\\-]{12,}"), "***").replace(Regex("\\s+"), " ")
        if (m.length > 110) m = m.take(107).trimEnd() + "…"
        val code = e.optInt("code", 0)
        return when {
            m.isBlank() && code == 0 -> "HTTP ${r.code}"
            m.isBlank() -> "#$code"
            code != 0 && !m.startsWith("(#$code)") -> "$m (#$code)"
            else -> m
        }
    }

    /** The ID box: spaces stripped, digits only (5–25 of them). Null = not an ID. */
    fun parseIgId(raw: String): String? {
        val s = raw.replace(Regex("\\s+"), "")
        return if (s.length in 5..25 && s.all { it in '0'..'9' }) s else null
    }
    fun idReq(token: String, igId: String) = SocialHttp.Req("GET", "$FB/$V/${enc(igId)}?fields=id,username", bearer(token))

    /** GET /{id}?fields=id,username with the system-user token → the account, or Meta's error in one Hinglish line. */
    fun byId(http: SocialHttp.Client, token: String, rawId: String): IgApi.Account {
        val t = token.trim()
        val id = parseIgId(rawId) ?: throw SocialHttp.Failure(ID_BAD)
        val r = send(http, idReq(t, id))
        val o = if (r.code == 200) r.json() else null
        val gotId = o?.optString("id").orEmpty()
        if (o == null || gotId.isBlank() || o.has("error")) {
            val why = metaError(r, t) ?: "HTTP ${r.code}"
            throw SocialHttp.Failure("Is ID se Insta account nahi juda — Meta: $why", r.json().optJSONObject("error")?.optInt("code") ?: r.code)
        }
        return IgApi.Account(gotId, o.optString("username").ifBlank { gotId }, "")
    }

    /** What a pasted token is, by prefix, else one cheap GET on each Meta host. */
    data class Checked(val kind: String, val accounts: List<IgApi.Account>)
    fun check(http: SocialHttp.Client, token: String): Checked {
        val t = token.trim()
        when (IgKind.detect(t)) {
            IgKind.SUAT -> return Checked(IgKind.SUAT, discover(http, t))
            IgKind.IG -> return Checked(IgKind.IG, listOf(igMe(http, t)))
        }
        // unknown prefix: Instagram host first (the old path), then the Facebook host
        val ri = send(http, probeIgReq(t))
        if (ri.code == 200) IgApi.parseMe(ri.body)?.let { return Checked(IgKind.IG, listOf(it)) }
        val rf = send(http, probeFbReq(t))
        if (rf.code == 200 && rf.json().optString("id").isNotBlank()) return Checked(IgKind.SUAT, discover(http, t))
        throw SocialHttp.Failure("Ye token Instagram ya Meta dono ne nahi maana — Meta dashboard se naya Generate token karke paste karo.", rf.code, needsLogin = true)
    }
    private fun igMe(http: SocialHttp.Client, t: String): IgApi.Account {
        val r = send(http, IgApi.meReq(t))
        if (r.code != 200) throw IgApi.failure(r)
        return IgApi.parseMe(r.body) ?: throw SocialHttp.Failure("Instagram ne account nahi bataya — token Instagram login wala hai na?")
    }

    /** In-app guide (Instagram Connect dialog), Unified login. */
    const val GUIDE = "1. developers.facebook.com › Friday app › Use cases › Instagram › Customize › \"API setup with Unified login\" › Create configuration\n" +
        "2. \"Add account\" → instagram.com pe Tester invite Accept karo\n" +
        "3. Account ke saamne \"Generate token\" → token copy\n" +
        "4. Yahan paste karo. Token sirf is phone pe (encrypted), sirf Meta ko jaata hai.\n" +
        "5. Account na mile to: Business settings › Instagram accounts › account › ID copy karke yahan daalo"
}

/**
 * v1.60.1 one source of truth: the old "Connect apps" hub's YouTube / Instagram cards are the SAME connection as Studio › 📅 Autopilot.
 * Their status comes from the Autopilot accounts; their Connect opens the Autopilot sign-in / token dialog. The hub's public-feed
 * reading (latest videos by channel @handle) still runs inside the card, but it is never shown as a separate "Connected".
 */
object ConnectUnify {
    val IDS = setOf("youtube", "instagram")
    fun isAutopilot(id: String) = id in IDS
    /** What the hub's Connect / manage button does for a card. */
    sealed class Action { object YtSignIn : Action(); object IgTokenDialog : Action(); object Hub : Action() }
    fun action(id: String): Action = when (id) { "youtube" -> Action.YtSignIn; "instagram" -> Action.IgTokenDialog; else -> Action.Hub }
    const val NOT_LINE = "Connect dabao — wahi login jo Studio › 📅 Autopilot mein hai (ek hi jagah)"
    fun line(label: String?) = if (label.isNullOrBlank()) NOT_LINE else "📅 Autopilot: $label"
    /** YouTube Google sign-in refused (access_denied / 403): the Gmail isn't a test user yet. */
    const val YT_TEST_USER_LINE = "Google Cloud › Google Auth Platform › Audience › Test users mein ye Gmail add karo"
}
