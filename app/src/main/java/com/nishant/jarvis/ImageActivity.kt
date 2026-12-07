package com.nishant.jarvis

import android.app.Activity
import android.app.AlertDialog
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast

/** Full-screen view of a generated image with WhatsApp / Email / Share / Delete. */
class ImageActivity : Activity() {
    companion object { const val EXTRA_ID = "id" }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val c = intent.getStringExtra(EXTRA_ID)?.let { Creations.get(it, this) }
        if (c == null || !c.image.exists()) { Toast.makeText(this, "Image nahi mili", Toast.LENGTH_SHORT).show(); finish(); return }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(getColor(R.color.bg)) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(context, 14), Ui.dp(context, 8), Ui.dp(context, 14), 0)
        }
        header.addView(Ui.title(this, c.title.uppercase(), 18f).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(btn("🎤") { Assistant.listenNow() })
        root.addView(header)
        root.addView(Ui.body(this, c.prompt, dim = true, size = 11f).apply { maxLines = 3; setPadding(Ui.dp(context, 14), 0, Ui.dp(context, 14), Ui.dp(context, 6)) })

        val iv = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            adjustViewBounds = true
            contentDescription = c.title
            setImageBitmap(decode(c.image.path))
        }
        root.addView(iv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(Ui.dp(context, 8), Ui.dp(context, 6), Ui.dp(context, 8), Ui.dp(context, 6)) }
        bar.addView(btn("WhatsApp") { Sender.send(c, SendVia.WHATSAPP, null) })
        bar.addView(btn("Email") { Sender.send(c, SendVia.EMAIL, null) })
        bar.addView(btn("Share") { Actions.launch(android.content.Intent.createChooser(Sender.buildIntent(listOf(c.image), c.title), "Share")) })
        bar.addView(btn("3D banao") {
            val m = Creations.new(Creation.KIND_MODEL, c.title, c.title)
            startActivity(android.content.Intent(this, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, m.id))
        })
        bar.addView(btn("Gallery") { startActivity(android.content.Intent(this, GalleryActivity::class.java)) })
        bar.addView(btn("Delete") {
            AlertDialog.Builder(this).setMessage("Ye image delete karu? (Pictures/Friday wali copy rahegi)")
                .setPositiveButton("Delete") { _, _ -> Creations.delete(c); finish() }
                .setNegativeButton("Cancel", null).show()
        })
        root.addView(HorizontalScrollView(this).apply { addView(bar); isHorizontalScrollBarEnabled = false })
        setContentView(root)
        Perms.applyInsets(root)
    }

    private fun decode(path: String) = BitmapFactory.Options().let { o ->
        o.inJustDecodeBounds = true; BitmapFactory.decodeFile(path, o)
        var s = 1; while (o.outWidth / s > 2048 || o.outHeight / s > 2048) s *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
    }

    private fun btn(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label; isAllCaps = false; textSize = 13f
        setTextColor(getColor(R.color.cyan)); background = getDrawable(R.drawable.btn_hud)
        minWidth = 0; minimumWidth = 0
        setPadding(Ui.dp(context, 12), 0, Ui.dp(context, 12), 0)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(context, 40)).apply { marginEnd = Ui.dp(context, 6) }
        setOnClickListener { onClick() }
    }
}
