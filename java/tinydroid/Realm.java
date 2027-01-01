package tinydroid;

import android.app.ActivityManager;
import android.app.ActivityThread;
import android.app.ApplicationLoaders;
import android.app.IApplicationThread;
import android.app.IServiceConnection;
import android.app.LoadedApk;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ProviderInfoList;
import android.content.res.Configuration;
import android.os.*;
import android.util.ArrayMap;
import android.util.Log;
import java.io.FileDescriptor;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.WeakHashMap;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import sun.security.jca.ProviderList;
import sun.security.jca.Providers;

/**
 * A process for services of which an app wants several at once, each in one of its own: the pages of a browser. What they have once in a process they would take from each other
 * in a single one. Each gets a main thread, an Application, classes and native libraries (core/src/realm.rs); the platform and its services are the same for all. What goes from one
 * to another goes through parcels, to threads of whoever is asked, as between two processes.
 */
final class Realm {
    /** By number. The first one is the app itself; as long as nobody needs another one there is none. */
    private static final ArrayList<Realm> all = new ArrayList<>();
    /** The one that is about to begin: null again if nothing came of it */
    private static String next;
    final int n, pid;
    final String name;
    IApplicationThread app;
    private volatile boolean over;
    private boolean ready;
    private ClassLoader loader;
    /** (its main thread knows this only as long as somebody else holds it) */
    private LoadedApk apk;
    private int hands;
    private final ThreadPoolExecutor pool = new ThreadPoolExecutor(0, Integer.MAX_VALUE, 10, TimeUnit.SECONDS, new SynchronousQueue<>(), this::hand);

    private Realm(int n, String name) { this.n = n; this.name = name; pid = pid(n); }

    /** The current thread is the main thread of a new one. The answer is its number. */
    private static native int begin(String name);
    /** Where the current thread is */
    static native int now();
    /** The current thread goes there. The answer is where it was. */
    static native int enter(int n);
    /** Where this was made, -1: it belongs to the system */
    private static native int home(IBinder b);
    static native int pid(int n);
    /** This loads its classes. */
    private static native void own(int n, ClassLoader l);
    /** It is over: what its native code had goes. False: somebody is still in its code */
    private static native boolean clean(int n);

    /** The one for a process of this name, which has begun, but may not have made its Application yet. Null: it fell on the way */
    static Realm of(String name) {
        synchronized (all) {
            if (all.isEmpty()) { Realm a = new Realm(0, Pm.get().app.applicationInfo.processName); a.app = Am.get().app; a.loader = classes(); all.add(a); }
            Realm r = find(name);
            if (r != null) return r;
            next = name;
            new Thread(() -> run(name), name.substring(name.indexOf(':') + 1)).start();
            boolean cut = false;
            while ((r = find(name)) == null && next != null) try { all.wait(); } catch (InterruptedException e) { cut = true; }
            if (cut) Thread.currentThread().interrupt();
            return r;
        }
    }
    private static Realm find(String name) { for (Realm r : all) if (r != null && !r.over && r.name.equals(name)) return r; return null; }
    /** The class loader of the app, also while its Application is being made */
    static ClassLoader classes() { return Boot.thread.getPackageInfoNoCheck(Pm.get().app.applicationInfo, Am.compat()).getClassLoader(); }
    static List<Realm> others() { synchronized (all) { ArrayList<Realm> l = new ArrayList<>(); for (Realm r : all) if (r != null && r.n != 0 && !r.over) l.add(r); return l; } }

    /** The main thread, from its beginning to its end */
    private static void run(String name) {
        int n = begin(name);
        // (what is to be done before a process ends is written down in this)
        try {
            java.lang.reflect.Constructor<Runtime> k = Runtime.class.getDeclaredConstructor();
            k.setAccessible(true);
            java.lang.reflect.Field f = Runtime.class.getDeclaredField("currentRuntime");
            f.setAccessible(true);
            f.set(null, k.newInstance());
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        Looper.prepareMainLooper();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { try { Log.e("AndroidRuntime", "FATAL EXCEPTION: " + t.getName() + "\nProcess: " + name + "\n" + Log.getStackTraceString(e)); } finally { Runtime.getRuntime().halt(10); } });
        try { Boot.attach(n); } catch (Exception e) { throw new RuntimeException(e); }
        Looper.loop();
    }
    /** It has said that it is there, and hears what it is there for. */
    static void attached(IApplicationThread t, int n) throws RemoteException {
        String name = next;
        Realm r = new Realm(n, name);
        Pm pm = Pm.get();
        ApplicationInfo i = pm.getApplicationInfo(pm.app.packageName, 0x400 | 0x80, 0);
        r.app = t;
        r.apk = ActivityThread.currentActivityThread().getPackageInfoNoCheck(i, Am.compat());
        // classes of its own: the platform would give it those that are there
        try {
            java.lang.reflect.Field f = ApplicationLoaders.class.getDeclaredField("mLoaders");
            f.setAccessible(true);
            ArrayMap<String, ClassLoader> m = (ArrayMap<String, ClassLoader>) f.get(ApplicationLoaders.getDefault());
            synchronized (m) {
                ArrayMap<String, ClassLoader> was = new ArrayMap<>(m);
                m.clear();
                try { r.loader = r.apk.getClassLoader(); } finally { m.clear(); m.putAll(was); }
            }
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        own(n, r.loader);
        // the rules of the app for the network are there already, and the platform falls if it finds them when it puts them there: this thread does not see them until then
        Providers.beginThreadProviderList(ProviderList.remove(Providers.getFullProviderList(), "AndroidNSSP"));
        synchronized (all) {
            if (busy++ == 0) {
                Locale l = Locale.getDefault(), show = Locale.getDefault(Locale.Category.DISPLAY), form = Locale.getDefault(Locale.Category.FORMAT);
                TimeZone zone = TimeZone.getDefault();
                StrictMode.VmPolicy strict = StrictMode.getVmPolicy();
                long since = android.os.Process.getStartElapsedRealtime(), up = android.os.Process.getStartUptimeMillis();
                back = () -> {
                    Locale.setDefault(l); Locale.setDefault(Locale.Category.DISPLAY, show); Locale.setDefault(Locale.Category.FORMAT, form);
                    TimeZone.setDefault(zone);
                    StrictMode.setVmPolicy(strict);
                    android.os.Process.setStartTimes(since, up);
                };
            }
        }
        Bundle core = new Bundle();
        core.putString("time_12_24", Boot.hours());
        t.bindApplication(name, i, ProviderInfoList.fromList(new ArrayList<>()), null, null, null, null, null, 0, false, false, false, false, new Configuration(Boot.config()), null, null, core, "unknown", null, null, new long[0]);
        new Handler().post(() -> { Providers.endThreadProviderList(null); r.ready(); });
        Log.i("tinydroid", "process " + name + " (" + r.pid + ") begins");
        synchronized (all) { while (all.size() <= n) all.add(null); all.set(n, r); all.notifyAll(); }
    }
    /** It has set what whoever begins sets for all. The app may have set that in another way: it gets it back when nobody else is about to do so. */
    private void ready() { synchronized (all) { if (ready) return; ready = true; if (--busy == 0) { back.run(); back = null; } } }
    private static Runnable back;
    private static int busy;
    /** Nobody is in it any more. */
    private static void gone(int n) {
        Realm r;
        synchronized (all) { r = n < all.size() ? all.get(n) : null; if (r == null) { next = null; all.notifyAll(); return; } r.over = true; }
        Log.i("tinydroid", "process " + r.name + " (" + r.pid + ") has ended");
        r.ready();
        ArrayList<Far> l = new ArrayList<>();
        synchronized (far) { for (WeakReference<Far> f : far.values()) { Far x = f.get(); if (x != null && x.at == r) l.add(x); } }
        for (Far x : l) x.mourn();
        Am.get().gone(r);
        r.app = null; r.apk = null; r.loader = null;
        clear(n);
    }
    private static void clear(int n) { if (!clean(n)) new Handler(Boot.looper).postDelayed(() -> clear(n), 1000); }

    /** One of those that answer the others */
    private Thread hand(Runnable r) { Thread t = new Thread(() -> { enter(n); r.run(); }, "Binder:" + pid + "_" + Integer.toHexString(++hands).toUpperCase(Locale.ROOT)); t.setContextClassLoader(loader); return t; }

    // ---- from one to another ----
    /** An intent for somebody else. The same names may mean other classes there, so it goes through a parcel. */
    static Intent copy(Intent i) {
        synchronized (all) { if (all.isEmpty()) return new Intent(i); }
        Parcel p = Parcel.obtain();
        try { i.writeToParcel(p, 0); p.setDataPosition(0); return Intent.CREATOR.createFromParcel(p); } finally { p.recycle(); }
    }
    /** A binder as whoever is here sees it */
    static IBinder see(IBinder b) {
        if (b == null) return null;
        synchronized (all) { if (all.isEmpty()) return b; }
        if (b instanceof Far) return ((Far) b).at.n == now() ? ((Far) b).b : b;
        int h = home(b);
        return h < 0 || h == now() ? b : far(b);
    }
    static IServiceConnection see(IServiceConnection c) { IBinder b = c.asBinder(), s = see(b); return s == b ? c : IServiceConnection.Stub.asInterface(s); }

    private static final WeakHashMap<IBinder, WeakReference<Far>> far = new WeakHashMap<>();
    /** What stands for a binder where it is not at home: always the same, for some compare them. Also asked by the runtime, when somebody reads one out of a parcel */
    private static IBinder far(IBinder b) {
        synchronized (far) {
            WeakReference<Far> w = far.get(b);
            Far f = w == null ? null : w.get();
            if (f == null) { Realm at; synchronized (all) { at = all.get(home(b)); } far.put(b, new WeakReference<>(f = new Far(b, at))); }
            return f;
        }
    }
    private static final class Far implements IBinder {
        final IBinder b;
        final Realm at;
        /** Who wants to hear of its end, and from where */
        private final ArrayList<Object[]> mourners = new ArrayList<>();
        /** What nobody waits for is done one after the other. */
        private final ArrayDeque<Runnable> line = new ArrayDeque<>();
        Far(IBinder b, Realm at) { this.b = b; this.at = at; }

        public String getInterfaceDescriptor() throws RemoteException { return b.getInterfaceDescriptor(); }
        public boolean pingBinder() { return !at.over; }
        public boolean isBinderAlive() { return !at.over; }
        public IInterface queryLocalInterface(String d) { return null; }
        public void dump(FileDescriptor f, String[] a) throws RemoteException { }
        public void dumpAsync(FileDescriptor f, String[] a) throws RemoteException { }
        public void shellCommand(FileDescriptor in, FileDescriptor out, FileDescriptor err, String[] a, ShellCallback c, ResultReceiver r) throws RemoteException { r.send(-1, null); }
        public boolean transact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
            if (at.over) throw new DeadObjectException();
            if ((flags & FLAG_ONEWAY) == 0) return new Call(this, code, data, reply, flags).ask();
            Parcel d = Parcel.obtain();
            d.appendFrom(data, 0, data.dataSize());
            synchronized (line) { line.add(() -> { Parcel r = Parcel.obtain(); try { answer(code, d, r, flags); } finally { d.recycle(); r.recycle(); } }); if (line.size() > 1) return true; }
            at.pool.execute(() -> { for (Runnable r; ; ) { synchronized (line) { r = line.peek(); } r.run(); synchronized (line) { line.remove(); if (line.isEmpty()) return; } } });
            return true;
        }
        /** What Binder.execTransact does */
        boolean answer(int code, Parcel data, Parcel reply, int flags) {
            try { return b.transact(code, data, reply, flags); } catch (RemoteException | RuntimeException e) {
                if ((flags & FLAG_ONEWAY) != 0) { Log.w("Binder", "Caught a RuntimeException from the binder stub implementation.", e); return true; }
                if (reply == null) return true;
                reply.setDataSize(0);
                reply.setDataPosition(0);
                try { reply.writeException(e); } catch (RuntimeException x) { Log.e("JavaBinder", "*** Uncaught remote exception!  (Exceptions are not yet supported across processes.)", x); return false; }
                reply.setDataPosition(0);
                return true;
            }
        }
        public void linkToDeath(DeathRecipient r, int flags) throws RemoteException { synchronized (mourners) { if (!at.over) { mourners.add(new Object[] { r, now() }); return; } } throw new DeadObjectException(); }
        public boolean unlinkToDeath(DeathRecipient r, int flags) {
            synchronized (mourners) { for (Object[] m : mourners) if (m[0] == r) { mourners.remove(m); return !at.over; } }
            if (at.over) return false;
            throw new java.util.NoSuchElementException("Death link does not exist");
        }
        void mourn() {
            ArrayList<Object[]> l;
            synchronized (mourners) { l = new ArrayList<>(mourners); mourners.clear(); }
            for (Object[] m : l) { Realm r; synchronized (all) { r = all.get((int) m[1]); } if (!r.over) r.pool.execute(((DeathRecipient) m[0])::binderDied); }
        }
    }

    /** What the current thread does for somebody who waits */
    private static final ThreadLocal<Call> doing = new ThreadLocal<>();
    /** A thread waits for an answer. What it is asked itself meanwhile, by those who work for it, it does itself, as on a phone: it may have a lock that this takes. */
    private static final class Call implements Runnable {
        private final Far to; private final int code, flags, from = now(); private final Parcel data, reply; private final Call above = doing.get();
        private boolean done, ok; private Call back;
        Call(Far to, int code, Parcel data, Parcel reply, int flags) { this.to = to; this.code = code; this.data = data; this.reply = reply; this.flags = flags; }
        public void run() {
            Call was = doing.get();
            doing.set(this);
            boolean y = false;
            try { y = to.answer(code, data, reply, flags); } finally { doing.set(was); synchronized (this) { ok = y; done = true; notifyAll(); } }
        }
        boolean ask() throws RemoteException {
            Call c = above;
            while (c != null && c.from != to.at.n) c = c.above;
            if (c == null) to.at.pool.execute(this); else synchronized (c) { c.back = this; c.notifyAll(); }
            boolean cut = false;
            try {
                for (; ; ) {
                    Call b;
                    synchronized (this) {
                        if (done) return ok;
                        if (to.at.over) throw new DeadObjectException();
                        b = back; back = null;
                        if (b == null) try { wait(500); } catch (InterruptedException e) { cut = true; }
                    }
                    if (b != null) b.run();
                }
            } finally { if (cut) Thread.currentThread().interrupt(); }
        }
    }

    /** For ActivityManager.getRunningAppProcesses */
    ActivityManager.RunningAppProcessInfo info() { ActivityManager.RunningAppProcessInfo i = new ActivityManager.RunningAppProcessInfo(name, pid, new String[] { Pm.get().app.packageName }); i.uid = Pm.UID; i.importance = ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE; return i; }
}
