package com.nishant.jarvis

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Looper
import android.provider.OpenableColumns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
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

/** v1.1 smoke: gallery, full-screen image, 3D viewer screen, share provider, send intents. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class CreationScreensTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS)
        Prefs.onboarded = true
        Creations.dir(app).listFiles()?.forEach { it.delete() }
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun fakeImage(title: String): Creation {
        val c = Creations.new(Creation.KIND_IMAGE, title, "A majestic lion, golden hour, photorealistic")
        val b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b); cv.drawColor(Color.rgb(20, 40, 60))
        cv.drawCircle(256f, 256f, 160f, Paint().apply { color = Color.rgb(230, 160, 40) })
        FileOutputStream(c.image).use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return c
    }

    private fun fakeModel(title: String): Creation {
        val c = Creations.new(Creation.KIND_MODEL, title, title)
        c.code.writeText("function createModel(THREE){ const g=new THREE.Group(); g.add(new THREE.Mesh(new THREE.BoxGeometry(1,1,1), new THREE.MeshStandardMaterial())); return g; }")
        c.glb.writeBytes(ByteArray(64) { it.toByte() })
        val b = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        FileOutputStream(c.png).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return c
    }

    private fun shot(a: Activity, name: String) {
        idle()
        val v = a.window.decorView
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 1080, 2340)
        val b = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(b))
        val f = File("build/screens/$name.png"); f.parentFile?.mkdirs()
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun creationsStoreAndList() {
        val i = fakeImage("sher")
        Thread.sleep(5)
        val m = fakeModel("car")
        val all = Creations.all(app)
        assertEquals(2, all.size)
        assertEquals(m.id, Creations.last(app)!!.id)
        assertEquals(listOf(m.png.name, m.glb.name), m.shareFiles().map { it.name })
        assertEquals(listOf(i.image.name), i.shareFiles().map { it.name })
    }

    @Test fun shareProviderServesFiles() {
        val c = fakeImage("sher")
        val p = Robolectric.setupContentProvider(ShareProvider::class.java, ShareProvider.AUTHORITY)
        val uri = ShareProvider.uri(c.image)
        assertEquals("image/jpeg", p.getType(uri))
        p.query(uri, null, null, null, null).use { cur ->
            assertTrue(cur.moveToFirst())
            assertEquals(c.image.name, cur.getString(cur.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)))
            assertEquals(c.image.length(), cur.getLong(cur.getColumnIndexOrThrow(OpenableColumns.SIZE)))
        }
        assertNotNull(p.openFile(uri, "r"))
        assertEquals("model/gltf-binary", ShareProvider.mime("x.glb"))
    }

    @Test fun sendIntents() {
        val m = fakeModel("car")
        val i = Sender.buildIntent(m.shareFiles(), "hi")
        assertEquals(Intent.ACTION_SEND_MULTIPLE, i.action)
        assertEquals(2, i.clipData!!.itemCount)
        assertTrue(i.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val single = Sender.buildIntent(fakeImage("sher").shareFiles(), null)
        assertEquals(Intent.ACTION_SEND, single.action)
        assertEquals("image/jpeg", single.type)
    }

    @Test fun screensOpen() {
        val img = fakeImage("Sher")
        val model = fakeModel("Red sports car")
        val g = Robolectric.buildActivity(GalleryActivity::class.java).setup()
        shot(g.get(), "gallery")
        g.pause().stop().destroy()
        val ia = Robolectric.buildActivity(ImageActivity::class.java, Intent(app, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_ID, img.id)).setup()
        shot(ia.get(), "image_view")
        ia.pause().stop().destroy()
        val ma = Robolectric.buildActivity(Model3DActivity::class.java, Intent(app, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, model.id)).setup()
        idle()
        assertTrue(!ma.get().isFinishing)
        ma.pause().stop().destroy()
        // unknown id finishes cleanly instead of crashing
        val bad = Robolectric.buildActivity(Model3DActivity::class.java, Intent(app, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, "nope")).setup()
        assertTrue(bad.get().isFinishing)
    }

    @Test fun mainShowsGalleryButton() {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        a.findViewById<android.view.View>(R.id.galleryBtn).performClick()
        assertEquals(GalleryActivity::class.java.name, shadowOf(a).nextStartedActivity.component!!.className)
    }
}
