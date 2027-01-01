package id.tinydroid.pictures;
import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
/** A list of pictures that two threads decode while it moves. The pictures are made when they are not there yet. What is in the list: extra "kind", a place in NAMES; 9: only make them. */
public class Pictures extends Activity {
    static final String[] NAMES = { "jpeg", "large", "png", "webp", "mixed", "save" };
    /** Width, height, how many there are, inSampleSize; the kinds are the first four names */
    static final int[][] SIZE = { { 1080, 1350, 6, 2 }, { 4000, 3000, 2, 8 }, { 720, 720, 4, 1 }, { 720, 720, 4, 1 } };
    static final int ROWS = 400, HIGH = 320, STEP = 32, LONG = 6000;
    int kind; final List<File> files = new ArrayList<>(); final List<Integer> kinds = new ArrayList<>();
    final ExecutorService two = Executors.newFixedThreadPool(2);
    final List<List<Long>> took = new ArrayList<>();
    static void say(String s) { Log.i("Pictures", s); }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String s = getIntent().getStringExtra("kind"); if (s != null) kind = Integer.parseInt(s);
        for (int i = 0; i < 4; i++) took.add(new ArrayList<>());
        View v = new View(this); v.setBackgroundColor(0xff203040); setContentView(v);
        new Thread(() -> { try { make(); } catch (Exception e) { say("FATAL " + e); } runOnUiThread(() -> { if (kind == 9) { Log.i("Test", "done, 1"); return; } Feed f = new Feed(this); setContentView(f); f.start(); }); }).start();
    }
    /** Soft hills, some hard edges and a little noise: about as much work for a decoder as a photo */
    static Bitmap photo(int w, int h, int seed) {
        Bitmap n = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888); int[] px = new int[128 * 128]; Random r = new Random(seed);
        for (int i = 0; i < px.length; i++) { int g = r.nextInt(40); px[i] = 0x50000000 | g * 6 << 16 | g * 5 << 8 | g * 6; } n.setPixels(px, 0, 128, 0, 0, 128, 128);
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); Paint p = new Paint(1);
        p.setShader(new LinearGradient(0, 0, w, h, new int[] { 0xff3060a0, 0xffe0b080, 0xff204020 }, null, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, p); p.setShader(null);
        for (int i = 0; i < 60; i++) { p.setColor(0xff000000 | r.nextInt()); c.drawCircle(r.nextInt(w), r.nextInt(h), 4 + r.nextInt(w / 12), p); }
        p.setShader(new BitmapShader(n, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)); c.drawRect(0, 0, w, h, p);
        b.setHasAlpha(false);
        return b;
    }
    void make() throws Exception {
        for (int k = 0; k < 4; k++) if (k == kind || kind >= 4) for (int i = 0; i < (kind == 5 ? 1 : SIZE[k][2]); i++) {
            File f = new File(getFilesDir(), NAMES[k] + i); files.add(f); kinds.add(k); if (f.exists()) continue;
            Bitmap b = photo(SIZE[k][0], SIZE[k][1], k * 10 + i); long t = System.nanoTime();
            try (OutputStream o = new BufferedOutputStream(new FileOutputStream(f))) { b.compress(k < 2 ? Bitmap.CompressFormat.JPEG : k == 2 ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.WEBP_LOSSLESS, 88, o); }
            if (i == 0) say("made " + NAMES[k] + " " + f.length() / 1024 + " KB in " + (System.nanoTime() - t) / 1000000 + " ms");
            b.recycle();
        }
    }
    Bitmap load(int row) {
        int i = row % files.size(), k = kinds.get(i); BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(files.get(i).getPath(), o); o.inJustDecodeBounds = false; o.inSampleSize = SIZE[k][3];
        long t = System.nanoTime(); Bitmap b = BitmapFactory.decodeFile(files.get(i).getPath(), o); t = System.nanoTime() - t;
        synchronized (took) { took.get(k).add(t); }
        if (b == null || b.getWidth() != SIZE[k][0] / SIZE[k][3]) say("FATAL row " + row + " is wrong");
        if (kind == 5) try { ByteArrayOutputStream z = new ByteArrayOutputStream(); b.compress(row % 2 == 0 ? Bitmap.CompressFormat.JPEG : Bitmap.CompressFormat.PNG, 80, z); b = b.copy(Bitmap.Config.RGB_565, false); } catch (Exception e) { say("FATAL " + e); }
        return b;
    }
    class Feed extends View implements Choreographer.FrameCallback {
        final Map<Integer, Bitmap> have = new HashMap<>(); final Set<Integer> asked = new HashSet<>(); final Paint p = new Paint(2);
        final List<Long> gaps = new ArrayList<>(); long last, began, at; int late, seen;
        Feed(Context c) { super(c); }
        void start() { Choreographer.getInstance().postFrameCallback(this); }
        @Override public void doFrame(long x) {
            long now = System.nanoTime();
            if (began == 0) began = now; else gaps.add(now - last);
            last = now; at += STEP; invalidate();
            if (now - began < LONG * 1000000L) Choreographer.getInstance().postFrameCallback(this); else end(now);
        }
        void end(long now) {
            Collections.sort(gaps); int n = gaps.size(); int slow = 0; for (long g : gaps) if (g > 25000000L) slow++;
            say(String.format(Locale.US, "%s: %.1f pictures a second, gaps: 95%% %.1f ms, longest %.1f ms, %d above 25 ms; rows without their picture %d of %d", NAMES[kind], n * 1e9 / (now - began), gaps.get(n * 95 / 100) / 1e6, gaps.get(n - 1) / 1e6, slow, late, seen));
            synchronized (took) { for (int k = 0; k < 4; k++) { List<Long> l = took.get(k); if (l.isEmpty()) continue; long s = 0, m = 0; for (long t : l) { s += t; m = Math.max(m, t); } say(String.format(Locale.US, "decode %s: %d, mean %.1f ms, longest %.1f ms", NAMES[k], l.size(), s / 1e6 / l.size(), m / 1e6)); } }
            two.shutdownNow(); Log.i("Test", "done, 1");
        }
        @Override protected void onDraw(Canvas c) {
            int a = (int) (at / HIGH), z = (int) ((at + getHeight()) / HIGH);
            have.keySet().removeIf(k -> k < a - 1 || k > z + 2); asked.removeIf(k -> k < a - 1);
            for (int r = a; r <= z + 2; r++) if (!have.containsKey(r) && asked.add(r)) { int row = r; two.execute(() -> { Bitmap b = load(row); post(() -> { if (asked.remove(row)) have.put(row, b); }); }); }
            for (int r = a; r <= z; r++) { int y = (int) (r * (long) HIGH - at); Bitmap b = have.get(r); seen++; if (b == null) { late++; p.setColor(0xff808080); c.drawRect(0, y, getWidth(), y + HIGH - 8, p); } else c.drawBitmap(b, null, new Rect(0, y, getWidth(), y + HIGH - 8), p); }
        }
    }
}
