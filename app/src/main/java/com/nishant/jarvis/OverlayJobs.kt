package com.nishant.jarvis

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory

/**
 * v1.50: long jobs that run from the overlay without opening the app (his words: "bolu 3d model bana de — mtlb mujhe app open karne
 * ki jarurat na ho"). The job runs in the background, the HUD shows "⚙️ …" and stays awake, the result lands as a preview / button on
 * the overlay card and JARVIS says "Sir, task done" + the result. Opening the big screen is his tap, not automatic.
 */
object OverlayJobs {
    /** The overlay session is up and the JARVIS app itself is not on screen → keep the work on the overlay. */
    fun inOverlay(): Boolean = OverlaySession.awake && !(try { PowerPack.isAppForeground() } catch (_: Throwable) { false })

    const val OPEN_3D = "__overlay_open3d:"
    const val OPEN_IMAGE = "__overlay_openimg:"

    /** "3D model bana de" from the overlay: the part plan is built in the background (same Gen3D ladder as the 3D screen), the viewer opens only on tap. */
    fun model3D(subject: String, hq: Boolean = false) {
        val c = Creations.new(Creation.KIND_MODEL, subject, subject)
        val job = Assistant.overlayJobStart("3D model: ${subject.take(24)}")
        Assistant.say("3D model bana raha hoon sir, 20 se 40 second. Overlay pe hi bataunga, app kholne ki zarurat nahi.")
        Assistant.io.execute {
            val r = try {
                val out = Gen3D.spec(c.prompt) { }
                c.code.writeText(out.spec.json().toString())
                Result.success(out)
            } catch (e: Throwable) { Result.failure(e) }
            r.onSuccess { out ->
                JarvisHud.resultChips(listOf(HudCore.Chip("🧊 3D dekho", OPEN_3D + c.id)))
                val route = if (out.route.startsWith("template")) "built-in accurate model" else if (out.route == "gemini") "Gemini ka parts plan" else "free AI parts plan"
                Assistant.overlayJobEnd(job, true, "${subject} ka 3D model ready hai, ${out.spec.parts.size} parts, $route. Ghuma ke dekhne ke liye overlay pe 3D dekho dabao.")
            }
            r.onFailure { e ->
                val m = e.message.orEmpty()
                val why = when {
                    m.contains("quota") || m.contains("429") -> "Free AI limit abhi khatam hai, thodi der baad bolo."
                    m.contains("key") -> "Gemini key check karo, Settings mein."
                    else -> "Internet slow hai ya naam samajh nahi aaya. Simple naam se bolo, jaise 3D car."
                }
                Assistant.addLog("SYS", "3D (overlay) error: ${m.take(100)}")
                Assistant.overlayJobEnd(job, false, why)
            }
        }
    }

    /** An image made from the overlay: preview on the card instead of the image screen. */
    fun showImage(c: Creation) {
        val bmp = try { BitmapFactory.decodeFile(c.image.path, BitmapFactory.Options().apply { inSampleSize = 4 }) } catch (_: Throwable) { null }
        JarvisHud.showPreview(bmp) { open(OPEN_IMAGE + c.id) }
        JarvisHud.resultChips(listOf(HudCore.Chip("🖼️ Bada dekho", OPEN_IMAGE + c.id)))
    }

    /** A result button on the overlay card: opens the big screen (his tap). true = it was one of ours. */
    fun open(command: String): Boolean {
        val ctx: Context = Assistant.app
        val i = when {
            command.startsWith(OPEN_3D) -> Intent(ctx, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, command.removePrefix(OPEN_3D))
            command.startsWith(OPEN_IMAGE) -> Intent(ctx, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_ID, command.removePrefix(OPEN_IMAGE))
            else -> return false
        }
        Actions.launch(i)
        return true
    }
}

/**
 * v1.50 audit (his ask: "sare features overlay par hi chal jaye"): every JARVIS screen a voice tool can open, and why it still needs
 * that screen. Everything NOT here runs from the overlay already (same router + tools as the in-app chat). V150Test scans the
 * tool code so a new screen-opening tool cannot slip in without a row.
 */
object OverlayAudit {
    enum class Way { OVERLAY, OVERLAY_PREVIEW, NEEDS_SCREEN }
    data class Row(val feature: String, val way: Way, val why: String)

    /** Activity simple name → what it is + why it needs a full screen. */
    val SCREENS: Map<String, Row> = linkedMapOf(
        "Model3DActivity" to Row("3D model dekhna / parts / camera", Way.OVERLAY_PREVIEW, "banana ab overlay pe (background); ghuma ke dekhne ka 3D viewer WebView screen hai, sirf '3D dekho' tap pe"),
        "ImageActivity" to Row("AI image", Way.OVERLAY_PREVIEW, "image overlay card pe dikhti hai; bada dekhna / edit sirf tap pe"),
        "SceneActivity" to Row("3D scene / scene video", Way.NEEDS_SCREEN, "WebGL scene studio + camera moves ek WebView screen mein chalte hai"),
        "AutoEditActivity" to Row("Auto edit / Friday editor", Way.NEEDS_SCREEN, "video chunna (file picker) + timeline"),
        "V165EditorActivity" to Row("Timeline editor (v1.65)", Way.NEEDS_SCREEN, "clips / text / stickers khud kheenchna = touch timeline"),
        "FridayManagerActivity" to Row("Creator desk", Way.NEEDS_SCREEN, "lambi lists / drafts ki screen"),
        "GalleryActivity" to Row("Gallery", Way.NEEDS_SCREEN, "photos ka grid"),
        "TripActivity" to Row("Trip planner", Way.NEEDS_SCREEN, "map + din-wise plan"),
        "SettingsActivity" to Row("Settings / voice choose", Way.NEEDS_SCREEN, "settings ki screen"),
        "SelfCheckActivity" to Row("Self-check", Way.NEEDS_SCREEN, "permission buttons system screens kholte hai"),
        "EdithActivity" to Row("Friday code chat (app/website banana)", Way.NEEDS_SCREEN, "code preview WebView + files"),
        "MainActivity" to Row("Friday app kholo", Way.NEEDS_SCREEN, "usne khud app maanga"),
        "WakeTestActivity" to Row("Wake word test", Way.NEEDS_SCREEN, "log ki screen"),
        "VideoPackActivity" to Row("Video pack", Way.NEEDS_SCREEN, "clips chunna + export"),
        "PostSchedulerActivity" to Row("Post scheduler", Way.NEEDS_SCREEN, "date/time picker + caption box"),
        "AutoPilotActivity" to Row("AutoPilot", Way.NEEDS_SCREEN, "steps ki list + approve buttons"),
        "DesignActivity" to Row("Design / thumbnail", Way.NEEDS_SCREEN, "photo chunna + canvas"),
        "PowerActivity" to Row("Power tools screens", Way.NEEDS_SCREEN, "tool ki apni screen"),
        "WallpaperActivity" to Row("Wallpaper preview", Way.NEEDS_SCREEN, "system wallpaper set karne se pehle preview"),
        "ToolsActivity" to Row("Look / tools", Way.NEEDS_SCREEN, "settings jaisi screen"),
        "RadarActivity" to Row("Radar / ISS map", Way.NEEDS_SCREEN, "live map"),
        "AppForgeActivity" to Row("App Forge", Way.NEEDS_SCREEN, "code + build screen"),
        "RepoAiActivity" to Row("Repo AI", Way.NEEDS_SCREEN, "repo report + chat box (lamba text)"),
        "RemoteActivity" to Row("Remote Friday", Way.NEEDS_SCREEN, "PIN set karna"),
    )

    /** What already works from the overlay (no screen): same router + tools as the app. */
    val OVERLAY_ROWS: List<Row> = listOf(
        Row("Phone control (apps kholna, call/SMS/WhatsApp, torch, volume, wifi, alarm, timer, reminders, notes)", Way.OVERLAY, "seedha tool / system intent"),
        Row("Sawaal-jawab, Gemini chat, live score, news, weather, maths", Way.OVERLAY, "jawab overlay pe likha + bola"),
        Row("Screen padhna (\"screen pe kya hai\")", Way.OVERLAY, "screenshot + vision, jawab overlay pe"),
        Row("YouTube/Insta search, music, media keys", Way.OVERLAY, "doosra app khulta hai (wahi maanga tha)"),
        Row("AI image banana", Way.OVERLAY_PREVIEW, "background mein banti hai, preview overlay card pe"),
        Row("3D model banana", Way.OVERLAY_PREVIEW, "background mein parts plan, '🧊 3D dekho' button overlay pe"),
        Row("Translator, Bhasha, persona switch (Friday)", Way.OVERLAY, "same router"),
    )
}
