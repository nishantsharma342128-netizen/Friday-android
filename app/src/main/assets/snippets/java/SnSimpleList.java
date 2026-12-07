package __PKG__;

import android.content.Context;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import java.util.ArrayList;
import java.util.List;

/** ListView + ArrayAdapter; long-press removes an item. */
public final class SnSimpleList {
    private final List<String> data = new ArrayList<>();
    private final ArrayAdapter<String> adapter;

    public SnSimpleList(Context c, ListView lv) {
        adapter = new ArrayAdapter<>(c, android.R.layout.simple_list_item_1, data);
        lv.setAdapter(adapter);
        lv.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) {
                data.remove(pos);
                adapter.notifyDataSetChanged();
                return true;
            }
        });
    }

    public void add(String s) { data.add(0, s); adapter.notifyDataSetChanged(); }

    public void setAll(List<String> items) { data.clear(); data.addAll(items); adapter.notifyDataSetChanged(); }

    public List<String> items() { return new ArrayList<>(data); }
}
