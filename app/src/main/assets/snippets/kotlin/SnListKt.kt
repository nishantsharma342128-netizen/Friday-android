package __PKG__

import android.content.Context
import android.widget.ArrayAdapter
import android.widget.ListView

class SnListKt(c: Context, lv: ListView) {
    private val data = mutableListOf<String>()
    private val adapter = ArrayAdapter(c, android.R.layout.simple_list_item_1, data)
    var onClick: ((Int, String) -> Unit)? = null

    init {
        lv.adapter = adapter
        lv.setOnItemClickListener { _, _, pos, _ -> onClick?.invoke(pos, data[pos]) }
        lv.setOnItemLongClickListener { _, _, pos, _ ->
            data.removeAt(pos)
            adapter.notifyDataSetChanged()
            true
        }
    }

    fun add(item: String) { data.add(0, item); adapter.notifyDataSetChanged() }
    fun setAll(items: List<String>) { data.clear(); data.addAll(items); adapter.notifyDataSetChanged() }
    fun items(): List<String> = data.toList()
}
