package id.tinydroid.suite;

import android.accounts.*;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.ContactsContract;
import android.webkit.CookieManager;
import java.io.*;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/**
 * Services of the system that wait in the middle of a change, and several threads that come in just then. tests/services.sh runs these on a new device where files take long to
 * open (TINYDROID_SLOW); there each of them fails if what it is about is taken away.
 */
class Crowd {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    interface One { void run(int k) throws Exception; }
    /** So many threads begin this at the same moment. One that does not come back is a mistake, too. (With a collection for each megabyte everything takes three times as long.) */
    static void many(int n, One r) throws Exception {
        CyclicBarrier b = new CyclicBarrier(n); AtomicReference<Throwable> x = new AtomicReference<>(); Thread[] t = new Thread[n];
        for (int i = 0; i < n; i++) { int k = i; t[i] = new Thread(() -> { try { b.await(5, TimeUnit.SECONDS); r.run(k); } catch (Throwable e) { x.compareAndSet(null, e); } }, "crowd " + i); t[i].setDaemon(true); t[i].start(); }
        long end = SystemClock.uptimeMillis() + 45000;
        for (Thread i : t) { i.join(Math.max(1, end - SystemClock.uptimeMillis())); if (i.isAlive()) { AssertionError e = new AssertionError(i.getName() + " waits for ever"); e.setStackTrace(i.getStackTrace()); throw e; } }
        if (x.get() != null) throw new AssertionError(x.get());
    }
    /** Something that a service keeps in its memory is forgotten, as after a start. */
    static Object service(String name) throws Exception { Object b = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, name); Field f = b.getClass().getDeclaredField("to"); f.setAccessible(true); return f.get(b); }
    static void forget(Object o, String field) throws Exception {
        for (Class<?> c = o.getClass(); c != null; c = c.getSuperclass()) try { Field f = c.getDeclaredField(field); f.setAccessible(true); if (f.getType() == boolean.class) f.setBoolean(o, false); else f.set(o, null); return; } catch (NoSuchFieldException e) { }
        throw new NoSuchFieldException(field);
    }
    static AtomicInteger born = new AtomicInteger(), told = new AtomicInteger();
    public static class Work extends Service {
        public Work() { }
        @Override public void onCreate() { born.incrementAndGet(); }
        @Override public int onStartCommand(Intent i, int f, int id) { told.incrementAndGet(); return START_NOT_STICKY; }
        @Override public IBinder onBind(Intent i) { return new Binder(); }
    }
    static final Set<Integer> pages = Collections.synchronizedSet(new TreeSet<>());
    public static class Page extends Activity { @Override protected void onCreate(Bundle b) { super.onCreate(b); pages.add(getIntent().getIntExtra("k", -1)); finish(); } }

    /** A second of silence */
    static byte[] sound() {
        java.nio.ByteBuffer w = java.nio.ByteBuffer.allocate(44 + 32000).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        return w.put("RIFF".getBytes()).putInt(36 + 32000).put("WAVEfmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16).put("data".getBytes()).putInt(32000).array();
    }
    static int players() { int n = 0; for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals("player")) n++; return n; }
    static void all(Suite s) {
        ContentResolver r = s.getContentResolver();
        // a lock that somebody holds who waits for the tables, and tables that somebody holds who waits for the lock; empty tables that are closed while somebody reads them
        if (s.checkSelfPermission(android.Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED) s.test("crowd: contacts are written while others ask for the first time", () -> {
            Uri raw = ContactsContract.RawContacts.CONTENT_URI, sync = raw.buildUpon().appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true").build();
            Uri[] u = { ContactsContract.Data.CONTENT_URI, ContactsContract.Contacts.CONTENT_URI, ContactsContract.Groups.CONTENT_URI, raw, ContactsContract.CommonDataKinds.Phone.CONTENT_URI, ContactsContract.CommonDataKinds.Email.CONTENT_URI };
            many(8, k -> {
                if (k < 2) for (int i = 0; i < 6; i++) {
                    ArrayList<ContentProviderOperation> l = new ArrayList<>();
                    for (int j = 0; j < 8; j++) {
                        l.add(ContentProviderOperation.newInsert(raw).withValue("account_type", "crowd").withValue("account_name", "crowd").build());
                        l.add(ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference("raw_contact_id", 2 * j).withValue("mimetype", ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE).withValue("data1", "Crowd " + k + i + j).build());
                    }
                    r.applyBatch(ContactsContract.AUTHORITY, l);
                } else for (int i = 0; i < 12; i++) try (Cursor c = r.query(u[(k + i) % u.length], null, null, null, null)) { while (c.moveToNext()) c.getString(0); }
            });
            eq(r.delete(sync, "account_type='crowd'", null), 96);
        });
        // a file is read, something is added, and it is written
        s.test("crowd: none of the documents that are kept gets lost", () -> {
            many(8, k -> r.takePersistableUriPermission(Uri.parse("content://id.tinydroid.suite.crowd/" + k), 1));
            int n = 0; for (UriPermission p : r.getPersistedUriPermissions()) if ("id.tinydroid.suite.crowd".equals(p.getUri().getAuthority())) n++;
            many(8, k -> r.releasePersistableUriPermission(Uri.parse("content://id.tinydroid.suite.crowd/" + k), 1));
            eq(n, 8); for (UriPermission p : r.getPersistedUriPermissions()) if ("id.tinydroid.suite.crowd".equals(p.getUri().getAuthority())) throw new AssertionError(p.toString());
        });
        // what comes from a file is there for the others before it has been read
        s.test("crowd: nobody sees a list that is still being read", () -> {
            CookieManager c = CookieManager.getInstance(); String[] got = new String[4];
            AudioManager a = s.getSystemService(AudioManager.class); int was = a.getStreamVolume(AudioManager.STREAM_MUSIC); int[] loud = new int[4]; Object audio = service("audio"), clip = service("clipboard");
            ClipboardManager m = s.getSystemService(ClipboardManager.class); boolean[] has = new boolean[4];
            for (int i = 0; i < 5; i++) {
                c.setCookie("https://crowd.test/", "a=" + i); c.flush(); forget(c, "all"); many(4, k -> got[k] = c.getCookie("https://crowd.test/")); for (String g : got) eq(g, "a=" + i);
                a.setStreamVolume(AudioManager.STREAM_MUSIC, 3 + i, 0); forget(audio, "now"); many(4, k -> { if (k == 0) a.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0); else loud[k] = a.getStreamVolume(AudioManager.STREAM_MUSIC); });
                eq(a.getStreamVolume(AudioManager.STREAM_MUSIC), 2 + i); for (int k = 1; k < 4; k++) eq(loud[k] == 2 + i || loud[k] == 3 + i, true);
                s.runOnUiThread(() -> { }); m.setPrimaryClip(ClipData.newPlainText("", "crowd " + i)); forget(clip, "d"); forget(clip, "known"); many(4, k -> has[k] = m.hasPrimaryClip()); for (boolean h : has) eq(h, true);
            }
            a.setStreamVolume(AudioManager.STREAM_MUSIC, was, 0); m.clearPrimaryClip(); c.setCookie("https://crowd.test/", "a=; max-age=0"); c.flush();
        });
        // a name that is not taken yet, and then a file
        s.test("crowd: two files with one name", () -> {
            File d = new File("/sdcard/Crowd"); Suite.wipe(d); String root = "primary:Crowd"; String[] got = new String[6];
            for (int k = 0; k < 6; k++) { new File(d, "" + k).mkdirs(); Suite.write(new File(d, k + "/a.txt"), "crowd " + k); }
            Uri tree = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", root);
            many(6, k -> { Uri u = android.provider.DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", root + "/" + k + "/a.txt"), p = k % 2 == 0 ? android.provider.DocumentsContract.copyDocument(r, u, tree) : android.provider.DocumentsContract.moveDocument(r, u, tree, tree);
                try (InputStream i = r.openInputStream(p)) { got[k] = new String(Suite.all(i)); } });
            for (int k = 0; k < 6; k++) eq(got[k], "crowd " + k); eq(d.list((x, n) -> n.startsWith("a")).length, 6); Suite.wipe(d);
        });
        // is it there? No: then make it
        s.test("crowd: a service is made once", () -> {
            Intent w = new Intent(s, Work.class);
            for (int i = 0; i < 20; i++) {
                born.set(0); told.set(0); many(6, k -> { for (int j = 0; j < 3; j++) s.startService(w); });
                long end = SystemClock.uptimeMillis() + 3000; while (told.get() < 18 && SystemClock.uptimeMillis() < end) Thread.sleep(2);
                eq(told.get(), 18); eq(born.get(), 1); eq(s.stopService(w), true);
            }
        });
        s.test("crowd: what may be sent once arrives once", () -> {
            AtomicInteger n = new AtomicInteger(); BroadcastReceiver b = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { n.incrementAndGet(); } }; s.registerReceiver(b, new IntentFilter("id.tinydroid.suite.CROWD"));
            Intent i = new Intent("id.tinydroid.suite.CROWD").setPackage(s.getPackageName()); PendingIntent[] p = new PendingIntent[6]; AtomicInteger sent = new AtomicInteger();
            for (int j = 0; j < 30; j++) { int c = j; many(6, k -> { p[k] = PendingIntent.getBroadcast(s, c, i, PendingIntent.FLAG_ONE_SHOT); }); for (PendingIntent q : p) eq(q, p[0]); many(6, k -> { try { p[k].send(); sent.incrementAndGet(); } catch (PendingIntent.CanceledException e) { } }); }
            CountDownLatch l = new CountDownLatch(1); new Handler(Looper.getMainLooper()).postDelayed(l::countDown, 50); l.await(); s.unregisterReceiver(b); eq(sent.get(), 30); eq(n.get(), 30);
        });
        s.test("crowd: activities that several threads start", () -> {
            pages.clear(); many(6, k -> { for (int i = 0; i < 3; i++) s.startActivity(new Intent(s, Page.class).putExtra("k", k * 3 + i), ActivityOptions.makeBasic().toBundle()); });
            long end = SystemClock.uptimeMillis() + 10000; while ((pages.size() < 18 || !s.hasWindowFocus()) && SystemClock.uptimeMillis() < end) Thread.sleep(5);
            eq(pages.size(), 18); eq(s.hasWindowFocus(), true);
        });
        // whoever starts something that nobody has looks who wanted that; this many categories take longer than one is alone in a service
        s.test("crowd: activities come and go while somebody looks for one", () -> {
            Intent none = new Intent("id.tinydroid.suite.NOBODY"); for (int i = 0; i < 4000; i++) none.addCategory("c" + i);
            Object atm = service("activity_task"); java.lang.reflect.Method start = null; for (java.lang.reflect.Method m : atm.getClass().getMethods()) if (m.getName().equals("startActivity") && m.getParameterCount() == 11) start = m; java.lang.reflect.Method go = start;
            pages.clear(); AtomicBoolean done = new AtomicBoolean(); AtomicInteger asked = new AtomicInteger();
            many(5, k -> {
                if (k == 0) { try { for (int i = 0; i < 40; i++) { s.startActivity(new Intent(s, Page.class).putExtra("k", i)); long end = SystemClock.uptimeMillis() + 2000; while (pages.size() <= i && SystemClock.uptimeMillis() < end) Thread.sleep(1); } } finally { done.set(true); } }
                else while (!done.get()) { eq(go.invoke(atm, null, s.getPackageName(), null, none, null, new Binder(), null, 1, 0, null, null), -91); asked.incrementAndGet(); }
            });
            long end = SystemClock.uptimeMillis() + 5000; while (!s.hasWindowFocus() && SystemClock.uptimeMillis() < end) Thread.sleep(5);
            eq(pages.size(), 40); eq(asked.get() > 0, true);
        });
        // whoever has just seen that a thread lives, and is about to wait for its end
        s.test("crowd: whoever waits for a thread hears when it ends", () -> {
            long most = 0; for (int i = 0; i < 1500; i++) { Thread t = new Thread(() -> { }); t.start(); for (int k = i % 40; k > 0; k--) born.get(); long at = SystemClock.uptimeMillis(); t.join(2000); most = Math.max(most, SystemClock.uptimeMillis() - at); if (most > 1000) break; }
            eq(most > 1000 ? most + " ms" : "soon", "soon");
        });
        // a player that is prepared again has one thread, not one more each time
        s.test("crowd: a player has one thread", () -> {
            File f = new File(s.getCacheDir(), "crowd.wav");
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(sound()); }
            android.media.MediaPlayer m = new android.media.MediaPlayer(); m.setVolume(0, 0); m.setDataSource(f.getPath()); int was = players();
            for (int i = 0; i < 5; i++) { m.prepare(); m.start(); Thread.sleep(20); m.stop(); }
            int n = players() - was; m.release(); f.delete(); eq(n, 1);
        });
        // something is released while another thread is still fetching what it is to open: it stays closed
        s.test("crowd: what is released does not come back", () -> {
            try (java.net.ServerSocket l = new java.net.ServerSocket(0, 2, java.net.InetAddress.getByName("127.0.0.1"))) {
                CountDownLatch[] asked = { new CountDownLatch(1), new CountDownLatch(1) }, free = { new CountDownLatch(1), new CountDownLatch(1) };
                Thread w = new Thread(() -> { try { for (int i = 0; i < 2; i++) try (java.net.Socket c = l.accept()) { c.getInputStream().read(new byte[2000]); asked[i].countDown(); free[i].await(); OutputStream o = c.getOutputStream(); byte[] b = sound(); o.write(("HTTP/1.1 200 OK\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes()); o.write(b); o.flush(); } } catch (Exception e) { } }); w.start();
                String u = "http://127.0.0.1:" + l.getLocalPort() + "/a.wav"; String[] got = new String[2];
                android.media.MediaExtractor e = new android.media.MediaExtractor(); android.media.MediaMetadataRetriever m = new android.media.MediaMetadataRetriever();
                many(2, k -> { if (k == 1) { asked[0].await(); e.release(); free[0].countDown(); return; } try { e.setDataSource(u, null); got[0] = "open"; } catch (IOException x) { got[0] = "closed"; } });
                many(2, k -> { if (k == 1) { asked[1].await(); m.release(); free[1].countDown(); return; } try { m.setDataSource(u, new HashMap<>()); got[1] = "open"; } catch (RuntimeException x) { got[1] = "closed"; } });
                eq(got[0], "closed"); eq(got[1], "closed");
            }
        });
        // somebody is interrupted while he waits for what is read on another thread
        s.test("crowd: an interrupted thread does not forget the accounts", () -> {
            AccountManager m = AccountManager.get(s); Account a = new Account("crowd", Logins.TYPE); m.addAccountExplicitly(a, "x", null); forget(service("account"), "all");
            boolean[] hit = { false }; many(1, k -> { Thread.currentThread().interrupt(); m.getAccountsByType(Logins.TYPE); hit[0] = Thread.interrupted(); });
            eq(hit[0], true); eq(Arrays.asList(m.getAccountsByType(Logins.TYPE)).contains(a), true); eq(m.removeAccountExplicitly(a), true);
        });
    }
}
