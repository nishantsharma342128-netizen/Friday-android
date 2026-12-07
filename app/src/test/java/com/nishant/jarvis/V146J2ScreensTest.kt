package com.nishant.jarvis

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.TimeZone

/** v1.46 J2 screenshots: the share-target wallpaper dialog, the briefing notification card and the WhatsApp read-out card (HUD answer style). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xhdpi")
class V146J2ScreensTest {
    private val app: Application = org.robolectric.RuntimeEnvironment.getApplication()
    private val outDir = File("/tmp/v146/j2/screens").let { if (it.parentFile?.exists() == true) it else File("build/screens146j2") }
    private fun save(b: Bitmap, name: String) { outDir.mkdirs(); FileOutputStream(File(outDir, name)).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun render(v: View, w: Int): Bitmap {
        v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)); v.layout(0, 0, w, v.measuredHeight)
        val b = Bitmap.createBitmap(w, maxOf(1, v.measuredHeight), Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); return b
    }
    private fun card(title: String, body: String, bg: Int, fg: Int, accent: Int): View = LinearLayout(app).apply {
        orientation = LinearLayout.VERTICAL; setPadding(36, 30, 36, 30); setBackgroundColor(bg)
        addView(TextView(app).apply { text = title; textSize = 17f; setTextColor(accent); paint.isFakeBoldText = true })
        addView(TextView(app).apply { text = body; textSize = 14f; setTextColor(fg); setPadding(0, 16, 0, 0); setLineSpacing(4f, 1f) })
    }
    @Test fun briefingCard() {
        val tz = TimeZone.getTimeZone("Asia/Kolkata")
        val now = java.util.Calendar.getInstance(tz).apply { clear(); set(2026, 10, 1, 8, 0) }.timeInMillis
        val o = J2Brief.compose(now, tz, "Nishant", "Delhi mein abhi 21°C, saaf aasmaan, hawa 8 km/h.", listOf("India ne Australia ko 3-0 se haraya - Times", "ISRO ka naya mission launch - DD News", "Petrol ke daam 1 rupaye kam - ABP"),
            listOf(J2Brief.Rem(now + 2 * 3600_000L, "Mummy ko call karna"), J2Brief.Rem(now + 10 * 3600_000L, "Reel post karni hai")), listOf(J2Brief.Ev("College project meeting", now + 3 * 3600_000L, false)))
        save(render(card("☀️ JARVIS briefing", o.card, Color.rgb(16, 22, 34), Color.rgb(225, 232, 240), Color.rgb(90, 200, 250)), 720), "j2_briefing_card.png")
    }
    @Test fun whatsappCard() {
        val now = System.currentTimeMillis()
        val (c, _) = J2Wa.format(listOf(J2Wa.Msg("Rahul", "Bhai kal 7 baje gym chalega?", now - 5 * 60_000L), J2Wa.Msg("Mummy", "Khana kha liya?", now - 12 * 60_000L, "Family"), J2Wa.Msg("Amit", "Notes bhej de PDF wale", now - 40 * 60_000L)), null, now)
        save(render(card("🤖 JARVIS", c, Color.rgb(10, 14, 22), Color.rgb(220, 230, 240), Color.rgb(0, 229, 255)), 720), "j2_whatsapp_card.png")
    }
    @Test fun scoreAlertAndBill() {
        save(render(card("🏏 WICKET! IND 52/2", "🏏 WICKET! IND 52/2\n🏏 IND ke 50 run poore! 52/2\nIND 52/2 (8.3 ov)", Color.WHITE, Color.rgb(40, 40, 40), Color.rgb(200, 40, 40)), 720), "j2_score_alert.png")
        val t = J2Bill.total("BIG BAZAAR\nSub Total 900.00\nGST 45.00\nGrand Total 945.00")!!
        save(render(card("🧾 Bill total", "Bill ka total: ${t.rs()} (${t.label})", Color.rgb(10, 14, 22), Color.rgb(220, 230, 240), Color.rgb(0, 229, 255)), 720), "j2_bill_total.png")
    }
    @Test fun wallpaperShareDialog() {
        val i = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/jpeg").putExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri.parse("content://x/y.jpg"))
        org.robolectric.Robolectric.buildActivity(V146J2WallShareActivity::class.java, i).setup()
        val d = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()!!
        val v = d.window!!.decorView
        val b = render(v, 640)
        val out = Bitmap.createBitmap(720, b.height + 80, Bitmap.Config.ARGB_8888); Canvas(out).apply { drawColor(Color.rgb(60, 60, 64)); drawBitmap(b, 40f, 40f, null) }
        save(out, "j2_share_wallpaper_dialog.png")
    }
}
