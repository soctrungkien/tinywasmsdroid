package id.tinydroid.suite;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

/**
 * Starts itself again in the ways that apps have found for it, and says whether it is in a new process then:
 * am start -n id.tinydroid.suite/.Restart --es way own|phoenix|between, as tests/restart.sh does.
 */
public class Restart extends Activity {
    private static int seen;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        String how = getIntent().getStringExtra("way");
        Log.i("Restart", (how == null ? "back" : how) + " " + seen++ + (b == null ? "" : " with state"));
        if (how == null) return;
        Intent again = new Intent(this, Restart.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        if (how.equals("own")) { startActivity(again); System.exit(0); }
        startActivity(new Intent(this, Phoenix.class).putExtra("way", how).putExtra("pid", Process.myPid()).putExtra("again", again));
    }

    /** Lives in another process, from where it starts the app again. */
    public static class Phoenix extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            boolean kill = getIntent().getStringExtra("way").equals("phoenix");
            if (kill) Process.killProcess(getIntent().getIntExtra("pid", -1));
            startActivity(getIntent().<Intent>getParcelableExtra("again"));
            finish();
            if (kill) Runtime.getRuntime().exit(0);
        }
        @Override protected void onDestroy() { super.onDestroy(); Process.killProcess(Process.myPid()); }
    }

    /** Keeps something that cannot be read again, beside other things: tests/away.sh. */
    public static class Leftover extends Activity {
        static class Broken implements android.os.Parcelable {
            @Override public int describeContents() { return 0; }
            @Override public void writeToParcel(android.os.Parcel p, int f) { p.writeInt(7); }
        }
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            if (b == null) { Log.i("Restart", "left: new"); return; }
            Bundle in = b.getBundle("in");
            java.util.Map<?, ?> m = (java.util.Map<?, ?>) in.getSerializable("map");
            Log.i("Restart", "left: " + b.getInt("n") + " " + b.containsKey("bad") + " " + in.getString("s") + " " + m.get("list") + " " + m.containsKey("bad") + " " + in.containsKey("row") + " " + ends(this));
        }
        @Override protected void onSaveInstanceState(Bundle b) {
            super.onSaveInstanceState(b);
            java.util.HashMap<String, Object> m = new java.util.HashMap<>();
            m.put("list", new java.util.ArrayList<>(java.util.Arrays.asList(1, "two"))); m.put("bad", new java.util.ArrayList<>(java.util.Arrays.asList(1, new Broken())));
            Bundle in = new Bundle();
            in.putString("s", "text"); in.putSerializable("map", m); in.putParcelableArray("row", new android.os.Parcelable[] { new Broken() });
            b.putInt("n", 5); b.putParcelable("bad", new Broken()); b.putBundle("in", in);
        }
    }

    /** One can see through the page above this one: both come back. */
    public static class Bottom extends Activity {
        @Override protected void onCreate(Bundle b) { super.onCreate(b); Log.i("Restart", "below: " + (b == null ? "new" : "again")); if (b == null) startActivity(new Intent(this, Top.class)); }
        @Override protected void onStop() { super.onStop(); Log.i("Restart", "below: stopped"); }
    }
    public static class Top extends Activity {
        @Override protected void onCreate(Bundle b) { super.onCreate(b); Log.i("Restart", "above: " + (b == null ? "new" : "again")); }
    }

    /** Opens a page in the browser of the computer, or is where that page sends us back to: tests/link.sh. */
    public static class Answer extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            String u = getIntent().getDataString();
            Log.i("Suite", (b == null ? "answer " : "still there ") + u);
            if (u == null && b == null) startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://example.test/signin?redirect_uri=id.tinydroid.suite:/back")));
        }
    }

    /** Has nothing to do here, says so, and goes */
    public static class Pamit extends Activity {
        @Override protected void onCreate(Bundle b) { super.onCreate(b); android.widget.Toast.makeText(this, "There is nothing to do here", android.widget.Toast.LENGTH_LONG).show(); finish(); }
    }
    /** Cannot live with what it has kept */
    public static class Fails extends Activity {
        @Override protected void onCreate(Bundle b) { super.onCreate(b); Log.i("Restart", "falls: " + (b == null ? "new" : "again") + " " + ends(this)); if (b != null) throw new IllegalStateException("nobody has set this"); }
    }

    /** Why the app ended the last times, the last one first: 13 the system ended it, 4 it fell */
    static String ends(Activity a) {
        StringBuilder s = new StringBuilder("ends");
        for (android.app.ApplicationExitInfo x : a.getSystemService(android.app.ActivityManager.class).getHistoricalProcessExitReasons(null, 0, 0)) s.append(' ').append(x.getReason()).append(Math.abs(System.currentTimeMillis() - x.getTimestamp()) < 60_000 ? "" : "?");
        return s.toString();
    }
}
