#!/usr/bin/env python3
"""wide.py <folder> [classes] [often] [photo]: an app with very many classes, of which few are used often, as the big ones are: at the start each class is loaded, makes an object and
runs a method; after that the rows of a list are made by the `often` ones (3000), which lie anywhere among the others. Always the same text for the same numbers.
photo: 100000 strings, too, and a new photo of 1.4 MB in each row that nobody recycles: scrolled quickly, with TINYDROID_GC_COUNT=1, `mem` tells how long the collector stops it."""
import os, random, sys
photos = sys.argv[-1] == "photo"; args = sys.argv[2:len(sys.argv) - photos]
out, n, often = sys.argv[1], *map(int, args + ["50000", "3000"][len(args):])
names = "for (int i = 0; i < names.length; i++) names[i] = (\"name number \" + i).intern();" if photos else ""
photo = "android.graphics.Bitmap m = android.graphics.Bitmap.createBitmap(600, 600, android.graphics.Bitmap.Config.ARGB_8888); m.eraseColor(0xff000000 | y); android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(getResources(), m); d.setBounds(0, 0, 100, 100); w.setCompoundDrawables(d, null, null, null);" if photos else ""
R = random.Random(11); P = "id.tinydroid.wide"; src = f"{out}/src/id/tinydroid/wide"; os.makedirs(src, exist_ok=True)
open(f"{out}/AndroidManifest.xml", "w").write(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{P}" android:versionCode="1" android:versionName="1"><uses-sdk android:minSdkVersion="23" android:targetSdkVersion="30"/>
<application android:label="Wide"><activity android:name=".Wide" android:theme="@android:style/Theme.Material.Light.NoActionBar" android:exported="true"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>''')
hot = sorted(R.sample(range(n), often)); of = {c: hot[(k * 7 + 1) % often] for k, c in enumerate(hot)}
def cls(c):
    # who is used often calls others that are, and makes one of them now and then
    o = of.get(c, R.randrange(n)); a, b = R.randrange(3, 99) | 1, R.randrange(1 << 16)
    f = "".join(f" int f{i} = {R.randrange(99)};" for i in range(R.randrange(1, 4))) + "".join(f" Object o{i};" for i in range(R.randrange(3)))
    u = "".join(f" int u{i}(int x, String s) {{ return s.length() * f0 + x * {R.randrange(99)}; }}" for i in range(R.randrange(1, 7)))
    s = f" static int s = {b}; static int[] t = new int[2];" if c % 4 == 0 else ""
    return (f"final class C{c} extends Part{' implements Sized' if c % 3 == 0 else ''} {{{s}{f}{u}"
            f" static int h(int x) {{ return x * {a} + {b}{' + s' if s else ''}; }} int own(int x) {{ f0 += x & 3; return f0 ^ x; }} public int size() {{ return f0 + {a}; }}"
            f" @Override int work(int x) {{ x = own(C{o}.h(x)); if ((x & 15) == 0) x += new C{o}().size(); return x ^ v++; }} }}\n")
STEP = 250
for g in range(0, n, STEP):
    e = min(n, g + STEP)
    open(f"{src}/G{g // STEP}.java", "w").write(f"package {P};\nfinal class G{g // STEP} {{ static void all(Part[] l) {{ {' '.join(f'l[{c}] = new C{c}();' for c in range(g, e))} }} }}\n" + "".join(cls(c) for c in range(g, e)))
open(f"{src}/Part.java", "w").write(f"package {P};\nabstract class Part {{ int v; abstract int work(int x); }}\n")
open(f"{src}/Sized.java", "w").write(f"package {P};\ninterface Sized {{ int size(); }}\n")
k = (n + STEP - 1) // STEP
# which ones are used often is text: an array of so many numbers would be a very long method
open(f"{src}/Wide.java", "w").write(f'''package {P}; import android.app.Activity; import android.os.Bundle; import android.util.Log; import android.view.*; import android.widget.*;
/** The sum of all numbers goes to the log: it has to be the same however Java runs. */
public class Wide extends Activity {{
    Part[] often = new Part[{often}]; static String[] names = new String[{100000 if photos else 0}]; long sum; int binds, at;
    static void all(int k, Part[] l) {{ switch (k) {{ {" ".join(f"case {i}: G{i}.all(l); break;" for i in range(k))} }} }}
    int bind(int i) {{ int x = i * 7919; for (int k = 0; k < 150; k++) {{ Part p = often[at++ % often.length]; x = x * 31 + p.work(x & 4095); if (p instanceof Sized) x += ((Sized) p).size(); }} return x; }}
    @Override protected void onCreate(Bundle b) {{
        super.onCreate(b); {names} long t = System.nanoTime(); Part[] l = new Part[{n}]; for (int k = 0; k < {k}; k++) all(k, l); int x = 1; for (Part p : l) x = x * 31 + p.work(x & 4095);
        int c = 0, q = 0; for (String s : OFTEN.split(" ")) {{ c += Integer.parseInt(s); often[q++] = l[c]; }}
        java.util.Collections.shuffle(java.util.Arrays.asList(often), new java.util.Random(5));
        Log.i("Wide", l.length + " classes, sum " + x + ", " + (System.nanoTime() - t) / 1000000 + " ms");
        ListView v = new ListView(this); v.setAdapter(new BaseAdapter() {{
            public int getCount() {{ return 1000000; }} public Object getItem(int i) {{ return i; }} public long getItemId(int i) {{ return i; }}
            public View getView(int i, View o, ViewGroup g) {{ TextView w = o == null ? new TextView(Wide.this) : (TextView) o; w.setTextSize(18); w.setPadding(20, 30, 20, 30); int y = bind(i); sum = sum * 31 + y; if (++binds % 50 == 0) Log.i("Wide", binds + " rows, sum " + sum); {photo} w.setText("Row " + i + ": " + y); return w; }}
        }});
        setContentView(v);
    }}
    static final String OFTEN = "{" ".join(format(b - a, "d") for a, b in zip([0] + hot, hot))}";
}}
''')
