package id.tinydroid.suite;

import android.app.*;
import android.content.Intent;
import android.graphics.*;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.io.*;
import java.util.*;

/**
 * The app as its own tests see it: they start in the place of its first screen (`am instrument`), and have fingers, a keyboard, eyes and a shell.
 * What comes out is a line for each, like that of `Suite`.
 */
public class Instrument extends Instrumentation {
    /** A line to write in, a button, and a field that remembers where a finger went */
    public static class Screen extends Activity {
        EditText text; Button b; View field; int clicks; VelocityTracker v; float vx, vy, most; final StringBuilder touched = new StringBuilder(); final StringBuilder keys = new StringBuilder();
        @Override protected void onCreate(Bundle s) {
            super.onCreate(s); LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); l.setFitsSystemWindows(true); text = new EditText(this); l.addView(text); b = new Button(this); b.setText("Press"); b.setAllCaps(false); b.setOnClickListener(x -> clicks++); l.addView(b);
            field = new View(this) { @Override public boolean onTouchEvent(MotionEvent e) {
                int a = e.getActionMasked(); if (a == MotionEvent.ACTION_DOWN) { v = VelocityTracker.obtain(); touched.setLength(0); } v.addMovement(e); touched.append(a); if (a == MotionEvent.ACTION_MOVE) most = Math.max(most, e.getHistorySize());
                if (a == MotionEvent.ACTION_UP) { v.computeCurrentVelocity(1000); vx = v.getXVelocity(); vy = v.getYVelocity(); v.recycle(); } return true;
            } };
            field.setBackgroundColor(0xff2060c0); l.addView(field, new LinearLayout.LayoutParams(-1, -1)); setContentView(l);
        }
        @Override public boolean onKeyDown(int c, KeyEvent e) { keys.append(KeyEvent.keyCodeToString(c).substring(8)).append(' '); return super.onKeyDown(c, e); }
    }
    /** Its window stays empty for as long as it wants, as that of Flutter until its engine has made a picture. */
    public static class Empty extends Activity {
        static volatile boolean ready;
        @Override protected void onCreate(Bundle s) { super.onCreate(s); View v = new View(this); v.setBackgroundColor(0xff00aa55); setContentView(v); getWindow().setBackgroundDrawable(null); v.getViewTreeObserver().addOnPreDrawListener(() -> ready); }
    }
    interface T { void run() throws Exception; }
    int bad, good;
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    void test(String n, T t) {
        String r; try { t.run(); r = "ok"; good++; } catch (Throwable e) { StringWriter w = new StringWriter(); e.printStackTrace(new PrintWriter(w)); r = "FAILED " + w; bad++; }
        Bundle b = new Bundle(); b.putString(REPORT_KEY_STREAMRESULT, "\n" + n + ": " + r); sendStatus(0, b);
    }
    @Override public void onCreate(Bundle a) { super.onCreate(a); args = a; start(); }
    Bundle args;
    String shell(String c) throws IOException { try (InputStream i = new ParcelFileDescriptor.AutoCloseInputStream(getUiAutomation().executeShellCommand(c))) { return new String(Suite.all(i)).trim(); } }
    /** A finger goes from one place to another in a straight line, a step each 10 ms. */
    void drag(float x, float y, float dx, float dy, int n) {
        long t = SystemClock.uptimeMillis(); sendPointerSync(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0));
        for (int i = 1; i <= n; i++) sendPointerSync(MotionEvent.obtain(t, t + i * 10, MotionEvent.ACTION_MOVE, x + dx * i, y + dy * i, 0)); sendPointerSync(MotionEvent.obtain(t, t + n * 10, MotionEvent.ACTION_UP, x + dx * n, y + dy * n, 0));
    }
    @Override public void onStart() {
        super.onStart();
        Screen[] l = { null };
        test("starts where the tests want", () -> {
            eq(args.getString("word"), "one two"); l[0] = (Screen) startActivitySync(new Intent(getTargetContext(), Screen.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); waitForIdleSync(); eq(l[0].hasWindowFocus(), true); eq(getContext().getPackageName(), "id.tinydroid.suite");
        });
        test("typed", () -> {
            Screen a = l[0]; runOnMainSync(() -> a.text.requestFocus()); sendStringSync("Hello, Budi!"); eq(a.text.getText().toString(), "Hello, Budi!"); sendKeyDownUpSync(KeyEvent.KEYCODE_DEL); sendCharacterSync(KeyEvent.KEYCODE_A); eq(a.text.getText().toString(), "Hello, Budia");
            // letters with signs are typed with a dead key first; what nobody wants comes to the activity
            KeyCharacterMap k = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD); eq(KeyCharacterMap.getDeadChar('´', 'e'), (int) 'é'); eq(k.get(KeyEvent.KEYCODE_2, KeyEvent.META_SHIFT_ON), (int) '@'); eq(k.getNumber(KeyEvent.KEYCODE_7), '7'); eq(k.getDisplayLabel(KeyEvent.KEYCODE_Q), 'Q');
            sendKeyDownUpSync(KeyEvent.KEYCODE_F5); eq(a.keys.toString().contains("F5 "), true); sendKeyDownUpSync(KeyEvent.KEYCODE_TAB); boolean[] f = { true }; runOnMainSync(() -> f[0] = a.text.hasFocus()); eq(f[0], false);
        });
        test("touched", () -> {
            Screen a = l[0]; int[] at = new int[2]; a.b.getLocationOnScreen(at); float x = at[0] + 20, y = at[1] + 20; long t = SystemClock.uptimeMillis();
            sendPointerSync(MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)); sendPointerSync(MotionEvent.obtain(t, t + 40, MotionEvent.ACTION_UP, x, y, 0)); waitForIdleSync(); eq(a.clicks, 1);
            // 10 and 5 pixels every 10 ms are 1000 and 500 a second
            a.field.getLocationOnScreen(at); drag(at[0] + 50, at[1] + 50, 10, 5, 20); eq(a.touched.charAt(0) + "" + a.touched.charAt(a.touched.length() - 1), "01"); if (Math.abs(a.vx - 1000) > 5 || Math.abs(a.vy - 500) > 5) eq(a.vx + " " + a.vy, "1000 500");
            // a finger that rests at the end does not throw anything; the device says so itself when a mouse does
            t = SystemClock.uptimeMillis(); x = at[0] + 50; y = at[1] + 50; sendPointerSync(MotionEvent.obtain(t, t, 0, x, y, 0)); for (int i = 1; i < 9; i++) sendPointerSync(MotionEvent.obtain(t, t + i * 10, 2, x + i * 20, y, 0)); sendPointerSync(MotionEvent.obtain(t, t + 300, 2, x + 160, y, 0)); sendPointerSync(MotionEvent.obtain(t, t + 301, 1, x + 160, y, 0)); eq(a.vx, 0f);
            shell("input motionevent DOWN " + (int) x + " " + (int) y); for (int i = 1; i < 9; i++) { shell("input motionevent MOVE " + (int) (x + i * 20) + " " + (int) y); Thread.sleep(8); } Thread.sleep(60); shell("input motionevent UP " + (int) (x + 160) + " " + (int) y); waitForIdleSync(); eq(a.touched.toString().endsWith("21"), true); eq(a.vx, 0f);
        });
        test("seen", () -> {
            Screen a = l[0]; UiAutomation u = getUiAutomation(); AccessibilityNodeInfo r = u.getRootInActiveWindow(); eq(r.getPackageName().toString(), "id.tinydroid.suite"); List<AccessibilityNodeInfo> f = r.findAccessibilityNodeInfosByText("Press"); eq(f.size(), 1); eq(f.get(0).getClassName().toString(), "android.widget.Button");
            int c = a.clicks; eq(f.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK), true); waitForIdleSync(); eq(a.clicks, c + 1); Rect q = new Rect(); f.get(0).getBoundsInScreen(q); int[] at = new int[2]; a.b.getLocationOnScreen(at); eq(q.left + " " + q.top, at[0] + " " + at[1]);
            a.field.getLocationOnScreen(at); Bitmap b = u.takeScreenshot(); eq(b.getPixel(at[0] + 9, at[1] + 9), 0xff2060c0);
        });
        test("what a slow activity shows first", () -> {
            Empty.ready = false; UiAutomation u = getUiAutomation(); Activity[] a = { null }; ActivityMonitor m = addMonitor(Empty.class.getName(), null, false);
            l[0].startActivity(new Intent(l[0], Empty.class)); a[0] = waitForMonitorWithTimeout(m, 5000);
            // the background of the theme that its manifest names is there, whatever the activity has done with its window since
            Bitmap b = null; for (int i = 0; i < 60 && (b == null || b.getPixel(20, b.getHeight() - 20) != 0xff336699); i++) { SystemClock.sleep(50); b = u.takeScreenshot(); }
            eq(Integer.toHexString(b.getPixel(20, b.getHeight() - 20)), "ff336699"); eq(Integer.toHexString(b.getPixel(b.getWidth() / 2, b.getHeight() / 2)), "ffcc3300");
            Empty.ready = true; runOnMainSync(() -> a[0].getWindow().getDecorView().invalidate());
            for (int i = 0; i < 60 && b.getPixel(20, b.getHeight() - 20) != 0xff00aa55; i++) { SystemClock.sleep(50); b = u.takeScreenshot(); }
            eq(Integer.toHexString(b.getPixel(20, b.getHeight() - 20)), "ff00aa55"); eq(Integer.toHexString(b.getPixel(b.getWidth() / 2, b.getHeight() / 2)), "ff00aa55");
            runOnMainSync(() -> a[0].finish()); waitForIdleSync();
        });
        test("told to the shell", () -> {
            eq(shell("id").startsWith("uid=2000(shell)"), true); eq(shell("echo one two"), "one two"); eq(shell("settings put global test 5"), ""); eq(Settings.Global.getInt(getTargetContext().getContentResolver(), "test"), 5); eq(shell("settings get global test"), "5"); eq(shell("settings delete global test"), "Deleted 1 rows");
            eq(shell("appops set id.tinydroid.suite WRITE_SETTINGS allow"), ""); eq(Settings.System.canWrite(getTargetContext()), true); Settings.System.putInt(getTargetContext().getContentResolver(), "screen_brightness", 77); eq(shell("settings get system screen_brightness"), "77"); shell("appops set id.tinydroid.suite WRITE_SETTINGS default"); eq(Settings.System.canWrite(getTargetContext()), false);
            for (int i = 0; i < 12; i++) eq(shell("echo " + i), "" + i); eq(shell("pm path id.tinydroid.suite"), "package:" + getTargetContext().getPackageCodePath());
        });
        Bundle b = new Bundle(); b.putString(REPORT_KEY_STREAMRESULT, "\n" + good + " ok, " + bad + " failed"); finish(Activity.RESULT_OK, b);
    }
}
