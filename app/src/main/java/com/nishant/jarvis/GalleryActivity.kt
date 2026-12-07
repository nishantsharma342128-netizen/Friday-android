package com.nishant.jarvis

import android.app.Activity
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** History of everything JARVIS made + a typing box to make new ones. */
class GalleryActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val scroll = ScrollView(this)
        scroll.setBackgroundResource(R.drawable.bg_hud)
        val c = Ui.column(this, 16)
        scroll.addView(c)
        setContentView(scroll)
        Perms.applyInsets(scroll)

        c.addView(Ui.title(this, "Friday CREATIONS", 24f))
        c.addView(Ui.body(this, "Bolo: \"ek sher ki image banao\" ya \"3D car banao\". Ya yahan likho:", dim = true, size = 12f))
        val input = Ui.field(this, "e.g. sunset pe udta hua dragon", "")
        input.imeOptions = EditorInfo.IME_ACTION_DONE
        c.addView(input)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val b1 = Ui.button(this, "🖼 Image banao") { val t = input.text.toString().trim(); if (t.isNotEmpty()) { Assistant.handleText("$t ki image banao", false); input.setText("") } }
        val b2 = Ui.button(this, "🧊 3D banao") { val t = input.text.toString().trim(); if (t.isNotEmpty()) { Assistant.handleText("3D $t banao", false); input.setText("") } }
        row.addView(b1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = Ui.dp(this@GalleryActivity, 6) })
        row.addView(b2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        c.addView(row)
        c.addView(Ui.section(this, "History"))
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        c.addView(list)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        list.removeAllViews()
        val items = Creations.all(this)
        if (items.isEmpty()) { list.addView(Ui.body(this, "Abhi kuch nahi banaya. Upar likho ya bolo!", dim = true)); return }
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.ENGLISH)
        for (it in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = getDrawable(R.drawable.panel_hud)
                setPadding(Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8), Ui.dp(context, 8))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = Ui.dp(context, 8) }
                isClickable = true
                contentDescription = it.title
                setOnClickListener { _ -> open(it) }
            }
            val thumbFile = if (it.isModel) it.png else it.image
            val size = Ui.dp(this, 72)
            if (thumbFile.exists()) {
                row.addView(ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    contentDescription = it.title
                    setImageBitmap(BitmapFactory.decodeFile(thumbFile.path, BitmapFactory.Options().apply { inSampleSize = 8 }))
                }, LinearLayout.LayoutParams(size, size))
            } else {
                row.addView(TextView(this).apply {
                    text = if (it.isModel) "3D" else "…"; gravity = Gravity.CENTER; textSize = 22f
                    setTextColor(getColor(R.color.cyan))
                }, LinearLayout.LayoutParams(size, size))
            }
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(context, 12), 0, 0, 0) }
            texts.addView(Ui.body(this, it.title, size = 15f).apply { maxLines = 1 })
            texts.addView(Ui.body(this, (if (it.isModel) "3D model" + (if (it.glb.exists()) " • .glb" else "") else "Image") + " • " + fmt.format(Date(it.created)), dim = true, size = 12f))
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            list.addView(row)
        }
    }

    private fun open(c: Creation) {
        if (c.isModel) startActivity(Intent(this, Model3DActivity::class.java).putExtra(Model3DActivity.EXTRA_ID, c.id))
        else startActivity(Intent(this, ImageActivity::class.java).putExtra(ImageActivity.EXTRA_ID, c.id))
    }
}
