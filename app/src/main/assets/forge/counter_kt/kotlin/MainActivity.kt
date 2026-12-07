package __PKG__

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences
    private lateinit var value: TextView
    private lateinit var target: TextView
    private lateinit var progress: ProgressBar
    private lateinit var doneTag: View
    private var count = 0
    private var goal = 108

    override fun onCreate(savedInstanceState: Bundle?) {
        prefs = getSharedPreferences("app", MODE_PRIVATE)
        UiKit.theme(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        value = findViewById<TextView>(R.id.value)
        target = findViewById<TextView>(R.id.target)
        progress = findViewById<ProgressBar>(R.id.progress)
        doneTag = findViewById<View>(R.id.doneTag)
        count = prefs.getInt("count", 0)
        goal = prefs.getInt("goal", 108)
        value.setOnClickListener { change(1) }
        findViewById<View>(R.id.plus).setOnClickListener { change(1) }
        findViewById<View>(R.id.minus).setOnClickListener { change(-1) }
        findViewById<View>(R.id.reset).setOnClickListener {
            count = 0
            save()
        }
        findViewById<View>(R.id.goal).setOnClickListener {
            val i = GOALS.indexOf(goal)
            goal = if (i < 0) GOALS[0] else GOALS[(i + 1) % GOALS.size]
            save()
        }
        findViewById<View>(R.id.theme).setOnClickListener { UiKit.toggleDark(this) }
        show()
        UiKit.polish(this)
    }

    private fun change(d: Int) {
        count = maxOf(0, count + d)
        if (d > 0 && count == goal) {
            vibrate()
            UiKit.snack(this, getString(R.string.goal_done))
        }
        save()
        UiKit.pop(value)
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= 26) {
                v.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                v.vibrate(400)
            }
        } catch (e: Exception) {
        }
    }

    private fun save() {
        prefs.edit().putInt("count", count).putInt("goal", goal).apply()
        show()
    }

    private fun show() {
        value.text = count.toString()
        target.text = getString(R.string.goal_fmt, goal, maxOf(0, goal - count))
        progress.progress = if (goal > 0) minOf(100, count * 100 / goal) else 0
        doneTag.visibility = if (goal > 0 && count >= goal) View.VISIBLE else View.GONE
    }

    companion object {
        private val GOALS = intArrayOf(11, 21, 51, 108, 1000)
    }
}
