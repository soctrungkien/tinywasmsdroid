package id.tinydroid.suite;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.*;
import android.widget.*;

/** For keys that stand for fingers (tests/keys.sh): every touch of this page, with all fingers that are down, and every key that it gets, is in the log. Below there is a field for text. */
public class Touches extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout f = new FrameLayout(this);
        // (otherwise the field would have the focus from the start)
        f.setFocusableInTouchMode(true);
        f.setBackgroundColor(0xff2e7d32);
        // what is touched here is no reason why the field should not hear of another finger
        View v = new View(this); v.setClickable(true);
        f.addView(v);
        f.addView(new EditText(this), new FrameLayout.LayoutParams(-1, 100, Gravity.BOTTOM));
        setContentView(f);
        f.requestFocus();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        StringBuilder s = new StringBuilder("touches: " + MotionEvent.actionToString(e.getActionMasked()).substring(7).replace("(0)", "").toLowerCase() + " " + e.getPointerId(e.getActionIndex()) + ":");
        for (int i = 0; i < e.getPointerCount(); i++) s.append(" " + e.getPointerId(i) + "@" + Math.round(e.getRawX(i)) + "," + Math.round(e.getRawY(i)));
        Log.i("Touches", s + ".");
        super.dispatchTouchEvent(e);
        return true;
    }
    @Override public boolean dispatchKeyEvent(KeyEvent e) { Log.i("Touches", "touches: key " + e.getKeyCode() + " " + (e.getAction() == 0 ? "down" : "up") + "."); return super.dispatchKeyEvent(e); }
}
