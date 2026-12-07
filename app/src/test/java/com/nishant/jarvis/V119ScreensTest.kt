package com.nishant.jarvis

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.robolectric.RuntimeEnvironment
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V119ScreensTest {
    private fun fx(name: String) = javaClass.getResource("/trip/$name")!!.readText()
    private fun all(v: View): String = if (v is TextView) v.text.toString() + "\n" else if (v is ViewGroup) (0 until v.childCount).joinToString("") { all(v.getChildAt(it)) } else ""
    private fun save(v: View, name: String, w: Int = 1080, h: Int = 2340) {
        repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h) }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(bmp))
        val path = File("build/screens/$name"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun saveTall(root: View, name: String) {
        fun scroll(v: View): ScrollView? = if (v is ScrollView) v else if (v is ViewGroup) (0 until v.childCount).firstNotNullOfOrNull { scroll(v.getChildAt(it)) } else null
        val content = scroll(root)!!.getChildAt(0)
        content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val h = content.measuredHeight.coerceIn(800, 9000)
        content.layout(0, 0, 1080, h)
        val bmp = Bitmap.createBitmap(1080, h, Bitmap.Config.ARGB_8888); val c = Canvas(bmp); c.drawColor(UiKit.BG); content.draw(c)
        val path = File("build/screens/$name"); path.parentFile?.mkdirs(); FileOutputStream(path).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun sample(days: Int = 5, budget: Int = 8000, mode: TripMode = TripMode.OWN_BIKE, created: Long = 1793098000000): TripResult {
        val r = TripParse2.osrm(fx("osrm_delhi_manali.json"))!!
        val req = TripRequest("Delhi", "Manali", days, budget, 2, mode, peopleGuessed = false)
        val split = TripDays.split(req, "Delhi", "Manali", r)
        split.days.firstOrNull { it.stopName.isBlank() }?.stopName = "Bilaspur"
        split.days.filter { it.stopName.isBlank() }.forEach { it.stopName = "Bilaspur" }
        val w = listOf("Saaf 12–24°C", "Halke badal 6–17°C", "Saaf 3–14°C", "Baarish 4–12°C, baarish 60%", "Saaf 12–25°C")
        split.days.forEachIndexed { i, d -> d.weather = w[i % w.size] }
        val pois = TripParse2.overpass(fx("overpass_sample.json"))
        return TripResult("t$created", created, req, TripParse2.nominatim(fx("nominatim_delhi.json"))!!, TripParse2.nominatim(fx("nominatim_manali.json"))!!, r,
            TripMath.totalHours(r, mode), TripMath.cost(req, r.km), split.days, pois, TripPlanner.offlineItinerary(req, "Manali", split.days, pois), false,
            listOfNotNull(split.warning), TripTips.safety(mode, "Manali"), TripTips.packing(mode, 3.0, 25.0, 60, "Manali"), "2026-10-28")
    }

    @After fun reset() { TripActivity.testResult = null; TripActivity.liveMap = true }

    @Test fun tripInputAsksOneQuestion() {
        val intent = Intent(RuntimeEnvironment.getApplication(), TripActivity::class.java).putExtra(TripActivity.EXTRA_QUERY, "ek trip plan karna hai")
        val a = Robolectric.buildActivity(TripActivity::class.java, intent).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val text = all(a.window.decorView)
        assertTrue(text, text.contains("🧭 Trip Planner")); assertTrue(text, text.contains("Kahan jaana hai?"))   // v1.62: only the destination is ever asked (mode/days get defaults)
        assertTrue(text, text.contains("Apni bike")); assertTrue(text, text.contains("Plan banao")); assertTrue(text, text.contains("Meri Trips"))
        save(a.window.decorView, "v119_trip_input.png"); a.finish()
    }

    @Test fun tripResultAndCostCard() {
        TripActivity.liveMap = false
        val t = sample(budget = 6000)
        TripActivity.testResult = t
        val a = Robolectric.buildActivity(TripActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val text = all(a.window.decorView)
        assertTrue(text, text.contains("Delhi → Manali")); assertTrue(text, text.contains("527 km one-way"))
        assertTrue(text, text.contains("Google Maps mein kholo")); assertTrue(text, text.contains("Din 1:")); assertTrue(text, text.contains("Petrol"))
        assertTrue(text, text.contains("zyada")); assertTrue(text, text.contains("andaza")); assertTrue(text, text.contains("OpenStreetMap"))
        assertTrue(text, text.contains("Indian Oil") || text.contains("Bharat Petroleum"))
        save(a.window.decorView, "v119_trip_result.png")
        saveTall(a.window.decorView, "v119_trip_result_full.png")
        val card = a.costCard(t.cost)
        val holder = android.widget.FrameLayout(a).apply { setBackgroundColor(UiKit.BG); setPadding(48, 48, 48, 48); addView(card) }
        holder.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        save(holder, "v119_cost_card.png", 1080, holder.measuredHeight)
        val png = a.renderPng(t, File("build/screens/v119_share_card.png")); assertTrue(png.length() > 10_000)
        a.finish()
    }

    @Test fun meriTrips() {
        val ctx = RuntimeEnvironment.getApplication()
        TripStore.save(ctx, sample(created = 1793098000000))
        TripStore.save(ctx, sample(days = 4, mode = TripMode.RENT_BIKE, created = 1793099000000))
        assertEquals(2, TripStore.list(ctx).size)
        val a = Robolectric.buildActivity(TripListActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val text = all(a.window.decorView)
        assertTrue(text, text.contains("📒 Meri Trips")); assertTrue(text, text.contains("Delhi → Manali")); assertTrue(text, text.contains("Kiraye ki bike"))
        save(a.window.decorView, "v119_meri_trips.png"); a.finish()
    }

    @Test fun remoteHelpMentionsTripAndRates() {
        val a = Robolectric.buildActivity(RemoteHelpActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()
        val text = all(a.window.decorView)
        assertTrue(text, text.contains("Manali trip plan kar bike se")); assertTrue(text, text.contains("bitcoin ka rate"))
        a.finish()
    }
}
