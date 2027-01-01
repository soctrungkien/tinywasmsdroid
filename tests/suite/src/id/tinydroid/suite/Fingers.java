package id.tinydroid.suite;

import android.app.Instrumentation;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.ColorDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import static id.tinydroid.suite.Suite.eq;

/** Fingers and keys: who has the focus, what is dragged, a pointer for one window alone; what lies above a view, and toasts. */
final class Fingers {
    static void ui(Suite s, Suite.T t) throws Exception { FutureTask<Void> f = new FutureTask<>(() -> { t.run(); return null; }); s.runOnUiThread(f); f.get(20, TimeUnit.SECONDS); }
    static void until(Callable<Boolean> c, String what) throws Exception { for (int i = 0; i < 300; i++) { if (c.call()) return; Thread.sleep(10); } throw new AssertionError("never: " + what); }
    static void finger(Instrumentation in, int action, float x, float y, long down) { MotionEvent e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0); e.setSource(InputDevice.SOURCE_TOUCHSCREEN); in.sendPointerSync(e); e.recycle(); }
    static final List<String> seen = Collections.synchronizedList(new ArrayList<>()); static volatile android.app.Activity now;
    static class Here extends android.app.Activity {
        View v;
        @Override protected void onCreate(Bundle b) { super.onCreate(b); FrameLayout f = new FrameLayout(this); v = new View(this); v.setBackgroundColor(0xffff0000); v.setTransitionName("box"); boolean there = this instanceof There; f.addView(v, new FrameLayout.LayoutParams(there ? 200 : 50, there ? 200 : 50, there ? Gravity.CENTER : Gravity.TOP)); setContentView(f); now = this; }
        @Override protected void onStop() { super.onStop(); seen.add("stop"); }
        @Override public void onActivityReenter(int r, Intent d) { seen.add("again " + r); }
    }
    static class There extends Here {
        @Override protected void onCreate(Bundle b) { super.onCreate(b); getWindow().getSharedElementEnterTransition().addListener(new android.transition.TransitionListenerAdapter() { @Override public void onTransitionStart(android.transition.Transition t) { seen.add("begins"); } @Override public void onTransitionEnd(android.transition.Transition t) { seen.add("there"); } }); }
        @Override protected void onStop() { super.onStop(); }
        @Override public void onEnterAnimationComplete() { seen.add("in"); }
    }
    static void all(Suite s) {
        Instrumentation in = new Instrumentation();
        // a menu whose background is opaque still lets one see what is below while it fades in: TINYDROID_PAINT=check sees whether it was black
        s.test("a sign that is stopped", () -> {
            // it says so soon, however long it would have turned
            CountDownLatch over = new CountDownLatch(1); android.app.Dialog[] d = { null };
            android.graphics.drawable.AnimatedVectorDrawable a = (android.graphics.drawable.AnimatedVectorDrawable) s.getDrawable(R.drawable.mark), e = (android.graphics.drawable.AnimatedVectorDrawable) s.getDrawable(R.drawable.mark_through);
            ui(s, () -> {
                a.registerAnimationCallback(new android.graphics.drawable.Animatable2.AnimationCallback() { @Override public void onAnimationEnd(android.graphics.drawable.Drawable x) { over.countDown(); } });
                LinearLayout l = new LinearLayout(s); for (android.graphics.drawable.Drawable x : new android.graphics.drawable.Drawable[] { a, e }) { ImageView v = new ImageView(s); v.setImageDrawable(x); l.addView(v); }
                d[0] = new android.app.Dialog(s); d[0].setContentView(l); d[0].show(); a.start(); e.start();
            });
            try {
                Thread.sleep(300); eq(a.isRunning() && e.isRunning() && over.getCount() == 1, true);
                ui(s, () -> { a.stop(); e.stop(); }); eq(over.await(2, TimeUnit.SECONDS), true); until(() -> !a.isRunning() && !e.isRunning(), "both have stopped");
                // and one that turns for ever does so again when it is started again
                ui(s, e::start); Thread.sleep(400); eq(e.isRunning(), true); ui(s, e::stop);
            } finally { ui(s, d[0]::dismiss); }
        });
        s.test("a menu that fades in", () -> {
            android.widget.PopupWindow[] w = { null };
            ui(s, () -> { View v = new View(s); w[0] = new android.widget.PopupWindow(v, 200, 200); w[0].setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff2060c0)); w[0].setElevation(16); w[0].setEnterTransition(new android.transition.Fade().setDuration(250)); w[0].showAtLocation(s.getWindow().getDecorView(), Gravity.CENTER, 0, 0); });
            Thread.sleep(500); ui(s, () -> { Suite.eq(((android.view.WindowManager.LayoutParams) w[0].getContentView().getRootView().getLayoutParams()).format, android.graphics.PixelFormat.TRANSLUCENT); w[0].dismiss(); });
        });
        s.test("fingers and keys", () -> {
            // a list shows which line is selected only to whoever uses keys, also in a window that opens then
            ListView[] l = { null }; android.app.Dialog[] d = { null };
            in.setInTouchMode(false);
            ui(s, () -> { d[0] = new android.app.Dialog(s); l[0] = new ListView(s); l[0].setAdapter(new ArrayAdapter<>(s, android.R.layout.simple_list_item_1, new String[] { "one", "two", "three" })); d[0].setContentView(l[0]); d[0].show(); });
            until(() -> l[0].hasWindowFocus() && l[0].getSelectedItemPosition() == 0, "the first line"); eq(l[0].isInTouchMode(), false);
            in.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN); until(() -> l[0].getSelectedItemPosition() == 1, "the second line");
            int[] at = new int[2]; l[0].getLocationOnScreen(at); long t = SystemClock.uptimeMillis(); finger(in, 0, at[0] + 5, at[1] + 5, t); finger(in, 1, at[0] + 5, at[1] + 5, t);
            until(() -> l[0].isInTouchMode() && l[0].getSelectedItemPosition() == -1, "a finger"); ui(s, () -> d[0].dismiss()); until(s::hasWindowFocus, "the page again");
        });
        s.test("nothing is dragged without a finger", () -> {
            View[] v = new View[1]; android.app.Dialog[] g = new android.app.Dialog[1]; ArrayList<String> got = new ArrayList<>(); boolean[] did = new boolean[1];
            s.runOnUiThread(() -> { v[0] = new View(s); v[0].setOnTouchListener((w, e) -> { if (e.getAction() != 2) got.add("" + e.getAction()); return true; }); g[0] = new android.app.Dialog(s); g[0].setContentView(v[0], new android.view.ViewGroup.LayoutParams(200, 200)); g[0].show(); });
            until(() -> v[0] != null && v[0].hasWindowFocus() && v[0].isLaidOut(), "the window"); int[] at = new int[2];
            s.runOnUiThread(() -> { v[0].getLocationOnScreen(at); did[0] = v[0].startDragAndDrop(ClipData.newPlainText("name", "content"), new View.DragShadowBuilder(v[0]), null, 0); got.add("drag"); }); until(() -> got.size() > 0, "an answer"); eq(did[0], false);
            // and the next touch is one from its beginning to its end
            long t = SystemClock.uptimeMillis(); finger(in, 0, at[0] + 50, at[1] + 50, t); finger(in, 1, at[0] + 50, at[1] + 50, t);
            until(() -> got.contains("1"), "the end of the touch"); eq(got.toString(), "[drag, 0, 1]"); s.runOnUiThread(() -> g[0].dismiss());
        });
        s.test("dragged and dropped", () -> {
            List<String> got = Collections.synchronizedList(new ArrayList<>()); View[] v = new View[2];
            ui(s, () -> {
                FrameLayout f = new FrameLayout(s); for (int i = 0; i < 2; i++) { v[i] = new View(s); v[i].setBackgroundColor(0xff00a000); f.addView(v[i], new FrameLayout.LayoutParams(100, 100, Gravity.TOP | (i == 0 ? Gravity.LEFT : Gravity.RIGHT))); }
                v[0].setOnTouchListener((w, e) -> { if (e.getAction() != 2) got.add("touch " + e.getAction()); if (e.getAction() == 0) eq(w.startDragAndDrop(ClipData.newPlainText("name", "content"), new View.DragShadowBuilder(w), "me", 0), true); return true; });
                v[1].setOnDragListener((w, e) -> { int a = e.getAction(); if (a != DragEvent.ACTION_DRAG_LOCATION) got.add(a + " " + e.getLocalState() + (a == DragEvent.ACTION_DRAG_STARTED ? " " + e.getClipDescription().getLabel() : a == DragEvent.ACTION_DROP ? " " + e.getClipData().getItemAt(0).getText() + " " + (int) e.getX() : a == DragEvent.ACTION_DRAG_ENDED ? " " + e.getResult() : "")); return true; });
                s.addContentView(f, new ViewGroup.LayoutParams(-1, -1)); f.setTag("drag");
            });
            until(() -> v[1].getWidth() == 100, "a layout"); int[] a = new int[2], b = new int[2]; v[0].getLocationOnScreen(a); v[1].getLocationOnScreen(b);
            long t = SystemClock.uptimeMillis(); finger(in, 0, a[0] + 50, a[1] + 50, t); until(() -> got.contains("1 me name"), "the start"); finger(in, 2, a[0] + 200, a[1] + 60, t); finger(in, 2, b[0] + 30, b[1] + 40, t); finger(in, 1, b[0] + 30, b[1] + 40, t);
            until(() -> got.contains("4 me true"), "the end"); eq(got.toString(), "[touch 0, 1 me name, touch 3, 5 me, 3 me content 30, 4 me true]".replace("1 me name, touch 3", got.indexOf("touch 3") < got.indexOf("1 me name") ? "touch 3, 1 me name" : "1 me name, touch 3"));
            ui(s, () -> { ViewGroup p = (ViewGroup) v[0].getParent(); ((ViewGroup) p.getParent()).removeView(p); });
        });
        s.test("the pointer for one alone", () -> {
            View w = new View(s); float[] got = new float[2]; boolean[] has = { false };
            ui(s, () -> { s.addContentView(w, new ViewGroup.LayoutParams(9, 9)); w.setFocusableInTouchMode(true); w.requestFocus(); w.setOnCapturedPointerListener((x, e) -> { got[0] += e.getX(); got[1] += e.getY(); return true; }); w.requestPointerCapture(); }); until(w::hasPointerCapture, "captured");
            MotionEvent e = MotionEvent.obtain(1, SystemClock.uptimeMillis(), MotionEvent.ACTION_MOVE, 3, -4, 0); e.setSource(InputDevice.SOURCE_MOUSE_RELATIVE); in.sendTrackballEventSync(e); until(() -> got[0] == 3 && got[1] == -4, "how far it went");
            ui(s, () -> { w.releasePointerCapture(); w.setOnCapturedPointerListener(null); }); until(() -> !w.hasPointerCapture(), "free"); ui(s, () -> ((ViewGroup) w.getParent()).removeView(w));
        });
        s.test("a picture goes to the next screen", () -> {
            s.startActivity(new Intent(s, Here.class)); until(() -> now != null && now.hasWindowFocus(), "the first screen"); Here a = (Here) now;
            ui(s, () -> a.startActivity(new Intent(a, There.class), android.app.ActivityOptions.makeSceneTransitionAnimation(a, a.v, "box").toBundle())); until(() -> seen.contains("there") && seen.contains("in"), "there"); eq(seen.indexOf("begins") >= 0 && seen.indexOf("begins") < seen.indexOf("there"), true); android.app.Activity b = now;
            until(() -> seen.contains("stop"), "the first one rests"); ui(s, () -> { b.setResult(7); b.finishAfterTransition(); }); until(() -> seen.contains("again 7") && a.hasWindowFocus() && b.isDestroyed(), "back"); eq(a.v.getVisibility() + " " + a.v.getAlpha(), "0 1.0"); ui(s, a::finish); until(s::hasWindowFocus, "the page again");
        });
        s.test("above a view", () -> {
            Bitmap b = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
            ui(s, () -> { FrameLayout f = new FrameLayout(s); f.setBackgroundColor(-1); f.layout(0, 0, 20, 20); ColorDrawable c = new ColorDrawable(0xffff0000); c.setBounds(5, 5, 10, 10); f.getOverlay().add(c); f.draw(new Canvas(b)); });
            // filled, with a line around it that has no width: exactly as large as it says
            Bitmap q = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(q); Paint p = new Paint(); p.setStyle(Paint.Style.FILL_AND_STROKE); p.setColor(-1); c.drawRect(0, 0, 20, 20, p); p.setColor(0xffff0000); c.drawRect(5, 5, 10, 10, p); eq(q.sameAs(b), true);
        });
        s.test("toasts, one after the other", () -> {
            List<String> got = Collections.synchronizedList(new ArrayList<>()); Toast[] t = new Toast[2];
            ui(s, () -> { for (int i = 0; i < 2; i++) { int n = i; t[i] = Toast.makeText(s, "bread " + i, Toast.LENGTH_SHORT); t[i].addCallback(new Toast.Callback() { public void onToastShown() { got.add("+" + n); } public void onToastHidden() { got.add("-" + n); } }); t[i].show(); } });
            until(() -> got.size() == 1, "the first"); ui(s, () -> t[0].cancel()); until(() -> got.size() == 3, "the second"); ui(s, () -> t[1].cancel()); until(() -> got.size() == 4, "nothing"); eq(got.toString(), "[+0, -0, +1, -1]");
        });
        s.test("what is copied stays", () -> {
            android.content.ClipboardManager m = s.getSystemService(android.content.ClipboardManager.class); SpannableStringBuilder x = new SpannableStringBuilder("thick"); x.setSpan(new android.text.style.StyleSpan(Typeface.BOLD), 0, 5, 0); m.setPrimaryClip(ClipData.newPlainText("", x)); x.clear();
            CharSequence y = m.getPrimaryClip().getItemAt(0).getText(); eq(y.toString() + " " + ((Spanned) y).getSpans(0, 5, android.text.style.StyleSpan.class).length, "thick 1");
        });
    }
}
