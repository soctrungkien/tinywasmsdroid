package id.tinydroid.suite;

import android.database.*;
import android.database.sqlite.*;
import android.os.*;
import android.system.*;
import java.io.*;
import static id.tinydroid.suite.Suite.eq;

/** Details of files, SQLite and system calls that are easy to get wrong. */
final class Read {
    static native int calls(String dir); static native String variable(String name, String value);
    static String said(java.lang.Process p) throws Exception { p.getOutputStream().close(); return new String(Suite.all(p.getInputStream())); }
    static void all(Suite s) {
        s.test("read: conditions without an end", () -> {
            // apps put one together of as many parts as they have rows; from a thousand on SQLite says no on a phone
            try (SQLiteDatabase d = SQLiteDatabase.create(null)) {
                d.execSQL("CREATE TABLE t(a)"); d.execSQL("INSERT INTO t VALUES(7)");
                for (int n : new int[] { 900, 60000 }) {
                    StringBuilder q = new StringBuilder("SELECT count(*) FROM t WHERE a=-1"); for (int i = 0; i < n; i++) q.append(" OR a=").append(i);
                    try { eq(DatabaseUtils.longForQuery(d, q.toString(), null), 1L); eq(n, 900); } catch (SQLiteException e) { eq(n, 60000); eq(e.getMessage().startsWith("Expression tree is too large (maximum depth 1000)"), true); }
                }
            }
        });
        s.test("read: how much there is of a file that an app makes", () -> {
            HandlerThread t = new HandlerThread("made"); t.start(); byte[] all = new byte[5000]; for (int i = 0; i < all.length; i++) all[i] = (byte) i;
            ParcelFileDescriptor p = s.getSystemService(android.os.storage.StorageManager.class).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                public long onGetSize() { return all.length; } public void onRelease() { }
                public int onRead(long at, int n, byte[] b) { int k = (int) Math.min(n, all.length - at); System.arraycopy(all, (int) at, b, 0, k); return k; }
            }, new Handler(t.getLooper()));
            // (many read into an array of this size)
            try (InputStream i = new ParcelFileDescriptor.AutoCloseInputStream(p)) { eq(i.available(), 5000); eq(i.read(new byte[1200]), 1200); eq(i.available(), 3800); eq(i.skip(3800), 3800L); eq(i.available(), 0); }
            t.quit();
        });
        // (before any other test has native code)
        s.test("read: variables of the process", () -> {
            Os.setenv("EARLY", "a=1", false); Os.setenv("EARLY", "2", false); eq(Os.getenv("EARLY"), "a=1"); Os.setenv("GONE", "1", true); Os.unsetenv("GONE"); eq(System.getenv("GONE"), null); System.loadLibrary("read");
            // what one side sets the other one finds
            eq(variable("EARLY", null), "a=1"); eq(variable("GONE", null), null); eq(variable("ANDROID_ROOT", null), "/system"); eq(variable("LD_LIBRARY_PATH", null), null);
            Os.setenv("EARLY", "2", false); eq(variable("EARLY", null), "a=1"); Os.setenv("EARLY", "2", true); eq(variable("EARLY", null), "2"); Os.setenv("EARLY", "", true); eq(variable("EARLY", null), "");
            eq(variable("LATE", "\u00e9 1"), "\u00e9 1"); eq(System.getenv("LATE"), "\u00e9 1"); eq(variable("EARLY", "3"), "3"); eq(Os.getenv("EARLY"), "3"); Os.setenv("NEXT", "4", true); eq(variable("LATE", ""), null); eq(System.getenv("LATE"), null); eq(variable("NEXT", null), "4");
            eq(java.util.Arrays.asList(Os.environ()).contains("EARLY=3"), true); eq(System.getenv().get("EARLY"), "3"); eq(System.getenv().get("PATH"), System.getenv("PATH"));
            for (String no : new String[] { "", "A=B" }) { try { Os.setenv(no, "1", true); eq(no, null); } catch (ErrnoException e) { eq(e.errno, OsConstants.EINVAL); } }
            // programs have them, too, and a list of its own is for one program alone
            eq(said(Runtime.getRuntime().exec(new String[] { "sh", "-c", "echo $EARLY $NEXT" })), "3 4\n"); ProcessBuilder b = new ProcessBuilder("sh", "-c", "echo $EARLY $NEXT $ONE $ANDROID_ROOT; ls -d /system"); b.environment().put("ONE", "1"); b.environment().remove("NEXT"); eq(said(b.start()), "3 1 /system\n/system\n"); eq(Os.getenv("ONE"), null);
            Os.unsetenv("EARLY"); Os.unsetenv("NEXT"); eq(variable("EARLY", null), null); eq(said(Runtime.getRuntime().exec(new String[] { "sh", "-c", "echo $EARLY$NEXT." })), ".\n");
        });
        s.test("read: signals to programs", () -> {
            // terminals know the number of their shell, others look for it here
            java.lang.reflect.Field f = Class.forName("java.lang.UNIXProcess").getDeclaredField("pid"); f.setAccessible(true);
            for (int sig : new int[] { OsConstants.SIGKILL, OsConstants.SIGTERM }) for (boolean os : new boolean[] { true, false }) {
                java.lang.Process p = new ProcessBuilder("sleep", "100").start(); int pid = f.getInt(p); Os.kill(pid, 0); eq(p.isAlive(), true);
                if (os) Os.kill(pid, sig); else android.os.Process.sendSignal(pid, sig); eq(p.waitFor(), 128 + sig);
            }
            Os.kill(Os.getpid(), 0); try { Os.kill(3999, 0); eq(1, 2); } catch (ErrnoException e) { eq(e.errno, OsConstants.ESRCH); }
        });
        s.test("read: calls of the system", () -> { System.loadLibrary("read"); eq(calls(s.getCacheDir().getPath()), 0); });
    }
}
