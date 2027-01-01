package id.tinydroid.suite;

import android.view.*;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.CountDownLatch;

/** What is on the screen, and a finger. */
final class Touch {
    static View find(View v, String t) {
        if (v.getVisibility() != View.VISIBLE) return null;
        if (v instanceof TextView && ((TextView) v).getText().toString().equals(t)) return v;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) { View x = find(((ViewGroup) v).getChildAt(i), t); if (x != null) return x; }
        return null;
    }
    static String see(View v) { if (v instanceof TextView) return ((TextView) v).getText() + " | "; String s = ""; if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) s += see(((ViewGroup) v).getChildAt(i)); return s; }
    @SuppressWarnings("unchecked") static List<View> windows() { try { Class<?> c = Class.forName("android.view.WindowManagerGlobal"); Field f = c.getDeclaredField("mViews"); f.setAccessible(true); return new ArrayList<>((List<View>) f.get(c.getMethod("getInstance").invoke(null))); } catch (ReflectiveOperationException e) { throw new AssertionError(e); } }
    /** Waits for a view with this text that has a place on the screen, in the window in front, where a finger gets, and touches it. */
    static void tap(Suite s, String t) throws Exception {
        String[] last = { "" };
        for (long end = System.nanoTime() + 15000000000L; System.nanoTime() < end; Thread.sleep(40)) {
            boolean[] hit = { false }; CountDownLatch l = new CountDownLatch(1);
            s.runOnUiThread(() -> { List<View> w = windows(); last[0] = ""; for (int i = w.size() - 1; i >= 0 && !hit[0]; i--) { if (i > 0) last[0] += see(w.get(i)); View x = w.get(i).hasWindowFocus() ? find(w.get(i), t) : null; while (x != null && !x.isClickable()) x = x.getParent() instanceof View ? (View) x.getParent() : null; if (x != null && x.isLaidOut()) hit[0] = x.performClick(); } l.countDown(); });
            l.await(); if (hit[0]) return;
        }
        throw new AssertionError("no \"" + t + "\" on the screen: " + last[0]);
    }
}
