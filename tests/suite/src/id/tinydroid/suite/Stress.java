package id.tinydroid.suite;

import android.content.res.AssetFileDescriptor;
import android.graphics.*;
import android.media.*;
import android.os.*;
import android.system.*;
import android.util.Base64;
import android.view.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.Pattern;
import java.util.zip.*;
import static id.tinydroid.suite.Suite.eq;

/** What once ended the whole device or an app, though a phone goes on: things that apps do by mistake, or at an unlucky moment. */
final class Stress {
    interface Go { void run() throws Exception; }
    /** It throws exactly this */
    static void bad(Class<? extends Throwable> c, Go g) { try { g.run(); } catch (Throwable e) { if (e.getClass() != c) throw new AssertionError("want " + c, e); return; } throw new AssertionError("no " + c); }
    /** In the main thread, and wait for it */
    static void ui(Suite s, Go g) throws Exception { FutureTask<Void> f = new FutureTask<>(() -> { g.run(); return null; }); s.runOnUiThread(f); f.get(10, TimeUnit.SECONDS); }
    /** A full collection: System.gc() is only a small one, but big pictures ask for all of it */
    static void collect() throws Exception { for (int i = 0; i < 3; i++) { Bitmap.createBitmap(2600, 2600, Bitmap.Config.ARGB_8888); Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888); System.runFinalization(); Thread.sleep(50); } }
    static int threads(String name) { int n = 0; for (Thread t : Thread.getAllStackTraces().keySet()) if (t.getName().equals(name)) n++; return n; }
    /** Not longer than this */
    static void quick(long ms, Go g) throws Exception { long t = SystemClock.elapsedRealtime(); g.run(); t = SystemClock.elapsedRealtime() - t; if (t > ms) throw new AssertionError("took " + t + " ms"); }
    static byte[] join(Object... p) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); for (Object x : p) if (x instanceof Integer) o.write(ByteBuffer.allocate(4).putInt((Integer) x).array()); else if (x instanceof String) o.write(((String) x).getBytes(StandardCharsets.ISO_8859_1)); else o.write((byte[]) x); return o.toByteArray(); }
    static byte[] box(String n, Object... p) throws IOException { byte[] b = join(p); return join(b.length + 8, n, b); }
    static byte[] part(String n, byte[] b) throws IOException { CRC32 c = new CRC32(); c.update(join(n, b)); return join(b.length, n, b, (int) c.getValue()); }
    static byte[] png(int w, int h, int depth, int kind, int lace, byte[] d) throws IOException {
        ByteArrayOutputStream z = new ByteArrayOutputStream(); try (DeflaterOutputStream o = new DeflaterOutputStream(z)) { o.write(d); }
        return join("\u0089PNG\r\n\u001a\n", part("IHDR", join(w, h, new byte[] { (byte) depth, (byte) kind, 0, 0, (byte) lace })), part("PLTE", new byte[6]), part("IDAT", z.toByteArray()), part("IEND", new byte[0]));
    }
    static byte[] full(int n) { byte[] b = new byte[n]; Arrays.fill(b, (byte) 0x4f); for (int i = 0; i < n; i += 19) b[i] = 0; return b; }
    /** For the test of the heap */
    static class Thing { static Thing[] all; final int number; final String name; Thing(int n) { number = n; name = "thing " + n; } }
    static class Child extends Thing { Child(int n) { super(n); } }
    static void all(Suite s) {
        s.test("what lives in the heap", () -> {
            Thing[] l = Thing.all = new Thing[7]; for (int i = 0; i < 7; i++) l[i] = i < 5 ? new Thing(i) : new Child(i); for (int i = 0; i < 100; i++) new Thing(i);
            Class<?> d = Class.forName("dalvik.system.VMDebug"); java.lang.reflect.Method n = d.getMethod("countInstancesOfClass", Class.class, boolean.class);
            Suite.eq(n.invoke(null, Thing.class, false), 5L); Suite.eq(n.invoke(null, Thing.class, true), 7L);
            Object[][] o = (Object[][]) d.getMethod("getInstancesOfClasses", Class[].class, boolean.class).invoke(null, new Class<?>[] { Child.class, String[][][].class }, true); Suite.eq(o.length + " " + o[0].length + " " + o[1].length + " " + ((Thing) o[0][0]).getClass(), "2 2 0 " + Child.class);
            // a file as ART writes it: each part ends where it says, and one of the objects is in it with what it holds
            java.io.File f = new java.io.File(s.getCacheDir(), "timbunan.hprof"); android.os.Debug.dumpHprofData(f.getPath());
            java.util.HashMap<Integer, String> names = new java.util.HashMap<>(), classes = new java.util.HashMap<>(), text = new java.util.HashMap<>(); java.util.HashMap<Integer, int[]> values = new java.util.HashMap<>(); java.util.HashMap<String, Integer> many = new java.util.HashMap<>(); int[] size = { 0, 0, 4, 0, 1, 2, 4, 8, 1, 2, 4, 8 };
            try (java.io.DataInputStream i = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f)))) {
                byte[] h = new byte[19]; i.readFully(h); Suite.eq(new String(h), "JAVA PROFILE 1.0.3\0"); Suite.eq(i.readInt(), 4); i.readLong();
                for (int t; (t = i.readUnsignedByte()) != 0x2c; ) {
                    i.readInt(); int left = i.readInt();
                    if (t == 1) { int id = i.readInt(); byte[] b = new byte[left - 4]; i.readFully(b); names.put(id, new String(b)); continue; }
                    if (t == 2) { i.readInt(); int id = i.readInt(); i.readInt(); classes.put(id, names.get(i.readInt())); continue; }
                    if (t != 0x1c) { i.readFully(new byte[left]); continue; }
                    while (left > 0) {
                        int k = i.readUnsignedByte(), id = i.readInt(); left -= 5;
                        if (k == 1) { i.readInt(); left -= 4; } else if (k == 3 || k == 8) { i.readLong(); left -= 8; } else if (k == 0xfe) { i.readInt(); left -= 4; } else if (k == 0x20) {
                            i.readFully(new byte[32]); Suite.eq(i.readShort(), (short) 0); left -= 34; int c = i.readUnsignedShort(); left -= 2;
                            for (; c > 0; c--) { i.readInt(); int y = size[i.readUnsignedByte()]; i.readFully(new byte[y]); left -= 5 + y; } c = i.readUnsignedShort(); left -= 2 + c * 5; i.readFully(new byte[c * 5]);
                        } else if (k == 0x21) {
                            i.readInt(); String c = classes.get(i.readInt()); int y = i.readInt(); left -= 12 + y; many.merge(c, 1, Integer::sum);
                            if (c.equals(Child.class.getName())) values.put(id, new int[] { i.readInt(), i.readInt() }); else i.readFully(new byte[y]);
                        } else if (k == 0x22) { i.readInt(); int y = i.readInt(); i.readInt(); i.readFully(new byte[y * 4]); left -= 12 + y * 4; } else if (k == 0x23) {
                            i.readInt(); int y = i.readInt(), z = size[i.readUnsignedByte()]; byte[] b = new byte[y * z]; i.readFully(b); left -= 9 + y * z; if ((id & 1 << 30) != 0) text.put(id, new String(b, "UTF-16BE"));
                        } else if (k != 5) throw new AssertionError("a part of kind " + k);
                    }
                    Suite.eq(left, 0);
                }
                Suite.eq(i.readLong(), 0L); Suite.eq(i.read(), -1);
            }
            Suite.eq(many.get(Thing.class.getName()) + " " + values.size(), "5 2"); java.util.TreeSet<String> got = new java.util.TreeSet<>(); for (int[] v : values.values()) got.add(v[1] + text.get(v[0] | 1 << 30)); Suite.eq(got.toString(), "[5thing 5, 6thing 6]"); f.delete(); Thing.all = null;
        });
        s.test("stress: a TextureView that goes while somebody draws", () -> {
            TextureView[] v = { null };
            ui(s, () -> { v[0] = new TextureView(s); s.addContentView(v[0], new ViewGroup.LayoutParams(80, 60)); });
            for (int i = 0; i < 200 && !v[0].isAvailable(); i++) Thread.sleep(20);
            Canvas c = v[0].lockCanvas(); c.drawColor(Bitmaps.R);
            ui(s, () -> ((ViewGroup) v[0].getParent()).removeView(v[0]));
            v[0].unlockCanvasAndPost(c); eq(v[0].lockCanvas(), null);
        });
        s.test("stress: two surfaces for one place", () -> {
            SurfaceTexture t = new SurfaceTexture(0); t.setDefaultBufferSize(20, 20);
            for (int i = 0; i < 20; i++) {
                Surface a = new Surface(t), b = new Surface(t);
                Canvas c = a.lockCanvas(null); b.release(); a.unlockCanvasAndPost(c);
                byte[][] junk = new byte[50][]; for (int k = 0; k < 50; k++) { junk[k] = new byte[16]; Parcel p = Parcel.obtain(); p.writeLong(-1); p.recycle(); }
                eq(a.isValid(), true); c = a.lockCanvas(null); a.unlockCanvasAndPost(c); a.release(); eq(a.isValid(), false);
            }
            t.release();
        });
        s.test("stress: a codec stopped by a thread that is cancelled", () -> {
            byte[] d; try (InputStream i = s.getResources().openRawResource(R.raw.mp3_stereo)) { d = Suite.all(i); }
            for (int k = 0; k < 120; k++) {
                boolean film = k % 2 == 0;
                MediaCodec c = MediaCodec.createDecoderByType(film ? "video/avc" : "audio/mpeg"); c.configure(film ? MediaFormat.createVideoFormat("video/avc", 64, 48) : MediaFormat.createAudioFormat("audio/mpeg", 44100, 2), null, null, 0); c.start();
                for (int n = 0, at = 0; n < 3; n++) { int i = c.dequeueInputBuffer(100000); ByteBuffer b = c.getInputBuffer(i); int z = film ? n == 0 ? 439 : 24 : 208; b.put(film ? Suite.CLIP : d, at, z); at += z; c.queueInputBuffer(i, 0, z, n * 40000, 0); }
                for (int n = k * 7 % 260; n > 0; n--) Thread.yield();
                Thread.currentThread().interrupt();
                if (k % 3 == 0) c.flush(); else c.stop();
                c.release(); eq(Thread.interrupted(), true);
            }
        });
        s.test("stress: big bitmaps that nobody recycles", () -> {
            // as a list shows them: some are on the screen, the others are garbage that has survived a small collection
            List<WeakReference<Bitmap>> l = new ArrayList<>(); Bitmap[] seen = new Bitmap[6]; int most = 0;
            for (int i = 0; i < 120; i++) {
                Bitmap b = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888); seen[i % 6] = b; l.add(new WeakReference<>(b)); b = null;
                byte[][] g = new byte[20][]; for (int k = 0; k < 200; k++) g[k % 20] = new byte[10000];
                Thread.sleep(2);
                int n = 0; for (WeakReference<Bitmap> w : l) if (w.get() != null) n++; most = Math.max(most, n);
            }
            if (most > 40) throw new AssertionError(most + " of 5.8 MB at the same time");
        });
        s.test("stress: an AudioTrack released while somebody writes", () -> {
            for (int k = 0; k < 3; k++) {
                int n = AudioTrack.getMinBufferSize(8000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
                AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, 8000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT, n, AudioTrack.MODE_STREAM);
                if (k == 2) t.setPlaybackParams(new PlaybackParams().setSpeed(0.0001f));
                boolean[] on = { true }; Throwable[] e = { null }; t.play();
                Thread w = new Thread(() -> { try { short[] b = new short[8000]; while (on[0]) t.write(b, 0, b.length); } catch (Throwable x) { e[0] = x; } }); w.start();
                Thread.sleep(100); on[0] = false; if (k != 1) t.stop(); t.release(); w.join(3000); eq(w.isAlive(), false); if (e[0] != null) throw new AssertionError(e[0]);
            }
        });
        s.test("stress: one Mac for all threads", () -> {
            javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256"); m.init(new javax.crypto.spec.SecretKeySpec(new byte[32], "HmacSHA256"));
            Thread[] t = new Thread[4]; long end = SystemClock.elapsedRealtime() + 600;
            for (int i = 0; i < t.length; i++) { t[i] = new Thread(() -> { byte[] b = new byte[64]; while (SystemClock.elapsedRealtime() < end) try { m.update(b); m.doFinal(b); m.doFinal(); } catch (RuntimeException e) { } }); t[i].start(); }
            for (Thread x : t) x.join();
            m.reset(); eq(m.doFinal(new byte[1]).length, 32);
        });
        s.test("stress: files that are no pictures", () -> {
            File f = new File(s.getCacheDir(), "large.mp4"); try (RandomAccessFile r = new RandomAccessFile(f, "rw")) { r.write(box("ftyp", "isom", 0)); r.setLength(300 << 20); }
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inJustDecodeBounds = true;
            try { quick(400, () -> { eq(BitmapFactory.decodeFile(f.getPath()), null); eq(BitmapFactory.decodeFile(f.getPath(), o), null); eq(o.outWidth, -1); try (FileInputStream i = new FileInputStream(f)) { eq(BitmapFactory.decodeFileDescriptor(i.getFD()), null); } }); } finally { f.delete(); }
            int[] n = { 0 }; InputStream i = new InputStream() { public int read() { return n[0]++ < 40 << 20 ? 65 : -1; } public int read(byte[] b, int at, int k) { if (n[0] > 40 << 20) return -1; Arrays.fill(b, at, at + k, (byte) 65); n[0] += k; return k; } };
            eq(BitmapFactory.decodeStream(i), null); if (n[0] > 1 << 20) throw new AssertionError("read " + n[0]); n[0] = 0;
            bad(IOException.class, () -> BitmapRegionDecoder.newInstance(i, false)); if (n[0] > 1 << 20) throw new AssertionError("read " + n[0]);
            // a stream that says it has read more than there is room for
            byte[] p = Bitmaps.pack(Bitmaps.soft(9, 9), Bitmap.CompressFormat.PNG, 100); boolean[] was = { false };
            BitmapFactory.decodeStream(new InputStream() { public int read() { return -1; } public int read(byte[] b, int at, int k) { if (was[0]) return -1; was[0] = true; System.arraycopy(p, 0, b, at, p.length); return k + 100000; } });
        });
        s.test("stress: patterns that take for ever", () -> {
            StringBuilder b = new StringBuilder(); for (int i = 0; i < 6000; i++) b.append("word a"); String t = b.toString();
            quick(1500, () -> { eq(Pattern.compile("(?<!k)ata(?=z)").matcher(t).find(), false); eq(Pattern.compile("(?<=@)\\w").matcher(t).find(), false); eq(Pattern.compile("(?<!\\w{1,3})a#").matcher(t).find(), false); });
            java.util.regex.Matcher m = Pattern.compile("(?<=a{1,3}|\uD83D\uDE00)b").matcher("ab \uD83D\uDE00b xb aaab"); int n = 0; while (m.find()) n = n * 100 + m.start(); eq(n, 10513);
            eq("one12two345".replaceAll("(?<=\\d)(?=\\D)|(?<=\\D)(?=\\d)", "-"), "one-12-two-345"); eq("priceRp5".replaceAll("(?<=Rp)\\d", "9"), "priceRp9");
            char[] a = new char[60]; Arrays.fill(a, 'a'); quick(9000, () -> Pattern.compile("(a+)+b").matcher(new String(a)).find());
        });
        s.test("stress: patterns as a phone has them", () -> {
            // lexers look at one part of a text after the other (and Kotlin's matchAt does it so): the edges of that part are no edges of the text then
            java.util.regex.Matcher m = Pattern.compile("\\bfoo\\b").matcher("xfoo!").region(1, 4); eq(m.lookingAt(), true); eq(m.useTransparentBounds(true).region(1, 4).lookingAt(), false); eq(m.hasTransparentBounds(), true);
            m = Pattern.compile("^foo$").matcher("xfoo!").region(1, 4); eq(m.lookingAt(), true); eq(m.requireEnd() && m.hitEnd(), true); eq(m.useAnchoringBounds(false).region(1, 4).lookingAt(), false); eq(m.region(0, 5).find(), false);
            m = Pattern.compile("foo(?=!)").matcher("xfoo!").region(1, 4); eq(m.find(), false); eq(m.useTransparentBounds(true).region(1, 4).matches(), true); eq(m.find(0), true); eq(m.start(), 1);
            Scanner c = new Scanner("one, two,three"); c.useDelimiter(",\\s*"); StringBuilder o = new StringBuilder(); while (c.hasNext()) o.append(c.next()).append('|'); eq(o.toString(), "one|two|three|"); c = new Scanner("7 word 3,5\nafter").useLocale(new Locale("id")); eq(c.nextInt(), 7); eq(c.next("\\w+"), "word"); eq(c.nextDouble(), 3.5); eq(c.nextLine(), ""); eq(c.findInLine("^a\\w"), null); eq(c.findInLine("\\ba\\w"), "af"); eq(c.nextLine(), "ter");
            // names of files are made safe this way; the case of what must not stand there does not count
            eq(Pattern.compile("[^a-z0-9]", Pattern.CASE_INSENSITIVE).matcher("Hello World 1").replaceAll("_"), "Hello_World_1"); eq("abc-".replaceAll("[[a-z]-[b]]", "*"), "*b*-"); eq("abcd".replaceAll("[a-c&&b-d]", "*"), "a**d");
            // properties: kinds, scripts, blocks and what is true or false of a character
            for (String[] t : new String[][] { { "IsBengali", "\u0995" }, { "InTamil", "\u0b95" }, { "IsGeorgian", "\u10d0" }, { "script=Armenian", "\u0561" }, { "gc=Lu", "A" }, { "IsEmoji", "\ud83d\ude00" }, { "InMathematicalOperators", "\u2200" }, { "IsUppercase", "\u00c9" }, { "javaMirrored", "(" }, { "IsHex_Digit", "f" }, { "InCJK_Unified_Ideographs", "\u5b57" } }) { eq(Pattern.matches("\\p{" + t[0] + "}", t[1]), true); eq(Pattern.matches("\\P{" + t[0] + "}", t[1]), false); eq(Pattern.matches("\\p{" + t[0] + "}", "\u0e01"), false); }
            bad(java.util.regex.PatternSyntaxException.class, () -> Pattern.compile("\\p{IsNobody}")); eq("a$b+c.d".replaceAll("\\p{Punct}", ""), "a$b+cd");
            // what one sees as one character, and where words end beside marks
            m = Pattern.compile("\\X").matcher("e\u0301\ud83d\udc68\u200d\ud83d\udc69\ud83c\uddee\ud83c\udde9\r\n"); int n = 0; while (m.find()) n++; eq(n, 4); m = Pattern.compile("\\b").matcher("a\u0301b \u2764\ufe0f"); n = 0; while (m.find()) n = n * 10 + m.start(); eq(n, 3);
        });
        s.test("stress: sleep for ever", () -> {
            AtomicInteger n = new AtomicInteger(); Thread[] t = { new Thread(() -> { try { while (true) { Thread.sleep(Long.MAX_VALUE); n.incrementAndGet(); } } catch (InterruptedException e) { } }), new Thread(() -> { Object o = new Object(); try { synchronized (o) { while (true) { o.wait(Long.MAX_VALUE); n.incrementAndGet(); } } } catch (InterruptedException e) { } }), new Thread(() -> { while (!Thread.interrupted()) { java.util.concurrent.locks.LockSupport.parkNanos(Long.MAX_VALUE); if (!Thread.currentThread().isInterrupted()) n.incrementAndGet(); } }) };
            for (Thread x : t) x.start(); Thread.sleep(100); for (Thread x : t) { x.interrupt(); x.join(2000); eq(x.isAlive(), false); } eq(n.get(), 0);
        });
        s.test("stress: objects whose constructor threw", () -> {
            Rect r = null; android.widget.TextView v = null;
            for (int i = 0; i < 50; i++) { bad(NullPointerException.class, () -> new Region(r.left, 0, 1, 1)); bad(NullPointerException.class, () -> new PathMeasure(new Path(), v.isShown())); bad(NullPointerException.class, () -> new Interpolator(r.left)); bad(NullPointerException.class, () -> new RegionIterator(new Region(r))); }
            collect();
        });
        s.test("stress: lines beyond the array", () -> {
            Canvas c = new Canvas(Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888)); Paint p = new Paint(); float[] f = new float[8];
            bad(ArrayIndexOutOfBoundsException.class, () -> c.drawLines(f, 0, 12, p)); bad(ArrayIndexOutOfBoundsException.class, () -> c.drawPoints(f, 6, 4, p)); bad(ArrayIndexOutOfBoundsException.class, () -> c.drawLines(f, -4, 4, p)); c.drawLines(f, 4, 4, p); c.drawPoints(f, p);
            // a shadow as wide as a street
            Bitmap b = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888); Canvas d = new Canvas(b); p.setShadowLayer(9000, 0, 0, -1); quick(2500, () -> d.drawRect(50, 50, 90, 90, p)); p.clearShadowLayer(); p.setMaskFilter(new BlurMaskFilter(20000, BlurMaskFilter.Blur.NORMAL)); quick(2500, () -> d.drawCircle(50, 50, 30, p));
        });
        s.test("stress: parcels that do not fit", () -> {
            Parcel p = Parcel.obtain(), q = Parcel.obtain(); for (int i = 0; i < 6; i++) p.writeInt(987654321); p.setDataPosition(0); eq(p.readStrongBinder(), null);
            bad(IllegalArgumentException.class, () -> q.appendFrom(p, 0, 4000)); bad(IllegalArgumentException.class, () -> q.appendFrom(p, -4, 8)); p.setDataSize(-1); q.setDataPosition(0); eq(q.readInt(), 0);
            Binder b = new Binder(); q.writeStrongBinder(b); q.setDataPosition(0); eq(q.readStrongBinder(), b); p.recycle(); q.recycle();
            // descriptors go with the parcel, and what was copied out of it has its own
            FileDescriptor[] f = Os.pipe(); java.lang.reflect.Method n = FileDescriptor.class.getMethod("getInt$"); FileDescriptor x0 = Os.dup(f[0]); int was = (Integer) n.invoke(x0); Os.close(x0); Os.write(f[1], new byte[] { 5 }, 0, 1); Parcel r = Parcel.obtain();
            for (int i = 0; i < 30; i++) { Parcel w = Parcel.obtain(); w.writeFileDescriptor(f[0]); eq(w.hasFileDescriptors(), true); if (i == 0) r.appendFrom(w, 0, w.dataSize()); w.recycle(); }
            r.setDataPosition(0); eq(r.hasFileDescriptors(), true); ParcelFileDescriptor d = r.readFileDescriptor(); r.recycle(); byte[] g = { 0 }; eq(Os.read(d.getFileDescriptor(), g, 0, 1), 1); eq(g[0], (byte) 5); d.close(); x0 = Os.dup(f[0]); int now = (Integer) n.invoke(x0); Os.close(x0); if (now > was + 5) throw new AssertionError(now + " after " + was); for (FileDescriptor x : f) Os.close(x);
        });
        s.test("stress: pipes with a name", () -> {
            String p = new File(s.getCacheDir(), "pipe").getPath(); new File(p).delete(); Os.mkfifo(p, 0600); eq(OsConstants.S_ISFIFO(Os.stat(p).st_mode), true);
            try { Os.mkfifo(p, 0600); eq(1, 2); } catch (ErrnoException e) { eq(e.errno, OsConstants.EEXIST); }
            // as Realm has it: both ends in one hand; and one end for each of two threads
            FileDescriptor k = Os.open(p, OsConstants.O_RDWR | OsConstants.O_NONBLOCK, 0); byte[] b = new byte[4]; eq(Os.write(k, new byte[] { 7, 8 }, 0, 2), 2); eq(Os.read(k, b, 0, 4), 2); eq(b[1], (byte) 8); Os.close(k);
            Thread t = new Thread(() -> { try (FileOutputStream o = new FileOutputStream(p)) { Thread.sleep(30); o.write(9); } catch (Exception e) { throw new RuntimeException(e); } }); t.start();
            try (FileInputStream i = new FileInputStream(p)) { eq(i.read(), 9); eq(i.read(), -1); } t.join(); new File(p).delete();
        });
        s.test("stress: servers in the app", () -> {
            // as NanoHTTPD has it: a thread that waits, somebody connects, and closing the server ends the thread. Everybody finds the address that he asked for
            for (java.net.InetAddress at : new java.net.InetAddress[] { java.net.InetAddress.getByName("127.0.0.1"), null, java.net.InetAddress.getLoopbackAddress() }) {
                java.net.ServerSocket k = new java.net.ServerSocket(); k.setReuseAddress(true); k.bind(new java.net.InetSocketAddress(at, 0)); int port = k.getLocalPort(); eq(port > 1023, true); int[] n = { 0 };
                Thread t = new Thread(() -> { try { while (true) try (java.net.Socket c = k.accept()) { eq(c.getInetAddress().isLoopbackAddress(), true); int x = c.getInputStream().read(); c.getOutputStream().write(x + 1); n[0]++; } } catch (IOException e) { n[0] += 100; } }); t.start();
                for (int i = 0; i < 3; i++) try (java.net.Socket c = new java.net.Socket(java.net.InetAddress.getByName(i == 1 ? "::1" : "127.0.0.1"), port)) { c.getOutputStream().write(i); eq(c.getInputStream().read(), i + 1); }
                try { new java.net.ServerSocket(port); eq(1, 2); } catch (java.net.BindException e) { }
                k.close(); t.join(2000); eq(t.isAlive(), false); eq(n[0], 103);
            }
            // and then nobody is there any more. (A number that this computer gives to nobody: what somebody else has there, the app would reach)
            int free = 20000 + new Random().nextInt(9000); new java.net.ServerSocket(free).close(); try { new java.net.Socket("127.0.0.1", free); eq(1, 2); } catch (java.net.ConnectException e) { }
            try (java.net.ServerSocket k = new java.net.ServerSocket(0)) { k.setSoTimeout(50); try { k.accept(); eq(1, 2); } catch (java.net.SocketTimeoutException e) { } }
            // the device has two addresses for itself, and there may be a server at the same port of both, as Tor has it: each hears who has asked for its own
            java.net.InetAddress old = java.net.InetAddress.getByName("127.0.0.1"), six = java.net.InetAddress.getByName("::1");
            try (java.net.ServerSocket k = new java.net.ServerSocket(0, 5, old); java.net.ServerSocket l = new java.net.ServerSocket(k.getLocalPort(), 5, six)) {
                for (java.net.ServerSocket x : new java.net.ServerSocket[] { l, k }) { java.net.InetAddress at = x == k ? old : six; try (java.net.Socket c = new java.net.Socket(at, k.getLocalPort()); java.net.Socket h = x.accept()) { eq(h.getLocalAddress(), at); eq(h.getInetAddress(), at); eq(h.getPort(), c.getLocalPort()); } }
                try { new java.net.ServerSocket(k.getLocalPort()); eq(1, 2); } catch (java.net.BindException e) { }
            }
            try (java.net.DatagramSocket k = new java.net.DatagramSocket(0, old); java.net.DatagramSocket l = new java.net.DatagramSocket(k.getLocalPort(), six); java.net.DatagramSocket c = new java.net.DatagramSocket()) {
                for (java.net.DatagramSocket x : new java.net.DatagramSocket[] { l, k, c }) x.setSoTimeout(3000);
                for (java.net.DatagramSocket x : new java.net.DatagramSocket[] { l, k }) {
                    java.net.InetAddress at = x == k ? old : six; java.net.DatagramPacket g = new java.net.DatagramPacket(new byte[4], 4), h = new java.net.DatagramPacket(new byte[4], 4);
                    c.send(new java.net.DatagramPacket(new byte[] { 7 }, 1, at, k.getLocalPort())); x.receive(g); eq(g.getLength(), 1); eq(g.getAddress(), at);
                    x.send(new java.net.DatagramPacket(new byte[] { 8, 9 }, 2, g.getSocketAddress())); c.receive(h); eq(h.getLength(), 2); eq(h.getAddress(), at); eq(h.getPort(), k.getLocalPort());
                }
            }
            // the other side hears that a socket is closed, but not while there is a copy of it
            try (java.net.ServerSocket k = new java.net.ServerSocket(0); java.net.Socket c = new java.net.Socket("127.0.0.1", k.getLocalPort())) { java.net.Socket h = k.accept(); ParcelFileDescriptor d = ParcelFileDescriptor.fromSocket(h); h.close(); c.setSoTimeout(50); try { c.getInputStream().read(); eq(1, 2); } catch (java.net.SocketTimeoutException e) { } d.close(); eq(c.getInputStream().read(), -1); }
            // the same with a selector
            java.nio.channels.Selector w = java.nio.channels.Selector.open(); java.nio.channels.ServerSocketChannel k = java.nio.channels.ServerSocketChannel.open(); k.socket().bind(new java.net.InetSocketAddress("127.0.0.1", 0)); k.configureBlocking(false); eq(k.accept(), null);
            k.register(w, java.nio.channels.SelectionKey.OP_ACCEPT); eq(w.selectNow(), 0);
            try (java.net.Socket c = new java.net.Socket("127.0.0.1", k.socket().getLocalPort())) { eq(w.select(2000), 1); java.nio.channels.SocketChannel h = k.accept(); eq(((java.net.InetSocketAddress) h.getRemoteAddress()).getPort(), c.getLocalPort()); h.write(ByteBuffer.wrap(new byte[] { 5 })); eq(c.getInputStream().read(), 5); h.close(); eq(c.getInputStream().read(), -1); }
            k.close(); w.close();
            // one that has an address of its own still gets out: nothing is bound to this computer for that
            try (java.net.Socket c = new java.net.Socket()) { c.bind(null); c.connect(new java.net.InetSocketAddress("10.0.2.2", Integer.parseInt(Suite.prop("debug.port"))), 2000); }
        });
        s.test("stress: system calls with nothing", () -> {
            FileDescriptor[] f = Os.pipe(); StructPollfd a = new StructPollfd(); a.fd = f[1]; a.events = (short) OsConstants.POLLOUT;
            eq(Os.poll(new StructPollfd[] { a, null, null }, 100), 1); bad(NullPointerException.class, () -> Os.write(f[1], (byte[]) null, 0, 1)); bad(NullPointerException.class, () -> Os.read(f[0], (byte[]) null, 0, 1));
            try { Os.dup2(f[0], -1); eq(1, 2); } catch (ErrnoException e) { eq(e.errno, OsConstants.EBADF); }
            FileDescriptor k = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0); bad(NullPointerException.class, () -> Os.connect(k, (java.net.InetAddress) null, 80)); 
            // a file goes into a socket as it is
            File w = new File(s.getCacheDir(), "request"); Suite.write(w, "GET /hello HTTP/1.0\r\n\r\n"); Os.connect(k, java.net.InetAddress.getByName("10.0.2.2"), Integer.parseInt(Suite.prop("debug.port")));
            try (FileInputStream i = new FileInputStream(w)) { eq(Os.sendfile(k, i.getFD(), null, w.length()), w.length()); eq(i.read(), -1); } byte[] b = new byte[5]; eq(Os.read(k, b, 0, 5), 5); eq(new String(b), "HTTP/"); w.delete(); for (FileDescriptor x : new FileDescriptor[] { f[0], f[1], k }) Os.close(x);
        });
        s.test("stress: broken nine-patches", () -> {
            Bitmap b = Bitmap.createBitmap(9, 9, Bitmap.Config.ARGB_8888); byte[] n = new byte[40]; Arrays.fill(n, (byte) 1); n[1] = n[2] = n[3] = 100;
            bad(RuntimeException.class, () -> new NinePatch(b, new byte[10], null)); bad(RuntimeException.class, () -> new NinePatch(b, n, null)); byte[] p = Bitmaps.pack(b, Bitmap.CompressFormat.PNG, 100);
            for (int k : new int[] { 3, 32, 40 }) { byte[] d = join(Arrays.copyOf(p, 33), part("npTc", Arrays.copyOf(n, k)), Arrays.copyOfRange(p, 33, p.length)); BitmapFactory.Options o = new BitmapFactory.Options(); o.inDensity = 160; o.inTargetDensity = 320; o.inScreenDensity = 320; BitmapFactory.decodeByteArray(d, 0, d.length, o); }
        });
        s.test("stress: players that nobody releases", () -> {
            int was = threads("player") + threads("codec");
            for (int i = 0; i < 4; i++) { MediaPlayer.create(s, R.raw.wav_mono).start(); MediaCodec c = MediaCodec.createDecoderByType("video/avc"); c.configure(MediaFormat.createVideoFormat("video/avc", 64, 48), null, null, 0); c.start(); MediaExtractor e = new MediaExtractor(); try (AssetFileDescriptor f = s.getResources().openRawResourceFd(R.raw.wav_mono)) { e.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength()); } }
            eq(threads("player") + threads("codec") >= was + 6, true);
            for (int i = 0; i < 20 && threads("player") + threads("codec") > was + 2; i++) collect();
            int now = threads("player") + threads("codec"); if (now > was + 2) throw new AssertionError(now + " threads, there were " + was);
        });
        s.test("stress: an extractor released while somebody reads", () -> {
            for (int k = 0; k < 30; k++) {
                MediaExtractor e = new MediaExtractor(); try (AssetFileDescriptor f = s.getResources().openRawResourceFd(R.raw.mp4_stereo)) { e.setDataSource(f.getFileDescriptor(), f.getStartOffset(), f.getLength()); } e.selectTrack(0); e.selectTrack(1);
                Thread t = new Thread(() -> { ByteBuffer b = ByteBuffer.allocateDirect(65536); try { while (true) { e.readSampleData(b, 0); if (!e.advance()) e.seekTo(0, 0); } } catch (IllegalStateException x) { } }); t.start(); for (int i = k % 9; i >= 0; i--) Thread.yield(); e.release(); t.join(3000); eq(t.isAlive(), false);
            }
        });
        s.test("stress: odd numbers", () -> {
            VelocityTracker v = VelocityTracker.obtain(); for (int i = 0; i < 5; i++) v.addMovement(MotionEvent.obtain(0, i * 10, i == 0 ? 0 : 2, i * 10, 0, 0)); v.computeCurrentVelocity(1000, -5); v.computeCurrentVelocity(1000, Float.NaN); v.computeCurrentVelocity(1000, 500); eq(Math.abs(v.getXVelocity() - 500) < 1, true); v.recycle();
            eq(new java.math.BigInteger("\u0967\u0968\u0969").intValue(), 123); bad(NumberFormatException.class, () -> new java.math.BigInteger("12\u00e934567890123456789012"));
            bad(FileNotFoundException.class, () -> { try { s.getAssets().getClass().getMethod("openNonAssetFd", int.class, String.class).invoke(s.getAssets(), 99, "resources.arsc"); } catch (java.lang.reflect.InvocationTargetException e) { throw (Exception) e.getCause(); } });
        });
        s.test("stress: damaged files", () -> {
            byte[][] l = { png(0, 9, 8, 2, 0, new byte[99]), png(-5, 9, 8, 6, 0, new byte[99]), png(9, -1, 8, 6, 0, new byte[99]), png(9, 9, 0, 0, 0, new byte[99]), png(9, 9, 16, 3, 0, full(999)), png(9, 9, 3, 0, 0, new byte[99]), png(60000, 60000, 8, 6, 1, new byte[99]), png(60000, 60000, 8, 0, 0, new byte[99]) };
            for (byte[] d : l) for (int k : new int[] { 1, 64 }) { BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = k; quick(1500, () -> BitmapFactory.decodeByteArray(d, 0, d.length, o)); }
            // a GIF of one dot whose frame is as large as it can be
            byte[] g = Base64.decode("R0lGODlhAQABAIAAAP8AAAAAACwAAAAA/////wACAkQBADs=", 0); quick(1500, () -> BitmapFactory.decodeByteArray(g, 0, g.length));
            for (String x : new String[] { "<!DOCTYPE a [<!-->]><a/>", "<!DOCTYPE a [<!--->]><a/>", "<!DOCTYPE a [<?>]><a/>" }) try { android.util.Xml.parse(x, new org.xml.sax.helpers.DefaultHandler()); } catch (org.xml.sax.SAXException e) { }
            byte[] hd = box("hdlr", new byte[8], "soun", new byte[12]), none = new byte[0], many = join(0, -1);
            byte[][] m = { box("moov", box("mvhd", none)), box("moov", box("mvhd", new byte[100]), box("trak", box("tkhd", none), box("mdia", hd, box("mdhd", none)))), box("moov", box("mvhd", new byte[100]), box("trak", box("edts", box("elst", none)), box("mdia", hd, box("mdhd", new byte[24]), box("minf", box("stbl", box("stsd", new byte[8], box("mp4a", new byte[60])), box("stsz", 0, 4, 1), box("stco", 0, 1, 0), box("stsc", many), box("stts", many), box("ctts", many), box("stss", many)))))) };
            for (byte[] d : m) { File f = new File(s.getCacheDir(), "damaged.mp4"); try (FileOutputStream o = new FileOutputStream(f)) { o.write(box("ftyp", "isom", 0)); o.write(d); } quick(2500, () -> { MediaExtractor e = new MediaExtractor(); try { e.setDataSource(f.getPath()); } catch (IOException x) { } e.release(); }); f.delete(); }
        });
        s.test("stress: a long picture in parts", () -> {
            Bitmap b = Bitmap.createBitmap(1080, 6000, Bitmap.Config.ARGB_8888); b.eraseColor(Bitmaps.G); b.setPixel(500, 5500, Bitmaps.R); byte[] d = Bitmaps.pack(b, Bitmap.CompressFormat.PNG, 100); b.recycle(); BitmapRegionDecoder r = BitmapRegionDecoder.newInstance(d, 0, d.length, false);
            quick(1500, () -> { for (int y = 0; y < 6000; y += 100) eq(r.decodeRegion(new Rect(400, y, 600, y + 100), null).getPixel(100, 0), y == 5500 ? Bitmaps.R : Bitmaps.G); }); r.recycle();
        });
        s.test("stress: messages packed one after the other", () -> {
            // permessage-deflate: each message ends with 00 00 ff ff, and the next one refers to those before
            Deflater d = new Deflater(-1, true); Inflater i = new Inflater(true); byte[] b = new byte[50000], r = new byte[50000]; int first = 0;
            for (int k = 0; k < 6; k++) {
                StringBuilder t = new StringBuilder("message no. " + k); for (int j = 0; j < (k == 3 ? 4000 : 40); j++) t.append(' ').append(j * 7919 % 1000); byte[] m = t.toString().getBytes(); d.setInput(m);
                int n = 0, w, piece = k == 3 ? 100 : 20000; while ((w = d.deflate(b, n, piece, Deflater.SYNC_FLUSH)) > 0) { n += w; if (w < piece) break; } eq(d.finished(), false); eq(d.needsInput(), true); eq(Suite.hex(Arrays.copyOfRange(b, n - 4, n)), "0000ffff");
                i.setInput(b, 0, n); int g = 0; while ((w = i.inflate(r, g, r.length - g)) > 0) g += w; eq(new String(r, 0, g), t.toString()); if (k == 0) first = n; if (k == 1 && n > first / 2) throw new AssertionError(n + " bytes, the first " + first);
            }
            d.finish(); int n = d.deflate(b); eq(d.finished(), true); i.setInput(b, 0, n); eq(i.inflate(r), 0); eq(i.finished(), true); d.end(); i.end();
            ByteArrayOutputStream o = new ByteArrayOutputStream(); GZIPOutputStream z = new GZIPOutputStream(o, 512, true); z.write("one ".getBytes()); z.flush(); int k = o.size(); eq(k > 10, true); z.write("two".getBytes()); z.flush(); eq(o.size() > k, true); z.close();
            eq(new String(Suite.all(new GZIPInputStream(new ByteArrayInputStream(o.toByteArray())))), "one two");
            // all at once and piece by piece, at every level
            byte[] big = new byte[300000]; new Random(5).nextBytes(big); for (int j = 0; j < big.length; j++) if (j % 3 != 0) big[j] = 7;
            for (int v = 0; v < 10; v++) { Deflater e = new Deflater(v); o.reset(); try (DeflaterOutputStream x = new DeflaterOutputStream(o, e, 777)) { x.write(big, 0, 1000); x.write(big, 1000, big.length - 1000); } eq(e.getTotalIn(), big.length); eq(e.getTotalOut(), o.size()); e.end(); eq(Arrays.equals(Suite.all(new InflaterInputStream(new ByteArrayInputStream(o.toByteArray()))), big), true); }
        });
        s.test("stress: packed with a dictionary", () -> {
            byte[] k = "the quick brown fox jumps over the lazy dog".getBytes(), t = "over the lazy dog jumps the quick brown fox".getBytes(), r = new byte[200];
            for (int piece : new int[] { 1, 4, 50 }) for (boolean raw : new boolean[] { false, true }) {
                // what zlib itself has made of it
                byte[] z = new java.math.BigInteger("1" + (raw ? "c310802a2cc1340200" : "78f9613c0ffac310802a2cc13402005e280ffa"), 16).toByteArray(); Inflater i = new Inflater(raw); int n = 0; if (raw) i.setDictionary(k);
                for (int at = 1; at < z.length; at += piece) {
                    i.setInput(z, at, Math.min(piece, z.length - at));
                    while (!i.needsInput() && !i.finished()) {
                        if (i.needsDictionary()) { eq(i.getAdler(), 0x613c0ffa); Gallery.fails(IllegalArgumentException.class, null, () -> i.setDictionary(t)); i.setDictionary(k); }
                        n += i.inflate(r, n, r.length - n);
                    }
                }
                eq(i.finished() + " " + new String(r, 0, n), "true " + new String(t)); eq(i.getAdler(), raw ? 0 : 0x5e280ffa); i.end();
            }
            for (boolean raw : new boolean[] { false, true }) {
                Deflater d = new Deflater(9, raw); d.setDictionary(k); d.setInput(t); d.finish(); byte[] b = new byte[200]; int n = d.deflate(b); if (!d.finished() || n > 30) throw new AssertionError(n + " bytes"); d.end();
                Inflater i = new Inflater(raw); i.setInput(b, 0, n); if (!raw) { eq(i.inflate(r), 0); eq(i.needsDictionary(), true); } i.setDictionary(k); eq(new String(r, 0, i.inflate(r)), new String(t)); eq(i.finished(), true); i.end();
            }
        });
        s.test("stress: output buffers as they used to be", () -> {
            MediaCodec c = MediaCodec.createDecoderByType("video/avc"); c.configure(MediaFormat.createVideoFormat("video/avc", 64, 48), null, null, 0); c.start(); ByteBuffer[] in = c.getInputBuffers(), out = c.getOutputBuffers(); MediaCodec.BufferInfo b = new MediaCodec.BufferInfo(); int at = 0, got = 0;
            for (int k = 0; k <= Suite.SIZES.length; k++) { int i = c.dequeueInputBuffer(1000000), n = k < Suite.SIZES.length ? Suite.SIZES[k] : 0; in[i].clear(); in[i].put(Suite.CLIP, at, n); at += n; c.queueInputBuffer(i, 0, n, k * 40000, n == 0 ? 4 : 0);
                for (int o; (o = c.dequeueOutputBuffer(b, n == 0 ? 500000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER; ) { if (o == MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) out = c.getOutputBuffers(); if (o < 0) continue; if (b.size > 0) { byte[] x = new byte[b.size]; out[o].position(b.offset); out[o].get(x); int sum = 0; for (byte y : x) sum |= y; eq(sum != 0, true); got++; } c.releaseOutputBuffer(o, false); if ((b.flags & 4) != 0) break; } }
            eq(got, 10); c.release();
        });
        s.test("stress: a surface released while a decoder ends", () -> {
            java.lang.reflect.Method rest = Class.forName("tinydroid.Codec").getDeclaredMethod("rest", Surface.class); rest.setAccessible(true); SurfaceTexture x = new SurfaceTexture(0); Surface[] now = { new Surface(x) }; boolean[] over = { false }; Throwable[] bad = { null };
            Thread t = new Thread(() -> { try { while (!over[0]) for (int i = 0; i < 50; i++) rest.invoke(null, now[0]); } catch (Throwable e) { bad[0] = e; } }); t.start();
            for (long end = System.nanoTime() + 1_500_000_000L; System.nanoTime() < end && bad[0] == null; ) for (int i = 0; i < 50; i++) { Surface s1 = new Surface(x); now[0] = s1; s1.release(); }
            over[0] = true; t.join(5000); x.release(); if (bad[0] != null) throw new AssertionError(bad[0]);
        });
    }
}
