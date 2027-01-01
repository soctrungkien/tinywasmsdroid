package id.tinydroid.hello;
import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
public class Second extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ListView l = new ListView(this);
        l.setAdapter(new BaseAdapter() {
            public int getCount() { return 1000; }
            public Object getItem(int i) { return i; }
            public long getItemId(int i) { return i; }
            public View getView(int i, View c, ViewGroup p) { TextView t = (TextView) (c != null ? c : getLayoutInflater().inflate(android.R.layout.simple_list_item_1, p, false)); t.setText("Row number " + (i + 1)); return t; }
        });
        l.setOnItemClickListener((p, v, i, id) -> Toast.makeText(this, "Row " + (i + 1), Toast.LENGTH_SHORT).show());
        setContentView(l);
    }
}
