package id.tinydroid.video;
import android.content.res.AssetFileDescriptor;
import android.media.*;
import android.os.*;
import android.view.Surface;
import java.nio.ByteBuffer;
import java.util.*;
/** Plays one clip again and again: what the main thread wants from a player */
abstract class Clip {
    final String name; final int fps, wide, high; final Stat st = new Stat();
    /** nanoTime when it began to run, 0: it does not */
    volatile long ran; long asked = System.nanoTime(); boolean shown;
    Clip(String name) { this.name = name; String[] p = name.split("[-.]"); wide = Integer.parseInt(p[1]); high = Integer.parseInt(p[2]); fps = Integer.parseInt(p[3]); st.opened = 1; }
    abstract void surface(Surface s);
    abstract void play(boolean on);
    abstract void close();
    /** Which place of the clip is heard at this moment, in us */
    abstract long heard();

    /** As ExoPlayer does it: a thread that looks every 10 ms, two decoders that call back, the sound is the clock */
    static final class Exo extends Clip {
        final HandlerThread t; final Handler h; final AssetFileDescriptor fd;
        final Side v = new Side(true), a = new Side(false); AudioTrack out; Surface s;
        boolean on, dead, first = true; int rate, frame; long wrote, under; volatile long base;
        // main thread: times at which pictures should be seen, with their place in the clip
        final TreeMap<Long, Long> shows = new TreeMap<>();
        final class Side extends MediaCodec.Callback {
            final boolean video; MediaExtractor x; MediaCodec c; MediaFormat f; long shift, dur, last;
            final ArrayDeque<Integer> in = new ArrayDeque<>(), out = new ArrayDeque<>(); final ArrayDeque<MediaCodec.BufferInfo> info = new ArrayDeque<>();
            Side(boolean v) { video = v; }
            void open() throws Exception {
                x = new MediaExtractor(); x.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                for (int i = 0; i < x.getTrackCount(); i++) { MediaFormat g = x.getTrackFormat(i); if (g.getString(MediaFormat.KEY_MIME).startsWith(video ? "video/" : "audio/")) { x.selectTrack(i); f = g; } }
                dur = f.getLong(MediaFormat.KEY_DURATION);
                c = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)); c.setCallback(this, h);
                if (video) c.setOnFrameRenderedListener((m, us, ns) -> rendered(us, ns), h);
                c.configure(f, video ? s : null, null, 0); c.start();
            }
            @Override public void onInputBufferAvailable(MediaCodec c, int i) { if (c == this.c) { in.add(i); feed(); } }
            @Override public void onOutputBufferAvailable(MediaCodec c, int i, MediaCodec.BufferInfo b) { if (c == this.c) { out.add(i); info.add(b); work(); } }
            @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { bad(e); }
            @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) { }
            void feed() {
                // so much is loaded ahead, and no more than about 16 pictures are asked for at a time
                while (!in.isEmpty() && !dead) {
                    int i = in.peek(); int n = x.readSampleData(c.getInputBuffer(i), 0);
                    // it begins again: the times go on
                    if (n < 0) { shift = last + (video ? 1000000 / fps : 1024000000L / 44100); x.seekTo(0, MediaExtractor.SEEK_TO_CLOSEST_SYNC); n = x.readSampleData(c.getInputBuffer(i), 0); if (n < 0) { bad(new Exception("nothing to read")); return; } }
                    long us = x.getSampleTime() + shift; last = Math.max(last, us);
                    in.poll(); c.queueInputBuffer(i, 0, n, us, 0); x.advance();
                }
            }
            void end() { if (c != null) { try { c.stop(); } catch (IllegalStateException e) { bad(e); } c.release(); } if (x != null) x.release(); c = null; }
        }
        Exo(String name, AssetFileDescriptor fd) { super(name); this.fd = fd; t = new HandlerThread("playback", -16); t.start(); h = new Handler(t.getLooper()); h.post(() -> { try { a.open(); open(); h.post(tick); } catch (Exception e) { bad(e); } }); }
        void bad(Exception e) { android.util.Log.e("Video", name, e); Video.main.post(() -> st.errors++); dead = true; }
        void open() throws Exception { if (s != null && !dead && v.c == null) v.open(); }
        @Override void surface(Surface n) { h.post(() -> { try { s = n; if (n != null && v.c != null) v.c.setOutputSurface(n); else if (n == null) { v.end(); v.in.clear(); v.out.clear(); v.info.clear(); } else open(); } catch (Exception e) { bad(e); } }); }
        @Override void play(boolean y) { if (y) ran = System.nanoTime(); h.post(() -> { on = y; if (out != null) { if (y) out.play(); else out.pause(); } work(); }); }
        final Runnable tick = new Runnable() { public void run() { if (dead) return; work(); h.postDelayed(this, 10); } };
        final AudioTimestamp ts = new AudioTimestamp();
        /** The place that is heard now, times going on from round to round */
        long pos() { if (out == null || !on || !out.getTimestamp(ts)) return base; return base + ts.framePosition * 1000000 / rate + (System.nanoTime() - ts.nanoTime) / 1000; }
        @Override long heard() { return pos(); }
        void work() {
            if (dead) return;
            try {
                while (!a.out.isEmpty()) {
                    MediaCodec.BufferInfo b = a.info.peek(); int i = a.out.peek();
                    if (out == null) {
                        MediaFormat f = a.c.getOutputFormat(); rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); int n = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT); frame = 2 * n; base = b.presentationTimeUs;
                        out = new AudioTrack(new AudioAttributes.Builder().setUsage(1).setContentType(3).build(), new AudioFormat.Builder().setSampleRate(rate).setEncoding(2).setChannelMask(n == 1 ? 4 : 12).build(), rate / 4 * frame, AudioTrack.MODE_STREAM, 0);
                        if (on) out.play();
                    }
                    ByteBuffer d = a.c.getOutputBuffer(i);
                    if (b.size > 0) { d.position(b.offset); d.limit(b.offset + b.size); int w = out.write(d, b.size, AudioTrack.WRITE_NON_BLOCKING); if (w < 0) throw new Exception("write " + w); wrote += w; b.offset += w; b.size -= w; if (b.size > 0) break; }
                    a.c.releaseOutputBuffer(i, false); a.out.poll(); a.info.poll();
                }
                if (out != null) { int u = out.getUnderrunCount(); if (u != under) { int n = (int) (u - under); under = u; Video.main.post(() -> st.gaps += n); } }
                while (!v.out.isEmpty()) {
                    long us = v.info.peek().presentationTimeUs, now = System.nanoTime();
                    if (!on || out == null) { if (first) { first = false; show(us, now); continue; } break; }
                    long early = us - pos();
                    if (early > 50000) break;
                    first = false;
                    if (early < -30000) { v.c.releaseOutputBuffer(v.out.poll(), false); v.info.poll(); Video.main.post(() -> st.left++); } else show(us, Video.beat(now + early * 1000));
                }
            } catch (Exception e) { bad(e); }
        }
        void show(long us, long ns) { synchronized (shows) { shows.put(ns, us); } v.c.releaseOutputBuffer(v.out.poll(), ns); v.info.poll(); }
        /** The codec says that it is on the surface: for a SurfaceView nobody else tells. */
        void rendered(long us, long ns) { if (!Video.surface) return; synchronized (shows) { for (Map.Entry<Long, Long> e : shows.entrySet()) if (e.getValue() == us) { long due = e.getKey(); shows.headMap(due, true).clear(); boolean run = on; Video.main.post(() -> seen(ns, due, us, 0, run)); return; } } }
        /** A picture is on its way to the screen: which one is it? */
        long updated(long stamp) { long now = System.nanoTime(); synchronized (shows) { Long us = shows.remove(stamp); if (us == null) return -1; int n = shows.headMap(stamp).size(); shows.headMap(stamp).clear(); seen(now, stamp, us, n, ran != 0); return us; } }
        void seen(long now, long due, long us, int over, boolean run) {
            if (!shown) { shown = true; st.first.add((now - asked) / 1e6f); }
            if (!run) return;
            st.seen++; st.gone += over; st.late.add((now - due) / 1e6f);
        }
        @Override void close() {
            if (ran != 0) { st.ran = 1; st.secs = (System.nanoTime() - ran) / 1e9; st.due = st.secs * fps; }
            h.removeCallbacksAndMessages(null);
            h.post(() -> { dead = true; v.end(); a.end(); if (out != null) out.release(); try { fd.close(); } catch (java.io.IOException e) { } t.quitSafely(); });
        }
    }
    static final class Simple extends Clip {
        final MediaPlayer p = new MediaPlayer(); boolean ready, on; int n;
        Simple(String name, AssetFileDescriptor fd) {
            super(name);
            try {
                p.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength()); fd.close(); p.setLooping(true);
                p.setOnPreparedListener(m -> { ready = true; if (m.getVideoWidth() != wide || m.getVideoHeight() != high) { st.wrong++; android.util.Log.e("Video", name + " says that it is " + m.getVideoWidth() + "x" + m.getVideoHeight()); } if (on) m.start(); });
                p.setOnErrorListener((m, a, b) -> { st.errors++; android.util.Log.e("Video", name + ": error " + a + " " + b); return true; });
                p.prepareAsync();
            } catch (Exception e) { st.errors++; android.util.Log.e("Video", name, e); }
        }
        @Override void surface(Surface s) { p.setSurface(s); }
        @Override void play(boolean y) { on = y; if (y) ran = System.nanoTime(); if (ready) if (y) p.start(); else if (p.isPlaying()) p.pause(); }
        @Override long heard() { return p.getCurrentPosition() * 1000L; }
        void updated() { long now = System.nanoTime(); if (!shown) { shown = true; st.first.add((now - asked) / 1e6f); } if (ran != 0) st.seen++; }
        @Override void close() { if (ran != 0) { st.ran = 1; st.secs = (System.nanoTime() - ran) / 1e9; st.due = st.secs * fps; } p.release(); }
    }
}
