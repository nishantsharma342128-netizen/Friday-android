package __PKG__

import android.app.Activity
import android.content.SharedPreferences
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Bundle
import android.util.TypedValue
import android.os.Handler
import android.os.Looper
import android.widget.Button
import android.widget.TextView
import android.view.View

/** 🔦 Torch: flash light ON/OFF + SOS blink. Koi permission nahi chahiye. */
class MxTorchActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var toggle: Button
    private lateinit var sosBtn: Button
    private lateinit var status: TextView
    private lateinit var count: TextView
    private lateinit var ring: View
    private var cm: CameraManager? = null
    private var camId: String? = null
    private var on = false
    private var sos = false
    private var sosStep = 0
    private val handler = Handler(Looper.getMainLooper())
    private val blink = object : Runnable {
        override fun run() {
            if (!sos) return
            setTorch(sosStep % 2 == 0)
            handler.postDelayed(this, SOS[sosStep % SOS.size])
            sosStep++
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_torch)
        UiKit.polish(this)
        findViewById<View>(R.id.mx_back).setOnClickListener { finish() }
        toggle = findViewById<Button>(R.id.mx_torch_toggle)
        sosBtn = findViewById<Button>(R.id.mx_torch_sos)
        status = findViewById<TextView>(R.id.mx_torch_status)
        count = findViewById<TextView>(R.id.mx_torch_count)
        ring = findViewById<View>(R.id.mx_torch_ring)
        cm = getSystemService(CAMERA_SERVICE) as? CameraManager
        camId = findFlash()
        if (camId == null) {
            status.text = "Is phone mein flash nahi mila 😕"
            toggle.isEnabled = false
            sosBtn.isEnabled = false
            UiKit.snack(this, "Flash light available nahi hai")
        }
        toggle.setOnClickListener {
            stopSos()
            setTorch(!on)
            if (on) prefs.edit().putInt("mx_torch_uses", prefs.getInt("mx_torch_uses", 0) + 1).apply()
            UiKit.pop(toggle)
            refresh()
        }
        sosBtn.setOnClickListener {
            if (sos) {
                stopSos()
                setTorch(false)
            } else {
                sos = true
                sosStep = 0
                sosBtn.text = "⏹ SOS band karo"
                status.text = "🆘 SOS chal raha hai"
                handler.post(blink)
            }
        }
        refresh()
    }

    private fun findFlash(): String? {
        val m = cm ?: return null
        return try {
            m.cameraIdList.firstOrNull { id ->
                m.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (e: CameraAccessException) {
            null
        } catch (e: RuntimeException) {
            null
        }
    }

    private fun setTorch(want: Boolean) {
        val m = cm ?: return
        val id = camId ?: return
        try {
            m.setTorchMode(id, want)
            on = want
        } catch (e: CameraAccessException) {
            on = false
            if (!sos) UiKit.snack(this, "Camera abhi busy hai, torch nahi jali")
        } catch (e: RuntimeException) {
            on = false
        }
        refresh()
    }

    private fun stopSos() {
        if (!sos) return
        sos = false
        handler.removeCallbacks(blink)
        sosBtn.text = "🆘 SOS"
    }

    private fun refresh() {
        val uses = prefs.getInt("mx_torch_uses", 0)
        count.text = if (uses == 0) "Bada button dabao, flash jal jayegi" else "Ab tak $uses baar torch jalayi"
        toggle.setBackgroundResource(if (on) R.drawable.kit_fab else R.drawable.mx_torch_off)
        toggle.setTextColor(if (on) 0xFFFFFFFF.toInt() else attrColor(R.attr.kitPrimary))
        ring.alpha = if (on) 1f else 0.55f
        if (camId == null) return
        toggle.text = if (on) "🔦\nOFF" else "🔦\nON"
        if (!sos) status.text = if (on) "💡 Torch jal rahi hai" else "Torch band hai"
    }

    override fun onPause() {
        super.onPause()
        stopSos()
        if (on) setTorch(false)
    }

    override fun onDestroy() {
        handler.removeCallbacks(blink)
        if (on) setTorch(false)
        super.onDestroy()
    }

    companion object {
        // SOS = ... --- ... (on/off milliseconds)
        private val SOS = longArrayOf(200, 200, 200, 200, 200, 600, 600, 200, 600, 200, 600, 600, 200, 200, 200, 200, 200, 1400)
    }
    private fun attrColor(attr: Int): Int {
        val tv = TypedValue()
        theme.resolveAttribute(attr, tv, true)
        return tv.data
    }
}
