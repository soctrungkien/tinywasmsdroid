package id.tinydroid.together;
import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.lang.ref.*;
import java.util.*;
/** What two parts of the runtime do to each other, extra "scene": photos (photos that are packed, painted by several), moves (objects move while code from a file works with them),
 * sums (only the number of `Sums`), finals (what waits for its finalizer is packed and moved), answer (garbage that was packed while it was alive). Each says what it found in the log;
 * tests/together.sh compares. */
public class Together extends Activity {
    static final String TAG = "Together"; final Handler h = new Handler();
    static void say(String s) { Log.i(TAG, s); }
    static void check(boolean b, String s) { if (!b) { say("WRONG " + s); throw new AssertionError(s); } }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); String s = getIntent().getStringExtra("scene"); if (s == null) s = "sums";
        View v = s.equals("photos") ? new Photos(this) : new View(this); v.setBackgroundColor(-1); setContentView(v);
        if (s.equals("sums")) count(new Sums(), 0);
        if (s.equals("moves")) new Moves().tick(); if (s.equals("finals")) new Finals().round(0); if (s.equals("answer")) new Answer(v).run();
    }
    /** (a pause after each: the device has to have some) */
    void count(Sums k, int n) { h.postDelayed(() -> { one(k, n); count(k, n + 1); }, 120); }
    static void one(Sums k, int n) { say("version " + Sums.VERSION + " round " + n + ": " + k.round(n)); }

    /** Photos with grain, as from a camera. Each finger shows the next place, always in the same way. */
    static class Photos extends View {
        final Bitmap[] all = new Bitmap[9]; final Paint p = new Paint(Paint.FILTER_BITMAP_FLAG), plain = new Paint(); int at;
        Photos(Context c) {
            super(c);
            for (int k = 0; k < all.length; k++) {
                int w = 900 + k * 7, hi = 1100 + k * 13; int[] px = new int[w * hi]; int r = k * 77 + 1;
                for (int y = 0; y < hi; y++) for (int x = 0; x < w; x++) { r = r * 1103515245 + 12345; int g = r >>> 28; px[y * w + x] = 0xff000000 | (x * 200 / w + g) << 16 | (y * 200 / hi + g) << 8 | ((x + y + k * 40) / 12 % 220 + g); }
                all[k] = Bitmap.createBitmap(px, w, hi, k == 4 ? Bitmap.Config.RGB_565 : Bitmap.Config.ARGB_8888);
            }
        }
        @Override public boolean onTouchEvent(MotionEvent e) { if (e.getAction() == 0) { at++; invalidate(); } return true; }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), hi = getHeight(); Bitmap a = all[at % all.length], b = all[(at + 1) % all.length]; int s = at * 37 % 90;
            // small, as big as it is, upside down, mirrored, turned, and one with round corners that is half there
            c.drawBitmap(a, new Rect(0, 0, a.getWidth(), a.getHeight()), new RectF(0, -s, w, hi / 2f - s), p);
            c.save(); c.clipRect(0, hi / 2 - s, w, hi * 3 / 4); c.drawBitmap(b, -s * 3, hi / 2 - s * 4, plain); c.restore();
            c.save(); c.translate(0, hi); c.scale(1, -1); c.drawBitmap(b, null, new RectF(0, 0, w / 3f, hi / 4f), p); c.restore();
            c.save(); c.translate(w * 2 / 3f, 0); c.scale(-1, 1); c.drawBitmap(a, null, new RectF(0, hi * 3 / 4f, w / 3f, hi), p); c.restore();
            c.save(); c.rotate(11 + s, w * 5 / 6f, hi * 7 / 8f); c.drawBitmap(b, null, new RectF(w * 2 / 3f, hi * 3 / 4f, w, hi), p); c.restore();
            Paint q = new Paint(3); BitmapShader g = new BitmapShader(a, Shader.TileMode.CLAMP, Shader.TileMode.MIRROR); Matrix m = new Matrix(); m.setScale(.4f, .4f); g.setLocalMatrix(m); q.setShader(g); q.setAlpha(150); c.drawRoundRect(40, hi / 3f, w - 40, hi * 2 / 3f, 60, 60, q);
        }
    }

    /** A web of old objects. Every 50 ms a few get others to refer to, and each knows what it should find there. */
    class Moves {
        class Node { int id; Node[] to = new Node[4]; String name; Object data; Node(int i) { id = i; name = "node " + i; data = i % 3 == 0 ? (Object) new int[] { i, i * 3 } : i % 3 == 1 ? (Object) Integer.valueOf(i) : new ArrayList<>(Arrays.asList(name, i)); } }
        static final int N = 40000; final Node[] all = new Node[N]; final int[] to = new int[N * 4]; final Map<String, Node> by = new HashMap<>(); final IdentityHashMap<Node, Integer> who = new IdentityHashMap<>();
        final Random r = new Random(5); int n, m; final Sums k = new Sums();
        Moves() { for (int i = 0; i < N; i++) all[i] = new Node(i); for (int i = 0; i < N * 4; i++) link(i); for (int i = 0; i < N; i += 16) { by.put(all[i].name, all[i]); who.put(all[i], i); } }
        void link(int i) { to[i] = r.nextInt(N); all[i >> 2].to[i & 3] = all[to[i]]; }
        /** Somebody new takes the place of an old one: everybody who refers to it has to know */
        void look(int i) {
            Node s = all[i]; check(s.id == i && s.name.equals("node " + i), "node " + i + " is " + s.id + " " + s.name); for (int k = 0; k < 4; k++) check(s.to[k] == all[to[i * 4 + k]] && s.to[k].id == to[i * 4 + k], "from " + i + " to " + k);
            if (i % 3 == 0) check(((int[]) s.data)[1] == i * 3, "array " + i); else if (i % 3 == 1) check((Integer) s.data == i, "number " + i); else check(((List<?>) s.data).get(0) == s.name, "list " + i);
            if (i % 16 == 0) check(by.get("node " + i) == s && who.get(s) == i, "map " + i);
        }
        void tick() {
            n++;
            // now and then many go, all over the heap, so that it is full of holes; for the next seconds it rests but for a little
            if (n % 60 == 1) for (int i = n / 60 % 2; i < N; i += 2) { Node s = all[i]; s.name = "node " + i; s.data = i % 3 == 0 ? (Object) new int[] { i, i * 3 } : i % 3 == 1 ? (Object) Integer.valueOf(i) : new ArrayList<>(Arrays.asList(s.name, i)); s.to = s.to.clone(); }
            for (int k = 0; k < 30; k++) link(r.nextInt(N * 4)); for (int k = 0; k < 400; k++) look(r.nextInt(N));
            if (n % 60 == 0) { for (int i = 0; i < N; i++) look(i); say("moves " + n / 60 + ": all right"); }
            if (n % 60 != 1 && n % 3 == 0) one(k, m++);
            // (nothing at all for a moment: then the collector begins, and it has to go on beside the next ones)
            h.postDelayed(this::tick, n % 60 == 1 ? 700 : 50);
        }
    }

    /** The answer of a server that is taken apart. For some seconds all of it is alive, long enough to be marked and to be packed. From then on hardly anything is new, only what a
     * film makes while it plays, and the device never rests: the collector has to come back by itself. */
    static class Answer implements Runnable {
        final View v; final ReferenceQueue<Object> q = new ReferenceQueue<>(); final List<Reference<?>> some = new ArrayList<>(); List<Object> all = new ArrayList<>();
        final byte[][] g = new byte[8][]; final long from = SystemClock.uptimeMillis(); long end; int n, gone;
        Answer(View v) { this.v = v; for (int i = 0; i < 500000; i++) { Object[] o = { "key " + i, i, new int[] { i, i + 1, i + 2, i + 3 } }; all.add(o); if (i % 1000 == 500) some.add(new PhantomReference<>(o, q)); } }
        @Override public void run() {
            long t = SystemClock.uptimeMillis(); g[n++ % 8] = new byte[20000]; v.setBackgroundColor(0xff000000 | n * 3);
            if (all != null && t > from + 12000) { all = null; end = t; }
            while (q.poll() != null) { check(all == null, "somebody is gone too early"); gone++; }
            if (gone == some.size() || all == null && t > end + 20000) { say("answer: " + (gone == some.size() ? "all" : gone + " of " + some.size()) + " gone after " + (t - end) + " ms"); return; }
            v.postOnAnimation(this);
        }
    }

    /** Dropped and not finalized yet: it waits a second or two, and in that time its pages are packed. */
    static class Finals {
        static int came, wrong; static Object junk; static final List<Object> back = Collections.synchronizedList(new ArrayList<>());
        static class Heavy {
            final int id; final int[] data; final String name; final Heavy other;
            Heavy(int i, Heavy l) { id = i; other = l; data = new int[3000]; for (int k = 0; k < data.length; k++) data[k] = i * 31 + k; name = "heavy " + i; }
            boolean fine() { if (!name.equals("heavy " + id)) return false; for (int k = 0; k < data.length; k++) if (data[k] != id * 31 + k) return false; return true; }
            @Override protected void finalize() { synchronized (Finals.class) { came++; if (!fine() || other != null && !other.fine()) wrong++; if (id % 50 == 0) back.add(this); } }
        }
        final Handler h = new Handler(); int made; final ReferenceQueue<Object> q = new ReferenceQueue<>(); final Set<Reference<?>> refs = new HashSet<>(); int phantoms;
        void make() { Heavy l = null; for (int i = 0; i < 300; i++) { l = new Heavy(made++, i % 4 == 0 ? null : l); if (i % 10 == 0) refs.add(new PhantomReference<>(l, q)); } }
        void round(int n) {
            make();
            // old enough to live where things are packed, then dead
            for (int i = 0; i < 3; i++) { Object[] o = new Object[60000]; for (int k = 0; k < o.length; k++) o[k] = new int[4]; }
            h.postDelayed(() -> {
                Reference<?> r; while ((r = q.poll()) != null) if (refs.remove(r)) phantoms++;
                synchronized (Finals.class) { check(wrong == 0, wrong + " broken"); for (Object o : back) check(((Heavy) o).fine(), "the returned " + ((Heavy) o).id); say("finals " + n + ": " + came + " of " + made + ", " + back.size() + " back"); }
                if (n < 9) { round(n + 1); return; }
                // in the end all of them have to come, once each: some are old by now, so somebody has to look everywhere, as the device does when it rests after some work
                new Thread(() -> { try { for (int i = 0; i < 3 && came < made; i++) { for (int k = 0; k < 40; k++) junk = new int[20000]; Thread.sleep(2500); System.runFinalization(); } } catch (InterruptedException e) { } synchronized (Finals.class) { say(came == made && wrong == 0 && back.size() == made / 50 ? "finals done: " + made : "WRONG finals: " + came + " of " + made + ", " + wrong + " broken, " + back.size() + " back"); } }).start();
            }, 1700);
        }
    }
}
