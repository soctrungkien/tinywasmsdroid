package id.tinydroid.patch;
import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.widget.TextView;
import java.io.*;
import java.lang.reflect.*;
/** An app that loads a part of itself later, as those with modules and with patches do: tests/patch.sh. The property debug.split says which one: the module outside1 or outside2, which has
 *  classes that this one goes on from, fix, whose class takes the place of the one in here, or parent and grandparent, a loader above the one of the app
 *  with a class of the same name as one in here, from which another one goes on or not. */
public class Patch extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String part = "", said;
        try {
            part = (String) Class.forName("android.os.SystemProperties").getMethod("get", String.class).invoke(null, "debug.split");
            if (!part.isEmpty()) load(part, part.equals("fix"));
            said = part.startsWith("outside") ? Split.all() : twin();
        } catch (Throwable e) { said = "WRONG: " + e; Log.w("Patch", e); }
        Log.i("Patch", part + ": " + said);
        TextView t = new TextView(this); t.setText(said); setContentView(t);
    }
    void load(String part, boolean first) throws Exception {
        boolean way = part.equals("turn"); if (way) part = "grandparent";
        File f = new File(getCodeCacheDir(), part + ".dex");
        try (InputStream i = getAssets().open(part + ".dex"); OutputStream o = new FileOutputStream(f)) { byte[] b = new byte[8192]; for (int n; (n = i.read(b)) > 0; ) o.write(b, 0, n); }
        ClassLoader l = getClassLoader();
        // a loader above that has no classes, but knows somebody who has
        if (way) { ClassLoader q = new dalvik.system.PathClassLoader(f.getPath(), l.getParent()); Field p = ClassLoader.class.getDeclaredField("parent"); p.setAccessible(true); p.set(l, new ClassLoader(l.getParent()) { @Override protected Class<?> loadClass(String n, boolean r) throws ClassNotFoundException { return n.equals("id.tinydroid.patch.Own") ? q.loadClass(n) : super.loadClass(n, r); } }); return; }
        if (part.equals("parent") || part.equals("grandparent")) { Field p = ClassLoader.class.getDeclaredField("parent"); p.setAccessible(true); p.set(l, new dalvik.system.PathClassLoader(f.getPath(), l.getParent())); return; }
        l.getClass().getMethod("addDexPath", String.class).invoke(l, f.getPath());
        if (!first) return;
        Field p = Class.forName("dalvik.system.BaseDexClassLoader").getDeclaredField("pathList"); p.setAccessible(true);
        Field e = p.get(l).getClass().getDeclaredField("dexElements"); e.setAccessible(true);
        Object[] a = (Object[]) e.get(p.get(l)); int n = a.length; Object x = a[n - 1];
        System.arraycopy(a, 0, a, 1, n - 1); a[0] = x;
    }
    static String twin() { Twin k = new Twin(); int n = 0; for (int i = 0; i < 20000; i++) n += Content.twin(k);
        Bottom b = new Bottom(); int m = 0; for (int i = 0; i < 20000; i++) m += Content.down(b) * 10 + b.top;
        Own c = new Own(); int o = 0; for (int i = 0; i < 20000; i++) o += Content.only(c);
        return n == 20000 * 7 && m == 20000 * 43 && o == 20000 * 6 ? "ok" : "WRONG: " + n / 20000. + " " + m / 20000. + " " + o / 20000. + ", not 7 43 6"; }
}
/** What goes on from a class of another file */
class Child extends Parent { int mine = 42; int mine() { return mine; } }
/** Between it and the class of the platform, whose static methods and fields it has, is one of another file. */
class Descendant extends Measure { }
class Split {
    static String all() {
        Child a = new Child(); Module l = new Module(); long own = 0, up = 0, other = 0, made = 0; int still = 0, want = Measure.want();
        for (int i = 0; i < 20000; i++) if (Content.size() == want / 10 && Content.field() == want % 10) still++;
        for (int i = 0; i < 20000; i++) { own += Content.own(a); up += Content.up(a); other += Content.other(l); made += Content.made(); }
        String s = own / 20000. + " " + up / 20000. + " " + other / 20000. + " " + made / 20000. + " " + still;
        return s.equals("42.0 11.0 5.0 53.0 20000") ? "ok" : "WRONG: " + s + ", not 42.0 11.0 5.0 53.0 20000";
    }
}
class Content {
    static int size() { return Descendant.getDefaultSize(7, 0); }
    static int field() { return Descendant.X == null ? 1 : 0; }
    static int own(Child a) { return a.mine; }
    static int up(Child a) { return a.up; }
    static int other(Module l) { return l.value; }
    static int made() { Child a = new Child(); return a.mine() + a.up; }
    static int only(Own c) { return c.only; }
    static int down(Bottom b) { return b.down; }
    static int twin(Twin k) { return k.seven; }
}
class Twin { int seven = 7; }
/** In the same file, unless a loader above has another one */
class Top { int top = 3; }
class Own { int only = 6; }
class Bottom extends Top { int down = 4; }
