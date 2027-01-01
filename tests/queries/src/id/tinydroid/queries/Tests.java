package id.tinydroid.queries;

import android.app.Instrumentation;
import android.content.pm.*;
import android.os.Bundle;

/** Tests of another app: while they run in it, it sees where they come from. */
public class Tests extends Instrumentation {
    @Override public void onCreate(Bundle b) { start(); }
    @Override public void onStart() {
        PackageManager m = getTargetContext().getPackageManager();
        String me = getContext().getPackageName();
        boolean listed = false;
        for (PackageInfo i : m.getInstalledPackages(0)) listed |= i.packageName.equals(me);
        Bundle b = new Bundle();
        b.putString("seen", listed + " " + (m.checkSignatures(me, getTargetContext().getPackageName()) != PackageManager.SIGNATURE_UNKNOWN_PACKAGE));
        finish(0, b);
    }
}
