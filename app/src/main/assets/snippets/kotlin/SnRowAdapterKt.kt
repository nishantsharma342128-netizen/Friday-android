package __PKG__

import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.LinearLayout
import android.widget.TextView

class SnRowAdapterKt : BaseAdapter() {
    private val rows = mutableListOf<Pair<String, String>>()

    fun add(title: String, sub: String) { rows.add(title to sub); notifyDataSetChanged() }
    fun remove(pos: Int) { rows.removeAt(pos); notifyDataSetChanged() }

    override fun getCount() = rows.size
    override fun getItem(position: Int): Any = rows[position]
    override fun getItemId(position: Int) = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val box = convertView as? LinearLayout ?: LinearLayout(parent.context).apply {
            orientation = LinearLayout.VERTICAL
            val p = (14 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
            addView(TextView(context).apply { textSize = 17f; setTypeface(Typeface.DEFAULT_BOLD) })
            addView(TextView(context).apply { textSize = 13f; alpha = 0.7f })
        }
        (box.getChildAt(0) as TextView).text = rows[position].first
        (box.getChildAt(1) as TextView).text = rows[position].second
        return box
    }
}
