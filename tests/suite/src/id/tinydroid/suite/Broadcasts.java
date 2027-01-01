package id.tinydroid.suite;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.*;
import android.system.Os;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static id.tinydroid.suite.Suite.eq;

/** What goes from one to the other: broadcasts that go round, files that a looper listens to, who takes an intent, the numbers of threads. */
final class Broadcasts {
    static class Ear extends BroadcastReceiver {
        final String me; final List<String> got; final boolean stop;
        Ear(String me, List<String> got, boolean stop) { this.me = me; this.got = got; this.stop = stop; }
        public void onReceive(Context c, Intent i) { got.add(me + getResultCode() + getResultData()); setResult(getResultCode() + 1, getResultData() + me, null); if (stop) abortBroadcast(); }
    }
    static void all(Suite s) {
        s.test("one after the other", () -> {
            List<String> got = Collections.synchronizedList(new ArrayList<>()); BroadcastReceiver[] r = { new Ear("a", got, false), new Ear("b", got, false), new Ear("c", got, true), new Ear("d", got, false) }; int[] p = { 5, 9, 1, -3 };
            for (int i = 0; i < 4; i++) { IntentFilter f = new IntentFilter("id.tinydroid.suite.TURN"); f.setPriority(p[i]); s.registerReceiver(r[i], f); }
            CountDownLatch l = new CountDownLatch(1); s.sendOrderedBroadcast(new Intent("id.tinydroid.suite.TURN"), null, new BroadcastReceiver() { public void onReceive(Context c, Intent i) { got.add("end" + getResultCode() + getResultData()); l.countDown(); } }, null, 7, "", null);
            eq(l.await(5, TimeUnit.SECONDS), true); eq(got.toString(), "[b7, a8b, c9ba, end10bac]"); for (BroadcastReceiver x : r) s.unregisterReceiver(x);
            // for those who have a permission that nobody has
            int[] n = { 0 }; BroadcastReceiver x = new BroadcastReceiver() { public void onReceive(Context c, Intent i) { n[0]++; } }; s.registerReceiver(x, new IntentFilter("id.tinydroid.suite.SECRET")); s.sendBroadcast(new Intent("id.tinydroid.suite.SECRET"), "id.other.PERMISSION"); s.sendBroadcast(new Intent("id.tinydroid.suite.SECRET")); Fingers.until(() -> n[0] > 0, "the other one"); Thread.sleep(50); eq(n[0], 1); s.unregisterReceiver(x);
        });
        s.test("files that a looper hears", () -> {
            HandlerThread t = new HandlerThread("hearing"); t.start(); ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe(); ByteArrayOutputStream o = new ByteArrayOutputStream(); CountDownLatch end = new CountDownLatch(1);
            t.getLooper().getQueue().addOnFileDescriptorEventListener(p[0].getFileDescriptor(), MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT, (f, e) -> {
                try { byte[] b = new byte[5]; int n = (e & 1) != 0 ? Os.read(f, b, 0, 5) : 0; if (n > 0) { o.write(b, 0, n); return 1; } } catch (Exception x) { } end.countDown(); return 0; });
            Os.write(p[1].getFileDescriptor(), "halo ".getBytes(), 0, 5); Thread.sleep(30); Os.write(p[1].getFileDescriptor(), "hearing".getBytes(), 0, 7); Fingers.until(() -> o.size() == 12, "all of it"); p[1].close(); eq(end.await(5, TimeUnit.SECONDS), true); eq(o.toString(), "halo hearing"); p[0].close();
            // whoever gives a file away hears when it is closed: documents that go to a server then
            File f = new File(s.getCacheDir(), "close"); CountDownLatch c = new CountDownLatch(1); IOException[] why = { new IOException("nothing") };
            ParcelFileDescriptor w = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_WRITE | ParcelFileDescriptor.MODE_CREATE, new Handler(t.getLooper()), x -> { why[0] = x; c.countDown(); }); w.close(); eq(c.await(5, TimeUnit.SECONDS), true); eq(why[0], null); t.quit();
        });
        s.test("a file that is closed while a looper hears it", () -> {
            HandlerThread t = new HandlerThread("deaf"); t.start(); ParcelFileDescriptor[] p = ParcelFileDescriptor.createPipe(); int[] n = { 0 };
            t.getLooper().getQueue().addOnFileDescriptorEventListener(p[0].getFileDescriptor(), MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT, (f, e) -> { n[0]++; return 1; });
            Thread.sleep(30); eq(n[0], 0); int k = p[0].getFd(); p[0].close(); Thread.sleep(100); eq(n[0], 0);
            // nor does it hear of the next one that gets the number
            ParcelFileDescriptor[] q = ParcelFileDescriptor.createPipe(); eq(q[0].getFd() == k || q[1].getFd() == k, true); Os.write(q[1].getFileDescriptor(), "x".getBytes(), 0, 1); Thread.sleep(100); eq(n[0], 0);
            // but a second name for it keeps it
            ParcelFileDescriptor d = q[0].dup(); CountDownLatch c = new CountDownLatch(1); t.getLooper().getQueue().addOnFileDescriptorEventListener(d.getFileDescriptor(), MessageQueue.OnFileDescriptorEventListener.EVENT_INPUT, (f, e) -> { c.countDown(); return 0; }); q[0].close(); eq(c.await(5, TimeUnit.SECONDS), true);
            d.close(); q[1].close(); p[1].close(); t.quit();
        });
        s.test("who takes it", () -> {
            PackageManager m = s.getPackageManager(); Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "content");
            eq(send.resolveActivity(m) != null, true); eq(Intent.createChooser(send, "Bagikan").resolveActivity(m) != null, true); eq(new Intent().resolveActivity(m), null); eq(new Intent("id.not.THERE").resolveActivity(m), null);
            PermissionInfo p = m.getPermissionInfo("android.permission.CAMERA", 0); eq(p.group + " " + (p.protectionLevel & 15), "android.permission-group.CAMERA 1"); eq(p.loadLabel(m).toString().contains("permission"), false); m.getPermissionGroupInfo("android.permission-group.CAMERA", 0);
            try { m.getPermissionGroupInfo("id.not.THERE", 0); throw new AssertionError("a group"); } catch (PackageManager.NameNotFoundException e) { }
        });
        // files that are shared travel to the other app as text, and that may be empty
        s.test("something shared without a file", () -> {
            java.lang.reflect.Method m = Class.forName("tinydroid.Share").getDeclaredMethod("arrived", Intent.class); m.setAccessible(true);
            for (String none : new String[] { "", "\n\n" }) {
                Intent i = (Intent) m.invoke(null, new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "words").putExtra("tinydroid.streams", none));
                eq(i.getStringExtra(Intent.EXTRA_TEXT) + " " + i.hasExtra(Intent.EXTRA_STREAM) + " " + i.hasExtra("tinydroid.streams"), "words false false");
            }
        });
        s.test("signed the old way", () -> {
            // an APK that has only the signature of Android before 7: app stores and updaters look who made it
            File f = new File(s.getCacheDir(), "old.apk"); byte[] b; try (InputStream i = s.getResources().openRawResource(R.raw.signed_v1)) { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] t = new byte[4096]; for (int n; (n = i.read(t)) > 0;) o.write(t, 0, n); b = o.toByteArray(); }
            try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); } PackageInfo p = s.getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES); eq(p.packageName + p.versionCode, "id.tinydroid.old7"); eq(p.signatures.length, 1);
            java.security.cert.X509Certificate c = (java.security.cert.X509Certificate) java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(p.signatures[0].toByteArray())); eq(c.getSubjectDN().getName(), "CN=Tinydroid Old Test");
            // somebody changed the manifest of the app afterwards (the version, a number in it)
            byte[] v = "seven".getBytes("UTF-16LE"); int at = -1; for (int i = 0; i < b.length - 10 && at < 0; i++) { int k = 0; while (k < 10 && b[i + k] == v[k]) k++; if (k == 10) at = i; } if (at < 0) { v = "seven".getBytes(); for (int i = 0; i < b.length - 5 && at < 0; i++) { int k = 0; while (k < 5 && b[i + k] == v[k]) k++; if (k == 5) at = i; } }
            eq(at > 0, true); b[at] = 't'; try (FileOutputStream o = new FileOutputStream(f)) { o.write(b); } p = s.getPackageManager().getPackageArchiveInfo(f.getPath(), PackageManager.GET_SIGNATURES); eq(p == null || p.signatures == null, true); f.delete();
        });
        s.test("a file that an app makes", () -> {
            HandlerThread t = new HandlerThread("make"); t.start(); byte[] in = new byte[300000]; new Random(5).nextBytes(in); byte[] all = in.clone(); int[] n = new int[3]; boolean[] bad = { false };
            ProxyFileDescriptorCallback c = new ProxyFileDescriptorCallback() {
                public long onGetSize() { return all.length; }
                public int onRead(long at, int k, byte[] b) throws android.system.ErrnoException { n[0]++; if (bad[0]) throw new android.system.ErrnoException("onRead", android.system.OsConstants.EIO); int r = (int) Math.min(k, all.length - at); System.arraycopy(all, (int) at, b, 0, r); return r; }
                public int onWrite(long at, int k, byte[] b) { System.arraycopy(b, 0, all, (int) at, k); return k; }
                public void onFsync() { n[1]++; }
                public void onRelease() { n[2]++; }
            };
            ParcelFileDescriptor p = s.getSystemService(android.os.storage.StorageManager.class).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_WRITE, c, new Handler(t.getLooper()));
            eq(p.getStatSize(), 300000L); byte[] b = new byte[400000]; eq(Os.read(p.getFileDescriptor(), b, 0, b.length), 300000); eq(Arrays.equals(Arrays.copyOf(b, 300000), in), true); eq(n[0], 3); eq(Os.read(p.getFileDescriptor(), b, 0, 9), 0); eq(Os.pread(p.getFileDescriptor(), b, 0, 9, 299995), 5); eq(b[4], in[299999]);
            Os.pwrite(p.getFileDescriptor(), "halo".getBytes(), 0, 4, 1000); eq(new String(all, 1000, 4), "halo"); p.getFileDescriptor().sync(); eq(n[1], 1); { System.loadLibrary("native"); Os.lseek(p.getFileDescriptor(), 0, 0); int h = 0; for (byte x : all) h = h * 31 + (x & 255); eq(Native.read(p.getFd()), h + (all[7] & 255)); } bad[0] = true; try { Os.pread(p.getFileDescriptor(), b, 0, 9, 0); throw new AssertionError("read"); } catch (android.system.ErrnoException e) { eq(e.errno, android.system.OsConstants.EIO); }
            eq(n[2], 0); p.close(); Fingers.until(() -> n[2] == 1, "the end"); t.quit();
        });
        s.test("a file that an app makes, by those who read in pieces", () -> {
            HandlerThread t = new HandlerThread("make"); t.start(); byte[] in = new byte[300000]; new Random(6).nextBytes(in); byte[] all = in.clone(); int[] n = new int[2]; CountDownLatch late = new CountDownLatch(1), here = new CountDownLatch(1); boolean[] slow = { false };
            ProxyFileDescriptorCallback c = new ProxyFileDescriptorCallback() {
                public long onGetSize() { return all.length; }
                public int onRead(long at, int k, byte[] b) { if (slow[0] && at >= 100000) { here.countDown(); try { late.await(); } catch (InterruptedException e) { } } int r = (int) Math.min(k, all.length - at); System.arraycopy(all, (int) at, b, 0, r); return r; }
                public int onWrite(long at, int k, byte[] b) { n[0]++; n[1] += k; System.arraycopy(b, 0, all, (int) at, k); return k; }
                public void onRelease() { }
            };
            ParcelFileDescriptor p = s.getSystemService(android.os.storage.StorageManager.class).openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_WRITE, c, new Handler(t.getLooper())); FileDescriptor f = p.getFileDescriptor();
            // several buffers at once: all of them, and each byte once
            java.nio.channels.FileChannel r = new FileInputStream(f).getChannel(); java.nio.ByteBuffer[] b = { java.nio.ByteBuffer.allocate(100), java.nio.ByteBuffer.allocate(0), java.nio.ByteBuffer.allocateDirect(5000), java.nio.ByteBuffer.allocate(200000) }; eq(r.read(b), 205100L); eq(r.position(), 205100L);
            int at = 0; for (java.nio.ByteBuffer x : b) { x.flip(); while (x.hasRemaining()) if (x.get() != in[at++]) throw new AssertionError("byte " + (at - 1)); } eq(at, 205100);
            byte[] u = new byte[7], v = new byte[90]; Os.lseek(f, 40, android.system.OsConstants.SEEK_SET); eq(Os.readv(f, new Object[] { u, v }, new int[] { 0, 0 }, new int[] { 7, 90 }), 97); eq(Arrays.equals(u, Arrays.copyOfRange(in, 40, 47)) && Arrays.equals(v, Arrays.copyOfRange(in, 47, 137)), true);
            java.nio.channels.FileChannel w = new FileOutputStream(f).getChannel(); w.position(10); byte[] g = new byte[140000]; new Random(7).nextBytes(g); eq(w.write(new java.nio.ByteBuffer[] { java.nio.ByteBuffer.wrap("this".getBytes()), java.nio.ByteBuffer.wrap("one".getBytes()), java.nio.ByteBuffer.wrap(g) }), 140007L);
            eq(new String(all, 10, 7), "thisone"); eq(Arrays.equals(Arrays.copyOfRange(all, 17, 140017), g), true); eq(all[140017], in[140017]); eq(n[1], 140007); eq(w.position(), 140017L);
            // somebody's file is closed while he waits; what he asks after that is another question, also at the same place
            slow[0] = true; Throwable[] e = new Throwable[1]; Object[] got = new Object[2]; ParcelFileDescriptor d = p.dup();
            Thread x = new Thread(() -> { try { try { Os.pread(d.getFileDescriptor(), new byte[250000], 0, 250000, 0); } catch (android.system.ErrnoException o) { } byte[] o = new byte[10]; got[0] = Os.pread(f, o, 0, 10, 0); got[1] = o; } catch (Throwable o) { e[0] = o; } });
            x.start(); eq(here.await(5, TimeUnit.SECONDS), true); d.close(); Thread.sleep(50); slow[0] = false; all[3] = 77; late.countDown(); x.join(5000); eq(e[0], null); eq(got[0], 10); eq(Arrays.toString((byte[]) got[1]), Arrays.toString(Arrays.copyOf(all, 10)));
            // nobody is there any more who could answer
            t.quit(); t.join(); try { Os.pread(f, u, 0, 7, 0); throw new AssertionError("read"); } catch (android.system.ErrnoException o) { eq(o.errno, android.system.OsConstants.EBADF); } p.close();
        });
        s.test("pictures and sound from a file that an app makes", () -> {
            HandlerThread t = new HandlerThread("make"); t.start(); android.os.storage.StorageManager g = s.getSystemService(android.os.storage.StorageManager.class); byte[][] all = { null }; int[] n = new int[2];
            java.util.concurrent.Callable<ParcelFileDescriptor> open = () -> g.openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, new ProxyFileDescriptorCallback() {
                final byte[] of = all[0]; public long onGetSize() { return of.length; } public void onRelease() { n[1]++; }
                public int onRead(long at, int k, byte[] b) { n[0]++; int r = (int) Math.min(k, of.length - at); System.arraycopy(of, (int) at, b, 0, r); return r; }
            }, new Handler(t.getLooper()));
            // a map of a part in the middle: from Java in two ways
            all[0] = new byte[500_000]; new Random(9).nextBytes(all[0]); try (ParcelFileDescriptor p = open.call()) {
                long a = Os.mmap(0, 300_000, android.system.OsConstants.PROT_READ, android.system.OsConstants.MAP_SHARED, p.getFileDescriptor(), 8192); Os.munmap(a, 300_000); try { Os.mmap(0, 4096, android.system.OsConstants.PROT_READ | android.system.OsConstants.PROT_WRITE, android.system.OsConstants.MAP_SHARED, p.getFileDescriptor(), 0); throw new AssertionError("map"); } catch (android.system.ErrnoException e) { }
                try (FileInputStream i = new FileInputStream(p.getFileDescriptor())) { java.nio.MappedByteBuffer m = i.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 5000, 400_000); byte[] b = new byte[400_000]; m.get(b); eq(Arrays.equals(b, Arrays.copyOfRange(all[0], 5000, 405_000)), true); }
                System.loadLibrary("native"); int h = 0; for (int i = 8192; i < 8192 + 200_000; i++) h = h * 31 + (all[0][i] & 255); eq(Native.map(p.getFd(), 8192, 200_000), h);
            }
            // sent on to a file by the system
            File f = new File(s.getCacheDir(), "copy"); try (ParcelFileDescriptor p = open.call(); FileOutputStream o = new FileOutputStream(f)) { android.system.Int64Ref at = new android.system.Int64Ref(0); long k; while ((k = Os.sendfile(o.getFD(), p.getFileDescriptor(), at, 1 << 20)) > 0) { } eq(at.value, 500_000L); } try (FileInputStream i = new FileInputStream(f)) { eq(Arrays.equals(Suite.all(i), all[0]), true); } f.delete();
            // pictures: how large, then all of it, with the place in the file as it was
            android.graphics.Bitmap k = android.graphics.Bitmap.createBitmap(300, 200, android.graphics.Bitmap.Config.ARGB_8888); int[] c = new int[60_000]; Random r = new Random(3); for (int i = 0; i < c.length; i++) c[i] = r.nextInt() | 0xff000000; k.setPixels(c, 0, 300, 0, 0, 300, 200); ByteArrayOutputStream o = new ByteArrayOutputStream(); k.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, o); all[0] = o.toByteArray(); eq(all[0].length > 150_000, true);
            try (ParcelFileDescriptor p = open.call()) { android.graphics.BitmapFactory.Options b = new android.graphics.BitmapFactory.Options(); b.inJustDecodeBounds = true; android.graphics.BitmapFactory.decodeFileDescriptor(p.getFileDescriptor(), null, b); eq(b.outWidth, 300); eq(Os.lseek(p.getFileDescriptor(), 0, android.system.OsConstants.SEEK_CUR), 0L); eq(android.graphics.BitmapFactory.decodeFileDescriptor(p.getFileDescriptor()).sameAs(k), true); android.graphics.BitmapRegionDecoder x = android.graphics.BitmapRegionDecoder.newInstance(p.getFileDescriptor(), false); eq(x.getHeight(), 200); x.recycle(); }
            // sound and video: played, and looked into
            try (InputStream i = s.getResources().openRawResource(R.raw.mp3_stereo)) { all[0] = Suite.all(i); }
            try (ParcelFileDescriptor p = open.call()) {
                android.media.MediaPlayer m = new android.media.MediaPlayer(); m.setDataSource(p.getFileDescriptor()); m.prepare(); eq(m.getDuration() > 200, true); m.start(); Fingers.until(() -> m.getCurrentPosition() > 50, "sound"); m.release();
                android.media.SoundPool q = new android.media.SoundPool.Builder().build(); LinkedBlockingQueue<Integer> l = new LinkedBlockingQueue<>(); q.setOnLoadCompleteListener((a, id, st) -> l.add(st)); eq(q.load(p.getFileDescriptor(), 0, all[0].length, 1) > 0, true); eq(l.poll(5, TimeUnit.SECONDS), 0); q.release();
            }
            try (InputStream i = s.getResources().openRawResource(R.raw.mp4_stereo)) { all[0] = Suite.all(i); } try (ParcelFileDescriptor p = open.call()) { android.media.MediaExtractor e = new android.media.MediaExtractor(); e.setDataSource(p.getFileDescriptor()); eq(e.getTrackCount(), 2); e.release(); android.media.MediaMetadataRetriever e2 = new android.media.MediaMetadataRetriever(); e2.setDataSource(p.getFileDescriptor()); eq(e2.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO), "yes"); e2.release(); }
            Fingers.until(() -> n[1] == 5, "all are let go"); t.quit();
        });
        s.test("open files through a socket", () -> {
            File f = new File(s.getCacheDir(), "deposit"); Suite.write(f, "halo world"); System.loadLibrary("native"); try (ParcelFileDescriptor p = ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)) { eq(Native.entrust(p.getFd()), 0x6f6c6168); }
            android.net.LocalServerSocket o = new android.net.LocalServerSocket("id.tinydroid.suite.keep"); android.net.LocalSocket c = new android.net.LocalSocket(); c.connect(new android.net.LocalSocketAddress("id.tinydroid.suite.keep")); android.net.LocalSocket d = o.accept(); eq(d.getAncillaryFileDescriptors(), null);
            try (FileInputStream i = new FileInputStream(f)) { c.setFileDescriptorsForSend(new FileDescriptor[] { i.getFD(), i.getFD() }); c.getOutputStream().write("this".getBytes()); c.getOutputStream().write("one".getBytes()); }
            // it is closed here, and still open there; it comes with the first bytes, once
            byte[] b = new byte[20]; int n = 0; while (n < 7) n += d.getInputStream().read(b, n, 20 - n); eq(new String(b, 0, 7), "thisone"); FileDescriptor[] l = d.getAncillaryFileDescriptors(); eq(l.length, 2); eq(d.getAncillaryFileDescriptors(), null); try (FileInputStream i = new FileInputStream(l[0])) { eq(new String(Suite.all(i)), "halo world"); } Os.close(l[1]); c.close(); d.close(); o.close(); f.delete();
        });
        s.test("a socket that waits so long", () -> {
            android.net.LocalServerSocket o = new android.net.LocalServerSocket("id.tinydroid.suite.old"); android.net.LocalSocket c = new android.net.LocalSocket(); c.connect(new android.net.LocalSocketAddress("id.tinydroid.suite.old")); android.net.LocalSocket d = o.accept(); eq(c.getReceiveBufferSize() > 4096, true); c.setSoTimeout(150); eq(c.getSoTimeout(), 150);
            long a = SystemClock.uptimeMillis(); try { c.getInputStream().read(); throw new AssertionError("read"); } catch (IOException e) { eq(e.getMessage(), "Try again"); } a = SystemClock.uptimeMillis() - a; eq(a >= 149 && a < 2000, true); d.getOutputStream().write(65); eq(c.getInputStream().read(), 65); c.close(); d.close(); o.close();
            // a number that Linux makes, and what is where
            try (BufferedReader r = new BufferedReader(new FileReader("/proc/sys/kernel/random/uuid"))) { eq(UUID.fromString(r.readLine()).version(), 4); } try (BufferedReader r = new BufferedReader(new FileReader("/proc/mounts"))) { boolean x = false; for (String l; (l = r.readLine()) != null;) x |= l.split(" ")[1].equals("/data"); eq(x, true); }
        });
        s.test("threads by number", () -> {
            int[] n = new int[2]; Fingers.ui(s, () -> { n[0] = android.os.Process.myTid(); }); eq(n[0], android.os.Process.myPid()); int me = android.os.Process.myTid(); eq(me != n[0], true);
            android.os.Process.setThreadPriority(me, 5); eq(android.os.Process.getThreadPriority(me), 5); android.os.Process.setThreadPriority(0); eq(android.os.Process.getThreadPriority(me), 0);
            long a = SystemClock.currentThreadTimeMillis(); Thread.sleep(80); eq(SystemClock.currentThreadTimeMillis() - a < 60, true);
        });
    }
}
