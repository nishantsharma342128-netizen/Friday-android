package __PKG__

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/** Counter / tasbih block (ISHA App Mixer): +1 / −1, goal with progress + vibration, saved. */
class MxCounterActivity : Activity() {
    private val goals = intArrayOf(33, 99, 100, 108, 1000)
    private lateinit var prefs: SharedPreferences
    private var count = 0
    private var goal = 33
    private lateinit var num: TextView
    private lateinit var goalTxt: TextView
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.mx_counter)
        UiKit.polish(this)
        findViewById<Button>(R.id.mx_back).setOnClickListener { finish() }
        num = findViewById<TextView>(R.id.mx_counter_num)
        goalTxt = findViewById<TextView>(R.id.mx_counter_goal_txt)
        progress = findViewById<ProgressBar>(R.id.mx_counter_progress)
        count = prefs.getInt("mx_counter_count", 0)
        goal = prefs.getInt("mx_counter_goal", 33)
        findViewById<Button>(R.id.mx_counter_plus).setOnClickListener {
            count++
            if (count == goal) { buzz(500); UiKit.snack(this, "🎉 Goal $goal poora!") } else buzz(15)
            update()
        }
        findViewById<Button>(R.id.mx_counter_minus).setOnClickListener { if (count > 0) count--; update() }
        findViewById<Button>(R.id.mx_counter_reset).setOnClickListener {
            AlertDialog.Builder(this).setTitle("Counter 0 karein?")
                .setPositiveButton("Haan") { _, _ -> count = 0; update() }
                .setNegativeButton("Nahi", null).show()
        }
        findViewById<Button>(R.id.mx_counter_goal).setOnClickListener {
            AlertDialog.Builder(this).setTitle("Goal chuno")
                .setItems(goals.map { it.toString() }.toTypedArray()) { _, which -> goal = goals[which]; update() }
                .show()
        }
        update()
    }

    private fun update() {
        num.text = count.toString()
        UiKit.pop(num)
        goalTxt.text = "Goal: $goal · baaki ${maxOf(0, goal - count)}"
        progress.progress = minOf(100, count * 100 / maxOf(1, goal))
        prefs.edit().putInt("mx_counter_count", count).putInt("mx_counter_goal", goal).apply()
    }

    @Suppress("DEPRECATION")
    private fun buzz(ms: Long) {
        val v = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
        if (!v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) else v.vibrate(ms)
    }
}
