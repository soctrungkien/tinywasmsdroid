package id.tinydroid.suite;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.opengl.GLSurfaceView;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.util.Locale;
import java.util.concurrent.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;
import static android.opengl.GLES20.*;

/** The device is held another way: what activities, windows and the display say about it. */
public class Rotate extends Activity {
    static final BlockingQueue<String> log = new LinkedBlockingQueue<>();
    static volatile Rotate now;
    static volatile int entered;
    @Override public void onEnterAnimationComplete() { entered++; }
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static String shape(int w, int h) { return w > h ? "lies" : "stands"; }
    /** What it was told: how it is held by the configuration, by the display and by its own window */
    void say(String what) {
        Configuration c = getResources().getConfiguration();
        Point p = new Point();
        Display d = getWindowManager().getDefaultDisplay();
        d.getRealSize(p);
        log.add(getClass().getSimpleName() + " " + what + ": " + (c.orientation == Configuration.ORIENTATION_LANDSCAPE ? "lies" : "stands") + " " + shape(c.screenWidthDp, c.screenHeightDp) + " " + shape(p.x, p.y) + " " + d.getRotation());
    }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        now = this;
        say(b == null ? "made" : "made again");
        View v = new View(this) { @Override protected void onSizeChanged(int w, int h, int x, int y) { log.add("view " + shape(w, h)); } };
        setContentView(v);
    }
    @Override public void onConfigurationChanged(Configuration c) { super.onConfigurationChanged(c); say("told"); }
    /** Lies from the start, as its manifest says, and deals with whatever comes itself */
    public static class Landscape extends Rotate { }
    /** Does not say that it can deal with it: it is made anew. */
    public static class Ordinary extends Rotate { }

    /**
     * A game that turns the device while it is played. If the graphics card draws, its pictures go straight into the window of the computer, past what follows a turn there.
     * What it feels is in the log, for whoever presses in that window (host/src/win/check.rs). `am start … --ei load 60` draws everything sixty times: too much for a slow card
     * (tests/mesa/turn.ps1).
     */
    public static class Main extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            GLSurfaceView v = new GLSurfaceView(this) {
                @Override public boolean onTouchEvent(MotionEvent e) {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) Log.i("Rotate", "touch " + Math.round(e.getX()) + " " + Math.round(e.getY()));
                    return true;
                }
            };
            v.setEGLContextClientVersion(2);
            v.setRenderer(new GLSurfaceView.Renderer() {
                final int load = getIntent().getIntExtra("load", 1);
                int n, w, h;
                public void onSurfaceCreated(GL10 g, EGLConfig c) { }
                public void onSurfaceChanged(GL10 g, int w, int h) { this.w = w; this.h = h; Log.i("Rotate", "surface " + w + " " + h); }
                public void onDrawFrame(GL10 g) {
                    // 25 fields with colours of their own: from those one can tell whether the window shows them (host/src/win/gl.rs)
                    glEnable(GL_SCISSOR_TEST);
                    for (int i = 0; i < 25 * load; i++) {
                        int k = i % 25;
                        glScissor(k % 5 * w / 5, k / 5 * h / 5, w / 5 + 1, h / 5 + 1);
                        glClearColor(k % 5 / 4f, k / 5 / 4f, k * 7 % 25 / 24f, 1);
                        glClear(GL_COLOR_BUFFER_BIT);
                    }
                    if (++n == (load > 1 ? 10 : 120)) runOnUiThread(() -> setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE));
                }
            });
            setContentView(v);
        }
    }

    /** Does its intent say that it begins a task? An activity that wants one of its own and finds nothing there starts itself once more and ends. */
    static String task(Intent i) { return (i.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0 ? " as a task" : ""; }
    /** Looks in onCreate whether the work is done that was begun before it was started */
    public static class After extends Activity {
        static volatile int done;
        static volatile String how;
        static final BlockingQueue<Integer> found = new LinkedBlockingQueue<>();
        @Override protected void onCreate(Bundle b) { super.onCreate(b); how = task(getIntent()); found.add(done); finish(); }
    }
    /** There is only one of it (singleTask), until everything begins anew */
    public static class Single extends Activity {
        static final BlockingQueue<String> log = new LinkedBlockingQueue<>();
        static int made;
        final int me = ++made;
        @Override protected void onCreate(Bundle b) { super.onCreate(b); log.add("made " + me + task(getIntent())); }
        @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); log.add("told " + me + task(i)); }
        @Override protected void onDestroy() { super.onDestroy(); log.add("gone " + me); }
    }
    /** The last test: the activity of the others is gone afterwards */
    static void last(Suite s) {
        s.test("a task is cleared", () -> {
            Intent i = new Intent(s, Single.class);
            BlockingQueue<String> l = Single.log;
            s.startActivity(i);
            // (it hears that it is one, although nobody has asked for it)
            eq(l.poll(5, TimeUnit.SECONDS), "made 1 as a task");
            s.startActivity(i);
            eq(l.poll(5, TimeUnit.SECONDS), "told 1 as a task");
            s.startActivity(new Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            java.util.TreeSet<String> two = new java.util.TreeSet<>();
            for (int k = 0; k < 2; k++) two.add(String.valueOf(l.poll(5, TimeUnit.SECONDS)));
            eq(two.toString(), "[gone 1, made 2 as a task]");
            for (int k = 0; k < 100 && !s.isDestroyed(); k++) Thread.sleep(20);
            eq(s.isDestroyed(), true);
        });
    }
    static int work(int ms) { int n = 0; for (long e = SystemClock.currentThreadTimeMillis() + ms; SystemClock.currentThreadTimeMillis() < e; ) n++; return n; }

    static void heard(String... w) throws Exception { for (String x : w) eq(log.poll(5, TimeUnit.SECONDS), x); }
    static void quiet() throws Exception { eq(log.poll(200, TimeUnit.MILLISECONDS), null); }
    static void want(int o) { Rotate p = now; p.runOnUiThread(() -> p.setRequestedOrientation(o)); }
    static void all(Suite s) {
        s.test("an activity finds what was begun before it", () -> {
            ExecutorService a = Executors.newSingleThreadExecutor(), b = Executors.newSingleThreadExecutor();
            // (the first use of all these classes takes longer than what the test is about)
            a.submit(() -> b.submit(() -> work(3)).get()).get();
            // (it waits 30 ms at most, and when each step is checked, in suite3, that is not always enough: then once more)
            for (int k = 1, again = 0; k <= 3; k++) {
                int n = k;
                s.runOnUiThread(() -> {
                    a.execute(() -> { work(3); b.execute(() -> { work(3); After.done = n; }); });
                    s.startActivity(new Intent(s, After.class));
                });
                Integer f = After.found.poll(5, TimeUnit.SECONDS);
                if (f != null && f != n && again++ < 2) { a.submit(() -> b.submit(() -> 0).get()).get(); After.done = 0; k--; continue; }
                eq(f, n);
            }
            // but whoever never ends holds nobody up
            Thread t = new Thread(() -> { while (!Thread.currentThread().isInterrupted()) work(1); }); t.start();
            s.runOnUiThread(() -> s.startActivity(new Intent(s, After.class)));
            eq(After.found.poll(5, TimeUnit.SECONDS), 3);
            t.interrupt(); a.shutdown(); b.shutdown();
        });
        s.test("what an intent says about a task", () -> {
            Intent i = new Intent(s, After.class);
            // one activity starts another, or two of them: the second one is started by the first
            s.startActivity(i); eq(After.found.poll(5, TimeUnit.SECONDS), After.done); eq(After.how, "");
            s.startActivities(new Intent[] { i, i }); for (int k = 0; k < 2; k++) { eq(After.found.poll(5, TimeUnit.SECONDS), After.done); eq(After.how, ""); }
            // no activity has started this one
            android.app.PendingIntent.getActivity(s, 0, i, 0).send(); eq(After.found.poll(5, TimeUnit.SECONDS), After.done); eq(After.how, " as a task"); eq(task(i), "");
        });
        s.test("the name of a window", () -> {
            View v = s.getWindow().getDecorView(), in = ((ViewGroup) s.findViewById(android.R.id.content)).getChildAt(0);
            WindowId w = v.getWindowId();
            eq(w != null && w.equals(in.getWindowId()), true); eq(w.isFocused(), true); eq(new View(s).getWindowId(), null);
            BlockingQueue<String> l = new LinkedBlockingQueue<>();
            WindowId.FocusObserver[] o = new WindowId.FocusObserver[1];
            android.app.Dialog[] d = new android.app.Dialog[1];
            s.runOnUiThread(() -> {
                o[0] = new WindowId.FocusObserver() { public void onFocusGained(WindowId x) { l.add("has it " + x.equals(w)); } public void onFocusLost(WindowId x) { l.add("lost it " + x.equals(w)); } };
                w.registerFocusObserver(o[0]);
                d[0] = new android.app.Dialog(s); d[0].setContentView(new View(s)); d[0].show();
            });
            eq(l.poll(5, TimeUnit.SECONDS), "lost it true");
            eq(d[0].getWindow().getDecorView().getWindowId().equals(w), false);
            s.runOnUiThread(() -> d[0].dismiss());
            eq(l.poll(5, TimeUnit.SECONDS), "has it true");
            w.unregisterFocusObserver(o[0]);
        });
        s.test("landscape", () -> {
            int[] turns = { 0 };
            DisplayManager m = s.getSystemService(DisplayManager.class);
            DisplayManager.DisplayListener l = new DisplayManager.DisplayListener() { public void onDisplayAdded(int d) { } public void onDisplayRemoved(int d) { } public void onDisplayChanged(int d) { turns[0]++; } };
            m.registerDisplayListener(l, new Handler(Looper.getMainLooper()));
            entered = 0;
            s.startActivity(new Intent(s, Landscape.class));
            // right from the start, not turned afterwards
            heard("Landscape made: lies lies lies 1", "view lies"); quiet(); eq(entered, 1);
            want(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            heard("Landscape told: stands stands stands 0", "view stands"); quiet();
            want(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE);
            heard("Landscape told: lies lies lies 3", "view lies"); quiet();
            // the one below comes back, and with it the way it is held
            now.finish();
            for (int i = 0; i < 50 && s.getWindowManager().getDefaultDisplay().getRotation() != 0; i++) Thread.sleep(50);
            eq(s.getWindowManager().getDefaultDisplay().getRotation(), 0);
            eq(s.getResources().getConfiguration().orientation, Configuration.ORIENTATION_PORTRAIT);
            // the main thread hears of it in a message, which may still be on its way
            for (int i = 0; i < 50 && turns[0] < 4; i++) Thread.sleep(50);
            m.unregisterDisplayListener(l);
            eq(turns[0], 4);
        });
        s.test("landscape, in a language of its own", () -> {
            Locale own = new Locale("pt", "BR"), was = Locale.getDefault();
            s.startActivity(new Intent(s, Landscape.class));
            heard("Landscape made: lies lies lies 1", "view lies"); quiet();
            // what the app chooses for itself is not the language of the device: nothing but the way it is held has changed
            Locale.setDefault(own);
            want(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            heard("Landscape told: stands stands stands 0", "view stands"); quiet();
            eq(now.getResources().getConfiguration().getLocales().get(0), was);
            // and from then on it has that one again, as on a phone
            eq(Locale.getDefault(), was);
            now.finish();
            Thread.sleep(300);
        });
        s.test("landscape, made again", () -> {
            s.startActivity(new Intent(s, Ordinary.class));
            heard("Ordinary made: stands stands stands 0", "view stands");
            want(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            heard("Ordinary made again: lies lies lies 1", "view lies"); quiet();
            want(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            heard("Ordinary made again: stands stands stands 0", "view stands"); quiet();
            now.finish();
            Thread.sleep(300);
        });
    }
}
