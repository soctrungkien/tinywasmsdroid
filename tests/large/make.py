#!/usr/bin/env python3
"""make.py <folder> [kinds] [classes for each kind]: an app with a lot of Java, for the translator: a list whose rows are of many kinds, and each kind has classes of its own that
work for it, as in the feed of a big app. Always the same text for the same numbers."""
import os, random, sys
out, kinds, each = sys.argv[1], int((sys.argv + ["", "60"])[2] or 60), int((sys.argv + ["", "", "14"])[3] or 14)
R = random.Random(7)
os.makedirs(f"{out}/src/id/tinydroid/large", exist_ok=True)
open(f"{out}/AndroidManifest.xml", "w").write('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="id.tinydroid.large" android:versionCode="1" android:versionName="1"><uses-sdk android:minSdkVersion="23" android:targetSdkVersion="30"/>
<application android:label="Large"><activity android:name=".Large" android:theme="@android:style/Theme.Material.Light.NoActionBar" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>''')
def small(k):
    """a few lines with x, y, s, l, m, t in them"""
    return R.choice([
        lambda: f"x = x * {R.randrange(3, 99) | 1} + (y >>> {R.randrange(1, 9)}) ^ {R.randrange(1 << 20)};",
        lambda: f"for (int i = 0; i < {R.randrange(3, 9)}; i++) {{ y += t[(x + i) & 15] ^ i * {R.randrange(2, 50)}; t[i] = y; }}",
        lambda: f"if ((x & {1 << R.randrange(4)}) != 0) x += s.length() * {R.randrange(1, 9)}; else y -= s.hashCode() & {R.randrange(255)};",
        lambda: f"for (Part p : l) x += p.size(y & 7) + {R.randrange(99)};",
        lambda: f"Integer g{k} = m.get(x & 31); if (g{k} == null) m.put(x & 31, y & 1023); else y ^= g{k} + {R.randrange(99)};",
        lambda: f"for (int i = 0; i < s.length(); i += 2) y = y * 31 + s.charAt(i);",
        lambda: f"f = f * 0.5f + (x & 255) / {R.randrange(2, 9)}f; y += (int) f;",
        lambda: f"switch (x & 3) {{ case 0: y += {R.randrange(99)}; break; case 1: y ^= {R.randrange(99)}; break; case 2: x -= {R.randrange(99)}; break; default: x ^= y; }}",
    ])()
def cls(n):
    o = [f"package id.tinydroid.large; import java.util.*;\npublic final class K{n} extends Part {{ int a = {n}, b; float f; final int[] t = new int[16];"]
    ms = R.randrange(9, 14)
    for q in range(ms):
        body = " ".join(small(k) for k in range(R.randrange(2, 5)))
        call = f" x += m{q + 1}(y, x, s, l, m);" if q + 1 < ms else ""
        o.append(f"  int m{q}(int x, int y, String s, ArrayList<Part> l, HashMap<Integer, Integer> m) {{ {body}{call} b += y; return x ^ y; }}")
    o.append(f"  @Override int size(int k) {{ return a * k + {R.randrange(99)}; }}\n  @Override int work(int x, String s, ArrayList<Part> l, HashMap<Integer, Integer> m) {{ return m0(x, a, s, l, m); }}\n}}")
    open(f"{out}/src/id/tinydroid/large/K{n}.java", "w").write("\n".join(o))
for n in range(kinds * each): cls(n)
open(f"{out}/src/id/tinydroid/large/Part.java", "w").write("package id.tinydroid.large; import java.util.*;\npublic abstract class Part { abstract int size(int k); abstract int work(int x, String s, ArrayList<Part> l, HashMap<Integer, Integer> m); }\n")
for k in range(kinds): open(f"{out}/src/id/tinydroid/large/Kind{k}.java", "w").write(f"package id.tinydroid.large; import java.util.*;\nclass Kind{k} {{ static ArrayList<Part> all() {{ ArrayList<Part> l = new ArrayList<>(); " + " ".join(f"l.add(new K{k * each + i}());" for i in range(each)) + " return l; } }\n")
open(f"{out}/src/id/tinydroid/large/Large.java", "w").write('''package id.tinydroid.large; import android.app.Activity; import android.os.Bundle; import android.util.Log; import android.view.*; import android.widget.*; import java.util.*;
/** Each row has a kind; whoever works for it makes a number that is shown. `area`: so many kinds come in turns. The sum of all numbers goes to the log: it has to be the same however Java runs. */
public class Large extends Activity {
    static final HashMap<Integer, ArrayList<Part>> parts = new HashMap<>();
    int wide = 8; long sum; int binds;
    static ArrayList<Part> of(int k) { ArrayList<Part> l = parts.get(k); if (l == null) parts.put(k, l = all(k)); return l; }
    static ArrayList<Part> all(int k) { switch (k) { ''' + " ".join(f"case {k}: return Kind{k}.all();" for k in range(kinds)) + ''' default: return null; } }
    int bind(int i) { ArrayList<Part> l = of(i % wide); HashMap<Integer, Integer> m = new HashMap<>(); int x = i * 7919; String s = "row " + i; for (int r = 0; r < 40; r++) for (Part p : l) x = x * 31 + p.work(x & 4095, s, l, m); return x; }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); String w = getIntent().getStringExtra("area"); if (w != null) wide = Integer.parseInt(w);
        ListView l = new ListView(this); l.setAdapter(new BaseAdapter() {
            public int getCount() { return 100000; } public Object getItem(int i) { return i; } public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup g) { TextView t = v == null ? new TextView(Large.this) : (TextView) v; t.setTextSize(18); t.setPadding(20, 30, 20, 30); int x = bind(i); sum = sum * 31 + x; if (++binds % 50 == 0) Log.i("Large", binds + " rows, sum " + sum); t.setText("Row " + i + ": " + x); return t; }
        });
        setContentView(l);
    }
}
''')
