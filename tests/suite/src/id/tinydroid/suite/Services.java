package id.tinydroid.suite;

import android.app.Service;
import android.content.*;
import android.os.*;
import java.util.Arrays;
import java.util.concurrent.*;

/** A service that says it wants a process of its own, as those of many apps do, and what somebody who binds to it sees. */
public class Services extends Service {
    static final LinkedBlockingQueue<String> log = new LinkedBlockingQueue<>();
    @Override public void onCreate() { log.add("create"); }
    @Override public int onStartCommand(Intent i, int f, int id) { log.add("start " + id); return START_NOT_STICKY; }
    @Override public IBinder onBind(Intent i) { log.add("bind " + i.getAction()); if (i.getAction().equals("nothing")) return null; Binder b = new Binder(); b.attachInterface(null, i.getAction()); return b; }
    @Override public boolean onUnbind(Intent i) { log.add("unbind " + i.getAction()); return i.getAction().equals("again"); }
    @Override public void onRebind(Intent i) { log.add("rebind " + i.getAction()); }
    @Override public void onDestroy() { log.add("destroy"); }

    public static class Broadcasts extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { log.add("news " + i.getStringExtra("content")); } }

    /** One client: what it hears goes into the same list, with its name in front. */
    static class Client implements ServiceConnection {
        final String n; IBinder b; Client(String n) { this.n = n; }
        @Override public void onServiceConnected(ComponentName c, IBinder x) { b = x; try { log.add(n + "+" + x.getInterfaceDescriptor()); } catch (RemoteException e) { } }
        @Override public void onServiceDisconnected(ComponentName c) { log.add(n + "-"); }
        @Override public void onNullBinding(ComponentName c) { log.add(n + "+null"); }
        Client bind(Context c, String action, int flags) { Suite.eq(c.bindService(new Intent(c, Services.class).setAction(action), this, flags), true); return this; }
    }
    static void heard(String... w) throws Exception { for (String x : w) Suite.eq(log.poll(5, TimeUnit.SECONDS), x); Suite.eq(log.poll(30, TimeUnit.MILLISECONDS), null); }

    static void all(Suite s) {
        s.test("service of another process", () -> {
            final int auto = BIND_AUTO_CREATE;
            Suite.eq(s.startService(new Intent(s, Services.class)), new ComponentName(s, Services.class)); heard();
            // each kind of intent has its own answer, and is asked once
            Client a = new Client("a").bind(s, "one", auto); heard("create", "bind one", "a+one");
            Client b = new Client("b").bind(s, "two", auto); heard("bind two", "b+two");
            Client c = new Client("c").bind(s, "one", auto); heard("c+one"); Suite.eq(a.b == c.b, true); Suite.eq(a.b == b.b, false);
            Client d = new Client("d").bind(s, "nothing", auto); heard("bind nothing", "d+null"); s.unbindService(d); heard("unbind nothing");
            s.unbindService(a); heard(); s.unbindService(c); heard("unbind one"); s.unbindService(b); heard("unbind two", "destroy");
            // who does not want to start it waits until somebody else does
            a.bind(s, "one", 0); heard(); b.bind(s, "one", auto); heard("create", "bind one", "a+one", "b+one"); s.unbindService(b); heard("a-", "a+null", "destroy"); s.unbindService(a); heard();
            // it lives on because it was started: the old answer still holds, and it hears of the next client if it wants to
            b.bind(s, "again", auto); heard("create", "bind again", "b+again"); s.startService(new Intent(s, Services.class)); heard("start 1"); s.unbindService(b); heard("unbind again"); a.bind(s, "again", auto); heard("a+again", "rebind again"); Suite.eq(a.b == b.b, true);
            Suite.eq(s.getSystemService(android.app.ActivityManager.class).getRunningServices(9).get(0).service, new ComponentName(s, Services.class)); s.unbindService(a); heard("unbind again"); Suite.eq(s.stopService(new Intent(s, Services.class)), true); heard("destroy"); Suite.eq(s.stopService(new Intent(s, Services.class)), false);
            s.sendBroadcast(new Intent(s, Broadcasts.class).putExtra("content", "arrived")); heard("news arrived");
        });
    }
}
