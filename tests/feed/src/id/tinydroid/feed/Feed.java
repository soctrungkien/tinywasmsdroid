package id.tinydroid.feed;
import android.animation.*;
import android.app.Activity;
import android.content.Context;
import android.graphics.*;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.*;
import android.view.animation.LinearInterpolator;
import android.widget.*;
/** A feed as social apps have it, and the two usual ways to shimmer while it loads. What is shown: extra "scene" (or the button at the top goes on to the next one). */
public class Feed extends Activity {
    int dp(float v) { return (int) TypedValue.applyDimension(1, v, getResources().getDisplayMetrics()); }
    static final String[] NAMES = { "shimmer", "compose", "feed", "spinner", "slow", "photo", "cold", "sleep", "lock", "pictures", "album", "touch", "barn", "index" };
    int scene; boolean heavy;
    LinearLayout root; FrameLayout body;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String s = getIntent().getStringExtra("scene"); if (s != null) scene = Integer.parseInt(s);
        root = new LinearLayout(this); root.setOrientation(1); root.setBackgroundColor(-1);
        TextView t = new TextView(this); t.setText("feed"); t.setTextSize(24); t.setGravity(17); t.setTextColor(0xff101010); t.setOnClickListener(v -> { scene = (scene + 1) % NAMES.length; show(); });
        root.addView(t, new LinearLayout.LayoutParams(-1, dp(56)));
        body = new FrameLayout(this); root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = new LinearLayout(this); for (int i = 0; i < 5; i++) bar.addView(new Icon(this, i), new LinearLayout.LayoutParams(0, -1, 1)); root.addView(bar, new LinearLayout.LayoutParams(-1, dp(52)));
        setContentView(root); show();
    }
    void show() {
        body.removeAllViews();
        switch (scene) {
            case 0: { Shimmer f = new Shimmer(this); f.addView(column(false)); body.addView(f); f.start(); break; }
            case 1: body.addView(column(true)); break;
            case 4: heavy = true; body.addView(column(true)); break;
            case 2: body.addView(feed(false, 0)); break;
            case 7: case 8: case 9: body.addView(new Stuck(this, scene)); break;
            case 5: body.addView(feed(true, 0)); break;
            case 10: body.addView(feed(false, 10)); break;
            case 11: body.addView(new Touched(this)); break;
            case 13: body.addView(new Index(this)); break;
            case 12: { FrameLayout f = new FrameLayout(this); f.addView(feed(false, 0)); f.addView(new Barn(this), new FrameLayout.LayoutParams(dp(40), dp(40), 17)); body.addView(f); break; }
            case 6: { FrameLayout f = new FrameLayout(this); f.addView(feed(false, 0)); f.addView(new Hoard(this), new FrameLayout.LayoutParams(dp(40), dp(40), 17)); body.addView(f); break; }
            case 3: { FrameLayout f = new FrameLayout(this); f.addView(feed(false, 0)); ProgressBar p = new ProgressBar(this); f.addView(p, new FrameLayout.LayoutParams(dp(40), dp(40), 17)); body.addView(f); break; }
        }
    }
    /** Each picture takes 30 ms, and the log has to say why: the main thread sleeps, waits for a lock that somebody else has, or decodes a big picture */
    static class Stuck extends View {
        final int how; final Paint p = new Paint(); final Object lock = new Object(); int n; byte[] jpeg; volatile boolean has;
        Stuck(Context c, int how) {
            super(c); this.how = how;
            if (how == 8) { Thread t = new Thread(this::hold, "holder"); t.setDaemon(true); t.start(); }
            if (how == 9) { Bitmap b = Bitmap.createBitmap(2800, 2000, Bitmap.Config.ARGB_8888); Canvas k = new Canvas(b); for (int i = 0; i < 3000; i++) { p.setColor(0xff000000 | i * 0x35f1b7); k.drawCircle(i * 7919 % 2800, i * 104729 % 2000, 5 + i % 90, p); } java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 90, o); jpeg = o.toByteArray(); }
        }
        void hold() { try { while (true) { synchronized (lock) { has = true; Thread.sleep(30); has = false; } Thread.sleep(3); } } catch (InterruptedException e) { } }
        void nap() { try { Thread.sleep(30); } catch (InterruptedException e) { } }
        void fetch() { while (!has) Thread.yield(); synchronized (lock) { n++; } }
        void decode() { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length).recycle(); }
        @Override protected void onDraw(Canvas c) { if (how == 7) nap(); else if (how == 8) fetch(); else decode(); p.setColor(0xff000000 | n++ * 0x030507); c.drawRect(n % 200, 20, n % 200 + 40, 60, p); invalidate(); }
    }
    static class Item { String name; Object[] parts = new Object[6]; Item next; long at; }
    /** An app with a big heap: some 35 MB that nobody looks at any more, and for each picture a few posts that stay for some seconds and take the place of others */
    static class Hoard extends View {
        static Item[] old, now; static int n; final Paint p = new Paint(1);
        Hoard(Context c) { super(c); if (old == null) { old = new Item[90000]; now = new Item[8000]; for (int i = 0; i < old.length; i++) { old[i] = item(i); if (i > 0) { old[i].next = old[(int) ((i * 2654435761L >>> 7) % i)]; old[i].parts[5] = old[i - 1].name; } } } }
        static Item item(int i) { Item a = new Item(); a.name = "post number " + i; a.at = i; for (int k = 0; k < 5; k++) a.parts[k] = k == 0 ? new int[14] : k == 1 ? (Object) ("part " + i + " of it") : k == 2 ? new java.util.ArrayList<Object>(java.util.Arrays.asList(a.name, a)) : Long.valueOf(i + k * 1000L); return a; }
        @Override protected void onDraw(Canvas c) {
            for (int k = 0; k < 60; k++) { Item a = item(n); a.next = old[(n * 7919) % 2000]; now[n++ % now.length] = a; }
            // now and then somebody comes back for one of the old ones
            if (n % 600 == 0) { int i = (n / 600 * 7919) % old.length; old[i].parts[4] = now[n % now.length]; }
            p.setColor(0xff000000 | n); c.drawCircle(dp(20), dp(20), dp(15), p); invalidate();
        }
        int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
    }
    /** The heap of a big app that never rests: about 40 MB of settings (trees of maps, read once), and every 0.4 seconds a new page of a feed, about 1 MB, which stays for
     * twelve seconds. By the time it goes its memory has long been packed. Nothing in here depends on the collector: `sum` has to be the same for the same number of pages */
    static class Barn extends View {
        static final int KEEP = 30, EVERY = 400; static java.util.HashMap<String, Object> settings; static final Object[] pages = new Object[KEEP]; static int n, turn; static long next, first, sum; final Paint p = new Paint(1);
        Barn(Context c) { super(c); if (settings == null) { settings = tree(4, 1); settings.put("more", tree(4, 2)); sum = first = read(settings); } }
        static java.util.HashMap<String, Object> tree(int deep, int seed) {
            java.util.HashMap<String, Object> m = new java.util.HashMap<>();
            for (int i = 0; i < 14; i++) m.put("setting_" + deep + "_" + (seed * 31 + i) % 5000, deep > 0 && i < 11 ? tree(deep - 1, seed * 14 + i) : i % 3 == 0 ? (Object) ("value " + seed + " of " + i) : i % 3 == 1 ? (Object) Long.valueOf(seed * 1000L + i) : new String[] { "a" + i, "b" + seed, null });
            return m;
        }
        static long read(Object o) { long h = 7; if (o instanceof java.util.Map) for (java.util.Map.Entry<?, ?> e : ((java.util.Map<?, ?>) o).entrySet()) h += e.getKey().hashCode() * 31L + read(e.getValue()); else if (o instanceof Object[]) for (Object x : (Object[]) o) h = h * 31 + (x == null ? 1 : x.hashCode()); else h = o.hashCode(); return h; }
        /** Posts that know each other, their neighbours on other pages for a while, and some of the settings */
        static Item[] page(int k) { Item[] a = new Item[2600]; for (int i = 0; i < a.length; i++) { a[i] = Hoard.item(k * 7919 + i); a[i].next = a[(int) ((i * 2654435761L >>> 7) % (i + 1))]; a[i].parts[5] = i % 50 == 0 ? settings : a[i / 2].name; } return a; }
        @Override protected void onDraw(Canvas c) {
            long t = android.os.SystemClock.uptimeMillis();
            if (t >= next) { next = t + EVERY; int k = n++ % KEEP; Item[] old = (Item[]) pages[k]; if (old != null) for (Item i : new Item[] { old[7], old[1700] }) sum = sum * 31 + i.name.hashCode() + i.next.name.hashCode(); pages[k] = page(n); }
            if (n == 112 && next - t > EVERY - 10) { android.util.Log.i("barn", "pages " + n + ", settings " + (read(settings) == first ? "as they were" : "BROKEN") + ", sum " + Long.toHexString(sum)); n++; }
            p.setColor(0xff000000 | turn++ * 0x35f1b7); c.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 3f, p); invalidate();
        }
    }
    /** An array with 150,000 elements that nobody looks at, but one of them changes with each picture, and some garbage is made (tests how much of the array the collector looks at) */
    static class Index extends View {
        static final Object[] all = new Object[150000]; static int n; final Paint p = new Paint(1);
        Index(Context c) { super(c); for (int i = 0; i < all.length; i++) all[i] = i % 3 == 0 ? "entry " + i : (Object) Integer.valueOf(i); }
        @Override protected void onDraw(Canvas c) {
            all[(int) (n * 7919L % all.length)] = "changed " + n++; Object[] o = new Object[60]; for (int i = 0; i < o.length; i++) o[i] = new int[250];
            if (n == 600) { long h = 7; for (Object x : all) h = h * 31 + x.hashCode(); android.util.Log.i("index", "sum " + Long.toHexString(h)); }
            p.setColor(0xff000000 | n * 0x35f1b7); c.drawCircle(getWidth() / 2f, getHeight() / 2f, 40, p); invalidate();
        }
    }
    /** 60 MB that live, and nothing moves. A finger on the left half replaces a quarter of them, one on the right half only wants to be seen (script: "finger") */
    static class Touched extends View {
        static Item[] all; static int n; final Paint p = new Paint(1);
        Touched(Context c) { super(c); if (all == null) { all = new Item[150000]; for (int i = 0; i < all.length; i++) fresh(i); } }
        // (neighbours do not go together, so there are holes everywhere)
        static void fresh(int i) { Item a = Hoard.item(i); Item o = all[(int) ((i * 2654435761L >>> 7) % all.length)]; a.next = o; if (o != null) { a.parts[5] = o.name; o.next = null; } all[i] = a; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getAction() == 0) { n++; if (e.getX() < getWidth() / 2) for (int k = 0; k < all.length / 4; k++) fresh((int) ((k * 4L + n) % all.length)); invalidate(); }
            return true;
        }
        @Override protected void onDraw(Canvas c) { p.setColor(0xff000000 | n * 0x35f1b7); c.drawRect(20, 20, getWidth() - 20, 200, p); }
    }
    View column(boolean self) { LinearLayout c = new LinearLayout(this); c.setOrientation(1); for (int i = 0; i < 6; i++) c.addView(new Row(this, self), new LinearLayout.LayoutParams(-1, dp(129))); return c; }
    /** As a library for this does it: everything below in a layer of its own, then a gradient on top of all of it with DST_IN */
    class Shimmer extends FrameLayout {
        final Paint p = new Paint(1); final Matrix m = new Matrix(); LinearGradient g; float at; ValueAnimator a;
        Shimmer(Context c) { super(c); setWillNotDraw(false); p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN)); setLayerType(LAYER_TYPE_HARDWARE, new Paint()); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { g = new LinearGradient(0, 0, w, 0, new int[] { 0x4cffffff, -1, -1, 0x4cffffff }, new float[] { .25f, .4995f, .5005f, .75f }, Shader.TileMode.CLAMP); p.setShader(g); }
        void start() { a = ValueAnimator.ofFloat(0, 1); a.setDuration(1000); a.setRepeatCount(-1); a.setInterpolator(new LinearInterpolator()); a.addUpdateListener(v -> { at = (Float) v.getAnimatedValue(); invalidate(); }); a.start(); }
        @Override protected void dispatchDraw(Canvas c) { super.dispatchDraw(c); if (g == null) return; float w = getWidth(), h = getHeight(), k = (float) Math.tan(Math.toRadians(20)), tw = w + k * h; m.reset(); m.setRotate(20, w / 2, h / 2); m.preTranslate(-tw + 2 * tw * at, 0); g.setLocalMatrix(m); c.drawRect(0, 0, w, h, p); }
        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); a.cancel(); }
    }
    /** A post that is not there yet: a round one and three bars. By itself: each of them painted with a gradient that moves */
    class Row extends View {
        final Paint p = new Paint(1); final boolean self; ValueAnimator a; float at;
        Row(Context c, boolean self) { super(c); this.self = self; p.setColor(0xffe4e4e4); }
        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); if (!self) return; a = ValueAnimator.ofFloat(0, 1); a.setDuration(1200); a.setRepeatCount(-1); a.setInterpolator(new LinearInterpolator()); a.addUpdateListener(v -> { at = (Float) v.getAnimatedValue(); invalidate(); }); a.start(); }
        @Override protected void onDetachedFromWindow() { super.onDetachedFromWindow(); if (a != null) a.cancel(); }
        @Override protected void onDraw(Canvas c) {
            if (heavy) { long t = System.nanoTime(); while (System.nanoTime() - t < 6000000) at += 1e-9f; }
            if (self) { float x = getWidth() * (at * 2 - .5f); p.setShader(new LinearGradient(x - dp(120), 0, x, 0, new int[] { 0xffececec, 0xffdcdcdc, 0xffececec }, null, Shader.TileMode.CLAMP)); }
            c.drawCircle(dp(30), dp(46), dp(22), p);
            float r = dp(3); c.drawRoundRect(dp(60), dp(24), dp(174), dp(39), r, r, p); c.drawRoundRect(dp(60), dp(45), dp(297), dp(61), r, r, p); c.drawRoundRect(dp(60), dp(67), dp(267), dp(83), r, r, p);
        }
    }
    class Icon extends View {
        final int k; final Paint p = new Paint(1); final Path q = new Path();
        Icon(Context c, int k) { super(c); this.k = k; p.setStyle(k == 0 ? Paint.Style.FILL : Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(0xff202020); }
        @Override protected void onDraw(Canvas c) {
            float x = getWidth() / 2f, y = getHeight() / 2f, s = Math.min(dp(11), getHeight() / 2f - dp(1)); q.rewind();
            switch (k) {
                case 0: q.moveTo(x - s, y - s * .1f); q.lineTo(x, y - s); q.lineTo(x + s, y - s * .1f); q.lineTo(x + s, y + s); q.lineTo(x - s, y + s); q.close(); break;
                case 1: q.moveTo(x - s, y - s); q.lineTo(x + s, y); q.lineTo(x - s, y + s); q.lineTo(x - s * .5f, y); q.close(); break;
                case 2: q.moveTo(x - s, y); q.lineTo(x + s, y); q.moveTo(x, y - s); q.lineTo(x, y + s); break;
                case 3: q.moveTo(x, y + s); q.cubicTo(x - s * 2, y - s * .3f, x - s * .7f, y - s * 1.4f, x, y - s * .4f); q.cubicTo(x + s * .7f, y - s * 1.4f, x + s * 2, y - s * .3f, x, y + s); break;
                default: q.addCircle(x, y - s * .4f, s * .5f, Path.Direction.CW); q.addArc(x - s, y + s * .3f, x + s, y + s * 1.9f, 180, 180);
            }
            c.drawPath(q, p);
        }
    }
    static final String WORDS = "Today the weather is very bright and I walk to the morning market to buy some fruit, mangoes, bananas and vegetables still fresh from the garden of our neighbour in the small village near the mountain";
    static String words(int i, int n) { String[] w = WORDS.split(" "); StringBuilder s = new StringBuilder(); for (int k = 0; k < n; k++) s.append(w[(i * 7 + k * 3) % w.length]).append(k % 9 == 8 ? ". " : " "); return s.toString(); }
    Bitmap photo(int i, int w, int h) { Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); Paint p = new Paint(1); p.setShader(new LinearGradient(0, 0, w, h, 0xff000000 | i * 0x3f5a77, 0xff000000 | (i + 3) * 0x71c2e1, Shader.TileMode.CLAMP)); c.drawPaint(p); p.setShader(null); for (int k = 0; k < 24; k++) { p.setColor(0x60000000 | (i * 977 + k * 0x35f1b) & 0xffffff); c.drawCircle((k * 97 + i * 31) % w, (k * 53 + i * 17) % h, h / 6f, p); } return b; }
    /** What a camera adds to each pixel */
    static Bitmap grain;
    Bitmap taken(int i) {
        if (grain == null) { int[] n = new int[256 * 256]; java.util.Random r = new java.util.Random(5); for (int k = 0; k < n.length; k++) { int g = 128 + (int) (r.nextGaussian() * 40); n[k] = 0x18000000 | 0x010101 * Math.max(0, Math.min(255, g)); } grain = Bitmap.createBitmap(n, 256, 256, Bitmap.Config.ARGB_8888); }
        Bitmap b = photo(i, 1080, 1350); Paint p = new Paint(); p.setShader(new BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)); new Canvas(b).drawPaint(p); return b;
    }
    /** A picture with round corners, as clipToOutline makes them */
    static class Round extends ImageView { Round(Context c, float r) { super(c); setScaleType(ScaleType.CENTER_CROP); setClipToOutline(true); setOutlineProvider(new ViewOutlineProvider() { @Override public void getOutline(View v, Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r); } }); } }
    /** `fresh`: a new photo each time, of the size that phones take from the net, and nobody recycles the old ones */
    View feed(boolean fresh, int kept) {
        final Bitmap[] album = new Bitmap[Math.max(kept, 1)];
        final Bitmap[] ph = new Bitmap[6], av = new Bitmap[6]; for (int i = 0; i < 6; i++) { ph[i] = photo(i + 1, 640, 400); av[i] = photo(i + 9, 96, 96); }
        ListView l = new ListView(this); l.setDividerHeight(dp(1));
        l.setAdapter(new BaseAdapter() {
            public int getCount() { return 9000; } public Object getItem(int i) { return i; } public long getItemId(int i) { return i; }
            public View getView(int i, View v, ViewGroup g) {
                Object[] h;
                if (v == null) {
                    LinearLayout r = new LinearLayout(Feed.this); r.setPadding(dp(12), dp(12), dp(12), dp(8));
                    Round a = new Round(Feed.this, dp(20)); r.addView(a, new LinearLayout.LayoutParams(dp(40), dp(40)));
                    LinearLayout c = new LinearLayout(Feed.this); c.setOrientation(1); c.setPadding(dp(12), 0, 0, 0); r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
                    TextView n = new TextView(Feed.this); n.setTypeface(Typeface.DEFAULT_BOLD); n.setTextSize(15); n.setTextColor(0xff101010); c.addView(n);
                    TextView t = new TextView(Feed.this); t.setTextSize(15); t.setTextColor(0xff202020); t.setLineSpacing(dp(2), 1); c.addView(t);
                    Round p = new Round(Feed.this, dp(12)); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(190)); lp.topMargin = dp(8); c.addView(p, lp);
                    LinearLayout k = new LinearLayout(Feed.this); for (int x = 1; x < 5; x++) k.addView(new Icon(Feed.this, x), new LinearLayout.LayoutParams(dp(48), dp(36))); c.addView(k);
                    v = r; v.setTag(h = new Object[] { a, n, t, p });
                } else h = (Object[]) v.getTag();
                ((ImageView) h[0]).setImageBitmap(av[i % 6]); ((TextView) h[1]).setText("user_" + i + "  " + (i % 23 + 1) + "j"); ((TextView) h[2]).setText(words(i, 8 + i * 5 % 34)); ((ImageView) h[3]).setImageBitmap(i % 2 != 0 ? ph[i % 6] : fresh ? photo(i, 1080, 1350) : kept > 0 ? album[i / 2 % kept] != null ? album[i / 2 % kept] : (album[i / 2 % kept] = taken(i)) : ph[i % 6]); ((View) h[3]).setVisibility(i % 2 == 0 ? 0 : 8);
                return v;
            }
        });
        return l;
    }
}
