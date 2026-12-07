package com.nishant.jarvis

import android.content.Context
import org.json.JSONObject

/** v1.19: trip planner + live rates inside the PIN-verified remote WhatsApp/SMS session (text only, ≤ 3 messages). */
object RemoteTrip {
    fun isTripFollowUp(pending: String) = pending.startsWith("tripq|")

    fun start(c: Context, src: RemoteEngine.Source, who: String, text: String) {
        handle(c, src, who, TripParser.parse(text))
    }
    fun followUp(c: Context, src: RemoteEngine.Source, who: String, pending: String, answer: String) {
        val parts = pending.split('|', limit = 3)
        val prev = try { TripRequest.fromJson(JSONObject(parts.getOrNull(2) ?: "{}")) } catch (_: Exception) { TripRequest() }
        handle(c, src, who, TripParser.merge(prev, answer, parts.getOrNull(1)))
    }
    private fun handle(c: Context, src: RemoteEngine.Source, who: String, p: TripParse) {
        val sender = "${src.channel}:${src.sender}"
        val prefix = RemotePersona.prefix(who)
        if (p.question != null) {
            RemoteSession.setPending(c, sender, "tripq|${p.field}|${p.req.toJson()}")
            RemoteEngine.send(c, src, "$prefix🧭 ${p.question}"); return
        }
        RemoteSession.setPending(c, sender, "")
        RemoteEngine.send(c, src, "$prefix🧭 ${p.req.from ?: "Ghar"} → ${p.req.to} plan bana raha hoon (route + kharcha), 20-40 sec…")
        val here = try { if (!Prefs.lastLat.isNaN()) LatLon(Prefs.lastLat, Prefs.lastLon) else null } catch (_: Throwable) { null }
        val t = try { TripPlanner.plan(c, p.req, if (p.req.from == null && TripStore.homeCity(c).isBlank()) here else null, withPois = false) }
            catch (e: TripPlanner.TripError) { RemoteEngine.send(c, src, "$prefix${e.message}"); return }
            catch (_: Exception) { RemoteEngine.send(c, src, "${prefix}Trip plan nahi ban paya (internet/map server). Thodi der baad dobara bhejo."); return }
        try { TripStore.save(c, t) } catch (_: Exception) {}
        if (!RemoteSession.active(c, sender)) return
        t.whatsApp().forEachIndexed { i, msg -> if (i > 0) Thread.sleep(1500); RemoteEngine.send(c, src, if (i == 0) prefix + msg else msg) }
    }

    fun rates(c: Context, src: RemoteEngine.Source, who: String, text: String) {
        val r = try { MarketRates.answer(text) } catch (_: Exception) { null }
        RemoteEngine.send(c, src, RemotePersona.prefix(who) + (r ?: "Rate abhi nahi mila (internet). Thodi der baad bhejo."))
    }
}
