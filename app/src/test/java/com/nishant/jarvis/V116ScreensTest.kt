package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/** v1.16 real Robolectric renders (1080x2340) → build/screens/v116_*.png: structured chat answer, Settings › Memory, photo Q&A. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class V116ScreensTest {
    private fun save(b: Bitmap, name: String) { val f = File("build/screens/$name.png"); f.parentFile?.mkdirs(); FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
    private fun layout(v: View, w: Int, h: Int) { repeat(2) { v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)); v.layout(0, 0, w, h); idle() } }
    private fun shot(a: Activity, name: String, w: Int = 1080, h: Int = 2340, scrollToEnd: Boolean = false) {
        idle(); val v = a.window.decorView; layout(v, w, h)
        if (scrollToEnd) { scrolls(v).filter { it.isShown }.forEach { it.scrollTo(0, (it.getChildAt(0)?.height ?: 0) - it.height) }; idle() }
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); v.draw(Canvas(b)); save(b, name)
    }
    private fun scrolls(v: View): List<ScrollView> = when (v) { is ScrollView -> listOf(v) + (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }
        is ViewGroup -> (0 until v.childCount).flatMap { scrolls(v.getChildAt(it)) }; else -> emptyList() }
    private fun texts(v: View): List<String> = when (v) { is TextView -> listOf(v.text.toString()); is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }; else -> emptyList() }
    private fun prefs() {
        val ctx = RuntimeEnvironment.getApplication()
        Prefs.init(ctx); PowerPack.init(ctx); BrainEngine.init(ctx)
        Prefs.onboarded = true; Prefs.introSeen = true; Prefs.userName = "Nishant"; Prefs.apiKey = "test"; Prefs.greeting = false; Prefs.callBoss = true
    }

    private val longAnswer = """Photosynthesis mein plant dhoop, paani aur hawa ki CO2 se apna khana (glucose) banata hai, Boss, aur badle mein oxygen chhodta hai.

**Kaise hota hai:**
1. **Roshni pakadna:** patton ka chlorophyll sunlight absorb karta hai
2. **Paani todna:** jadon se aaya paani H aur O mein toot-ta hai, O2 bahar
3. **Khana banana:** CO2 + hydrogen se glucose banta hai

- **Kahan:** patton ke chloroplast mein
- **Exam tip:** equation yaad rakho

```
6CO2 + 6H2O + light -> C6H12O6 + 6O2
```
Aur example chahiye, ya diagram wala short note?"""

    @Test fun chatWithLongStructuredAnswer() {
        prefs()
        Prefs.persona = Persona.JARVIS
        val a = Robolectric.buildActivity(MainActivity::class.java, Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).setAction(MainActivity.ACTION_LISTEN)).setup().get()
        idle()
        Assistant.addLog("YOU", "kal exam hai, photosynthesis samjhao example ke saath")
        Assistant.addLog("JARVIS", longAnswer)
        Assistant.addLog("YOU", "125 guna 8 kitna hota hai")
        Assistant.addLog("JARVIS", Calc.answer("125 guna 8 kitna hota hai")!!)
                Assistant.addLog("YOU", "aur iska ek real life example do")
        Assistant.addLog("JARVIS", "Ghar ka money plant hi lo, Boss: dhoop wali khidki pe rakhoge to tez badhega, andhere mein peela padega. Wahi photosynthesis hai.")
        idle()
        shot(a, "v116_chat_structured", scrollToEnd = true)
        val all = texts(a.window.decorView).joinToString("\n")
        assertTrue(all, all.contains("6CO2 + 6H2O") && !all.contains("**Kaise"))
        println("SPOKEN: " + SpeakShort.of(longAnswer))
        // the "📖 Poora jawab" reader for the long answer
        val d = AnswerSheet.show(a, "JARVIS", longAnswer); idle()
        val dv = d.window!!.decorView; layout(dv, 1080, 2340)
        Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888).also { dv.draw(Canvas(it)); save(it, "v116_answer_reader") }
        d.dismiss()
    }

    @Test fun memorySettings() {
        prefs()
        BrainEngine.memory.clear(); BrainEngine.convo.clear()
        listOf("mera YouTube channel Phone to Code hai", "mera phone Samsung Galaxy M06 hai, laptop nahi hai", "kal (27 Oct) maths ka exam hai", "mujhe Hinglish mein jawab pasand hai", "meri behen ka birthday 5 March ko hai")
            .forEach { BrainEngine.memory.add(it) }
        repeat(9) { BrainEngine.convo.add(Persona.JARVIS, "sawaal $it", "jawab $it") }
        repeat(4) { BrainEngine.convo.add(Persona.FRIDAY, "hook $it", "jawab $it") }
        val a = Robolectric.buildActivity(MemoryActivity::class.java).setup().get()
        shot(a, "v116_memory")
        shot(a, "v116_memory_bottom", scrollToEnd = true)
        val all = texts(a.window.decorView).joinToString("\n")
        assertTrue(all, all.contains("Phone to Code") && all.contains("(5)") && all.contains("9 baatein yaad"))
    }

    @Test fun imageQuestionAnswer() {
        prefs()
        Prefs.persona = Persona.FRIDAY
        val a = Robolectric.buildActivity(ImageAskActivity::class.java, Intent(RuntimeEnvironment.getApplication(), ImageAskActivity::class.java).putExtra(ImageAskActivity.EXTRA_Q, "Is photo mein kya hai?")).setup().get()
        shot(a, "v116_image_empty")
        val f = File(System.getenv("V116_PHOTO") ?: "/home/user/tab/files/jarvis_v1.16_screens/sample_photo.jpg")
        val bmp = if (f.exists()) BitmapFactory.decodeFile(f.path) else Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF335566.toInt()) }
        a.setImage(bmp)
        a.showAnswer("Is photo mein kya hai?", System.getenv("V116_ANSWER") ?: "Ye ek raat wala cozy desk setup hai, Boss: laptop, lamp aur ek plant.\n\n- **Laptop** khula hai, screen pe code\n- **Lamp** se warm light\n- **Plant** side mein, vibe aesthetic 😉", speak = false)
        a.showAnswer("Isme kaun si cheez sabse mehengi hogi?", "Laptop, Boss. Baaki lamp aur plant ₹500-1500 ke beech mil jayenge.", speak = false)
        shot(a, "v116_image_answer", scrollToEnd = true)
        Prefs.persona = Persona.JARVIS
    }
}
