package id.tinydroid.suite;

import android.accounts.*;
import android.app.*;
import android.content.*;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.*;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import static id.tinydroid.suite.Suite.eq;

/** Accounts that an app keeps with the account manager, and the service of its own that looks after them. */
final class Logins {
    static final String TYPE = "id.tinydroid.suite.accounts";
    static int tokens;
    static void check(boolean b, String s) { if (!b) throw new IllegalStateException(s); }
    static Bundle who(Account a) { Bundle b = new Bundle(); b.putString(AccountManager.KEY_ACCOUNT_NAME, a.name); b.putString(AccountManager.KEY_ACCOUNT_TYPE, a.type); return b; }
    static Bundle yes(boolean x) { Bundle b = new Bundle(); b.putBoolean(AccountManager.KEY_BOOLEAN_RESULT, x); return b; }
    public static final class Guard extends Service {
        @Override public IBinder onBind(Intent i) {
            return new AbstractAccountAuthenticator(this) {
                public Bundle addAccount(AccountAuthenticatorResponse r, String type, String kind, String[] want, Bundle o) { Bundle b = new Bundle(); b.putParcelable(AccountManager.KEY_INTENT, new Intent(Guard.this, Page.class).putExtra(AccountManager.KEY_ACCOUNT_AUTHENTICATOR_RESPONSE, r).putExtra("name", o.getString("name"))); return b; }
                public Bundle getAuthToken(AccountAuthenticatorResponse r, Account a, String kind, Bundle o) throws NetworkErrorException {
                    // on a thread of the system, not on that of the pages
                    check(Looper.myLooper() != Looper.getMainLooper() && Binder.getCallingUid() == android.os.Process.SYSTEM_UID && o.getInt(AccountManager.KEY_CALLER_UID) == android.os.Process.myUid(), "called by " + Binder.getCallingUid());
                    if (kind.equals("network")) throw new NetworkErrorException("no network"); Bundle b = who(a); b.putString(AccountManager.KEY_AUTHTOKEN, kind + "-" + ++tokens); return b;
                }
                public Bundle confirmCredentials(AccountAuthenticatorResponse r, Account a, Bundle o) { return yes(o.getString(AccountManager.KEY_PASSWORD).equals(AccountManager.get(Guard.this).getPassword(a))); }
                public Bundle editProperties(AccountAuthenticatorResponse r, String type) { throw new UnsupportedOperationException(); }
                public String getAuthTokenLabel(String kind) { return "Permission " + kind; }
                // the answer comes later
                public Bundle updateCredentials(AccountAuthenticatorResponse r, Account a, String kind, Bundle o) { new Thread(() -> { SystemClock.sleep(50); r.onResult(who(a)); }).start(); return null; }
                public Bundle hasFeatures(AccountAuthenticatorResponse r, Account a, String[] f) { return yes(a.name.startsWith(f[0])); }
            }.getIBinder();
        }
    }
    /** Keeps the accounts up to date, and says so. */
    public static final class Sync extends android.app.Service {
        static final LinkedBlockingQueue<String> said = new LinkedBlockingQueue<>();
        @Override public IBinder onBind(Intent i) {
            return new android.content.AbstractThreadedSyncAdapter(this, true) {
                @Override public void onPerformSync(Account a, Bundle x, String auth, android.content.ContentProviderClient c, android.content.SyncResult r) {
                    said.add("sync " + a.name + (x.getBoolean("upload") ? " up" : "") + (x.containsKey("n") ? " " + x.getInt("n") : ""));
                    if (x.getInt("n") == 2) r.stats.numIoExceptions++;
                    if (x.getInt("n") == 3) try { Thread.sleep(20_000); } catch (InterruptedException e) { said.add("interrupted"); }
                }
            }.getSyncAdapterBinder();
        }
    }
    /** What there is to keep up to date: nothing */
    public static final class Content extends android.content.ContentProvider {
        @Override public boolean onCreate() { return true; }
        @Override public android.database.Cursor query(android.net.Uri u, String[] c, String w, String[] a, String o) { return null; }
        @Override public String getType(android.net.Uri u) { return null; }
        @Override public android.net.Uri insert(android.net.Uri u, ContentValues v) { return null; }
        @Override public int delete(android.net.Uri u, String w, String[] a) { return 0; }
        @Override public int update(android.net.Uri u, ContentValues v, String w, String[] a) { return 0; }
    }
    /** Somebody signs in here. */
    public static final class Page extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b); AccountAuthenticatorResponse r = getIntent().getParcelableExtra(AccountManager.KEY_ACCOUNT_AUTHENTICATOR_RESPONSE); Account a = new Account(getIntent().getStringExtra("name"), TYPE);
            r.onRequestContinued(); if (AccountManager.get(this).addAccountExplicitly(a, "x", null)) r.onResult(who(a)); else r.onError(AccountManager.ERROR_CODE_BAD_ARGUMENTS, "there already"); finish();
        }
    }
    /** For tests/away.sh: what is there when the app starts, and one more for the next time */
    public static final class Lasting extends Activity {
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b); AccountManager m = AccountManager.get(this); Account[] l = m.getAccountsByType(TYPE); Log.i("Suite", "accounts: " + l.length + (l.length > 0 ? " " + l[0].name + " " + m.getPassword(l[0]) + " " + m.getUserData(l[0], "number") + " " + m.peekAuthToken(l[0], "lock") : ""));
            Account a = new Account("Lasting There", TYPE); Bundle o = new Bundle(); o.putString("number", "77"); if (m.addAccountExplicitly(a, "pass-w0rd \"\u00e9\"", o)) m.setAuthToken(a, "lock", "t-1"); finish();
        }
    }
    static <T> T soon(AccountManagerFuture<T> f) throws Exception { return f.getResult(5, TimeUnit.SECONDS); }
    /** Who listens hears of a change a little later, and then what there is by that time: before the next one it has to have arrived. */
    static void last(List<String> heard, String s) throws Exception { String l = null; for (int i = 0; i < 300; i++) { synchronized (heard) { l = heard.isEmpty() ? null : heard.get(heard.size() - 1); } if (s.equals(l)) return; Thread.sleep(10); } eq(l, s); }
    static Bundle name(String n) { Bundle b = new Bundle(); b.putString("name", n); return b; }
    static String answer(String got) { Intent i = Phonebook.Request.back; return got + (i == null ? "" : " " + i.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)); }
    /** The page on which somebody chooses an account. `add`: the name of one that comes in */
    static String choose(Suite s, Account now, List<Account> only, String add, String... taps) throws Exception { return answer(Phonebook.ask(s, new Intent(s, Phonebook.Request.class).putExtra("i", AccountManager.newChooseAccountIntent(now, only, new String[] { TYPE }, null, null, null, name(add))), taps)); }
    static void all(Suite s) {
        AccountManager m = AccountManager.get(s); for (Account x : m.getAccountsByType(TYPE)) m.removeAccountExplicitly(x);
        s.test("accounts of an app", () -> {
            List<String> heard = Collections.synchronizedList(new ArrayList<>()); OnAccountsUpdateListener l = a -> { StringBuilder b = new StringBuilder(); for (Account x : a) b.append(x.name).append(' '); heard.add(b.toString().trim()); }; m.addOnAccountsUpdatedListener(l, new Handler(Looper.getMainLooper()), false, new String[] { TYPE });
            Account a = new Account("one", TYPE), o = new Account("person", "com.other"); Bundle b = new Bundle(); b.putString("id", "77"); eq(m.addAccountExplicitly(a, "secret", b), true); eq(m.addAccountExplicitly(a, "other", null), false); last(heard, "one");
            eq(m.getUserData(a, "id"), "77"); eq(m.getUserData(a, "not"), null); eq(m.getPassword(a), "secret"); m.setUserData(a, "id", "78"); m.setUserData(a, "text", "\u00e9 \"\n"); eq(m.getUserData(a, "id") + m.getUserData(a, "text"), "78\u00e9 \"\n"); m.setUserData(a, "id", null); eq(m.getUserData(a, "id"), null);
            m.setAuthToken(a, "x", "t1"); eq(m.peekAuthToken(a, "x"), "t1"); m.invalidateAuthToken(TYPE, "t2"); eq(m.peekAuthToken(a, "x"), "t1"); m.invalidateAuthToken(TYPE, "t1"); eq(m.peekAuthToken(a, "x"), null); m.setAuthToken(a, "x", "t3"); m.setPassword(a, "fresh"); eq(m.getPassword(a) + m.peekAuthToken(a, "x"), "freshnull");
            // others' accounts are not its business
            for (Suite.T t : new Suite.T[] { () -> m.getPassword(o), () -> m.getUserData(o, "x"), () -> m.addAccountExplicitly(o, null, null), () -> m.removeAccountExplicitly(o), () -> m.peekAuthToken(o, "x"), () -> m.setUserData(o, "x", "y") }) try { t.run(); throw new AssertionError("allowed"); } catch (SecurityException e) { } eq(m.getAccountsByType("com.other").length, 0);
            Account[] n = m.getAccounts(); eq(Arrays.asList(n).contains(a), true); boolean there = false; for (AuthenticatorDescription d : m.getAuthenticatorTypes()) there |= d.type.equals(TYPE) && d.packageName.equals(s.getPackageName()) && s.getString(d.labelId).equals(s.getString(R.string.x)); eq(there, true);
            eq(m.getAccountVisibility(a, s.getPackageName()), AccountManager.VISIBILITY_VISIBLE); eq(m.getAccountVisibility(a, "com.other"), AccountManager.VISIBILITY_USER_MANAGED_NOT_VISIBLE); eq(m.setAccountVisibility(a, "com.other", AccountManager.VISIBILITY_VISIBLE), true); eq(m.getAccountVisibility(a, "com.other"), AccountManager.VISIBILITY_VISIBLE); eq(m.getPackagesAndVisibilityForAccount(a).get("com.other"), AccountManager.VISIBILITY_VISIBLE);
            Account d = soon(m.renameAccount(a, "two", null, null)); eq(d.name, "two"); eq(m.getPreviousName(d), "one"); eq(m.getPassword(d), "fresh"); eq(m.getPassword(a), null); eq(m.removeAccountExplicitly(a), false); last(heard, "two"); eq(m.removeAccountExplicitly(d), true); eq(m.getAccountsByType(TYPE).length, 0); last(heard, "");
            m.removeOnAccountsUpdatedListener(l);
        });
        s.test("accounts are kept up to date", () -> {
            String u = "id.tinydroid.suite.content"; Account a = new Account("sync", TYPE); LinkedBlockingQueue<String> said = Sync.said; said.clear(); boolean there = false;
            for (android.content.SyncAdapterType t : ContentResolver.getSyncAdapterTypes()) there |= t.authority.equals(u) && t.accountType.equals(TYPE) && t.supportsUploading() && !t.isUserVisible(); eq(there, true);
            Suite.T quiet = () -> { for (int i = 0; ContentResolver.isSyncActive(a, u) || ContentResolver.isSyncPending(a, u); i++) { eq(i < 300, true); Thread.sleep(10); } };
            // a new account is prepared without a word, and then waits until it is asked
            eq(ContentResolver.getIsSyncable(a, "com.other"), 0); eq(ContentResolver.getIsSyncable(a, u), -1); m.addAccountExplicitly(a, "x", null); for (int i = 0; ContentResolver.getIsSyncable(a, u) != 1; i++) { eq(i < 300, true); Thread.sleep(10); } quiet.run(); eq(said.size(), 0); eq(ContentResolver.getSyncAutomatically(a, u), false);
            Bundle x = new Bundle(); x.putInt("n", 1); ContentResolver.requestSync(a, u, x); quiet.run(); eq(said.size(), 0);
            java.util.concurrent.atomic.AtomicInteger seen = new java.util.concurrent.atomic.AtomicInteger(); Object l = ContentResolver.addStatusChangeListener(ContentResolver.SYNC_OBSERVER_TYPE_ACTIVE | ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS, w -> seen.accumulateAndGet(w, (p, q) -> p | q));
            ContentResolver.setSyncAutomatically(a, u, true); eq(said.poll(5, TimeUnit.SECONDS), "sync sync"); quiet.run(); ContentResolver.requestSync(a, u, x); eq(said.poll(5, TimeUnit.SECONDS), "sync sync 1"); quiet.run(); for (int i = 0; i < 100 && seen.get() != 5; i++) Thread.sleep(10); eq(seen.get(), 5); ContentResolver.removeStatusChangeListener(l);
            // no answer from the other side: once more, but later. One that somebody waits for does not care
            x.putInt("n", 2); ContentResolver.requestSync(a, u, x); eq(said.poll(5, TimeUnit.SECONDS), "sync sync 2"); for (int i = 0; ContentResolver.isSyncActive(a, u); i++) { eq(i < 300, true); Thread.sleep(10); } eq(ContentResolver.isSyncPending(a, u), true); x = new Bundle(); x.putInt("n", 3); x.putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true); ContentResolver.requestSync(a, u, x); eq(said.poll(5, TimeUnit.SECONDS), "sync sync 3");
            eq(ContentResolver.getCurrentSyncs().size(), 1); eq(ContentResolver.getCurrentSyncs().get(0).authority, u); ContentResolver.cancelSync(a, u); eq(said.poll(5, TimeUnit.SECONDS), "interrupted"); quiet.run(); eq(said.size(), 0);
            x = new Bundle(); x.putInt("n", 4); ContentResolver.addPeriodicSync(a, u, x, 7200); ContentResolver.addPeriodicSync(a, u, x, 9000); eq(ContentResolver.getPeriodicSyncs(a, u).size(), 1); eq(ContentResolver.getPeriodicSyncs(a, u).get(0).period, 9000L); ContentResolver.removePeriodicSync(a, u, x); eq(ContentResolver.getPeriodicSyncs(a, u).size(), 0);
            m.removeAccountExplicitly(a); eq(ContentResolver.getSyncAutomatically(a, u), false); eq(ContentResolver.getIsSyncable(a, u), -1); ContentResolver.requestSync(a, u, x); quiet.run(); eq(said.size(), 0);
        });
        s.test("the service behind accounts", () -> {
            Account a = new Account("sari", TYPE); m.addAccountExplicitly(a, "secret", null);
            Bundle t = soon(m.getAuthToken(a, "lock", null, false, null, null)); String k = t.getString(AccountManager.KEY_AUTHTOKEN); eq(k.startsWith("lock-") + t.getString(AccountManager.KEY_ACCOUNT_NAME), "truesari"); eq(m.blockingGetAuthToken(a, "lock", false), k); eq(m.peekAuthToken(a, "lock"), k); m.invalidateAuthToken(TYPE, k); eq(m.blockingGetAuthToken(a, "lock", false).equals(k), false);
            try { soon(m.getAuthToken(a, "network", null, false, null, null)); throw new AssertionError("without a network"); } catch (IOException e) { }
            eq(soon(m.hasFeatures(a, new String[] { "sa" }, null, null)), true); eq(soon(m.hasFeatures(a, new String[] { "su" }, null, null)), false); eq(soon(m.getAccountsByTypeAndFeatures(TYPE, new String[] { "sa" }, null, null)).length, 1); eq(soon(m.getAccountsByTypeAndFeatures(TYPE, new String[] { "su" }, null, null)).length, 0); eq(soon(m.getAccountsByTypeAndFeatures(TYPE, null, null, null)).length, 1); eq(soon(m.getAccountsByTypeAndFeatures("com.other", new String[] { "su" }, null, null)).length, 0);
            Bundle p = new Bundle(); p.putString(AccountManager.KEY_PASSWORD, "secret"); eq(soon(m.confirmCredentials(a, p, null, null, null)).getBoolean(AccountManager.KEY_BOOLEAN_RESULT), true); p.putString(AccountManager.KEY_PASSWORD, "wrong"); eq(soon(m.confirmCredentials(a, p, null, null, null)).getBoolean(AccountManager.KEY_BOOLEAN_RESULT), false);
            eq(soon(m.updateCredentials(a, "lock", null, null, null, null)).getString(AccountManager.KEY_ACCOUNT_NAME), "sari"); try { soon(m.editProperties(TYPE, null, null, null)); throw new AssertionError("no such thing"); } catch (AuthenticatorException | android.accounts.OperationCanceledException e) { }
            try { soon(m.addAccount("com.other", null, null, null, null, null, null)); throw new AssertionError("nobody does that"); } catch (AuthenticatorException e) { }
            // on a page of the app
            Bundle o = new Bundle(); o.putString("name", "budi"); t = soon(m.addAccount(TYPE, null, null, o, s, null, null)); eq(t.getString(AccountManager.KEY_ACCOUNT_NAME) + t.getString(AccountManager.KEY_ACCOUNT_TYPE), "budi" + TYPE); eq(m.getAccountsByType(TYPE).length, 2); o = new Bundle(); o.putString("name", "budi"); t = soon(m.addAccount(TYPE, null, null, o, null, null, null)); eq(((Intent) t.getParcelable(AccountManager.KEY_INTENT)).getComponent().getClassName(), Page.class.getName());
            eq(soon(m.removeAccount(new Account("budi", TYPE), null, null, null)).getBoolean(AccountManager.KEY_BOOLEAN_RESULT), true); eq(soon(m.removeAccount(a, null, null)), true); eq(m.getAccountsByType(TYPE).length, 0);
        });
        s.test("which of the accounts", () -> {
            Account a = new Account("ani", TYPE), b = new Account("budi", TYPE);
            // there is none yet: straight to the page of the app where somebody signs in
            eq(choose(s, null, null, "ani"), "9 -1 ani"); eq(Arrays.asList(m.getAccountsByType(TYPE)), Arrays.asList(a));
            // one of those that are there, nobody, or one more
            m.addAccountExplicitly(b, "x", null); eq(choose(s, null, null, null, "*budi", "OK"), "9 -1 budi"); eq(choose(s, null, null, null, "Cancel"), "9 0"); eq(choose(s, null, null, "citra", "*Add account", "OK"), "9 -1 citra");
            // the one that the app has at the moment is marked; and only those that it allows
            eq(choose(s, b, null, null, "OK"), "9 -1 budi"); eq(choose(s, null, new ArrayList<>(Arrays.asList(b)), null, "OK"), "9 -1 budi");
            // the page of the system for one more
            Intent more = new Intent(android.provider.Settings.ACTION_ADD_ACCOUNT).putExtra(android.provider.Settings.EXTRA_ACCOUNT_TYPES, new String[] { TYPE }).putExtra("addAccountOptions", name("dewi")); eq(more.resolveActivity(s.getPackageManager()) != null, true); eq(answer(Phonebook.ask(s, new Intent(s, Phonebook.Request.class).putExtra("i", more))), "9 -1 dewi"); eq(m.getAccountsByType(TYPE).length, 4);
            // an app that only says which kind it wants: several are there, so somebody is asked
            for (String t : new String[] { "budi", null }) {
                Phonebook.until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1); AccountManagerFuture<Bundle> f = m.getAuthTokenByFeatures(TYPE, "lock", null, s, null, null, null, null);
                if (t == null) { Touch.tap(s, "Cancel"); try { f.getResult(10, TimeUnit.SECONDS); throw new AssertionError("nobody has chosen"); } catch (android.accounts.OperationCanceledException | IllegalStateException e) { } continue; }
                Phonebook.row(s, t); Touch.tap(s, "OK"); Bundle r = f.getResult(10, TimeUnit.SECONDS); eq(r.getString(AccountManager.KEY_ACCOUNT_NAME) + r.getString(AccountManager.KEY_AUTHTOKEN).startsWith("lock-"), "buditrue");
            }
            for (Account x : m.getAccountsByType(TYPE)) if (!x.equals(a)) m.removeAccountExplicitly(x); Bundle r = m.getAuthTokenByFeatures(TYPE, "lock", null, s, null, null, null, null).getResult(10, TimeUnit.SECONDS); eq(r.getString(AccountManager.KEY_ACCOUNT_NAME), "ani"); m.removeAccountExplicitly(a);
        });
        s.test("what is kept about accounts is nobody's business", () -> {
            Account a = new Account("secret", TYPE); m.addAccountExplicitly(a, "x", null); File d = new File("/data/system");
            for (String f : new String[] { "/data/system/app-accounts", "/data/system/../system/app-accounts", "/data//system/./APP-accounts" }) { eq(new File(f).exists(), false); try { new FileInputStream(f).close(); throw new AssertionError(f + " can be read"); } catch (IOException e) { } }
            for (String n : d.list()) eq(n.toLowerCase(Locale.ROOT).startsWith("app-accounts"), false); eq(d.renameTo(new File("/data/local/tmp/x")), false);
            // nor does the system hand it out to somebody who knows how to ask
            Class<?> c = Class.forName("tinydroid.Accounts"); java.lang.reflect.Method v = c.getDeclaredMethod("vault", byte[].class), get = c.getDeclaredMethod("get"); v.setAccessible(true); get.setAccessible(true); eq(v.invoke(null, (Object) null), null); eq(v.invoke(null, (Object) new byte[0]), null);
            // read once more, it is all still there
            java.lang.reflect.Field all = c.getDeclaredField("all"); all.setAccessible(true); all.set(get.invoke(null), null); eq(m.getPassword(a), "x"); m.removeAccountExplicitly(a);
        });
    }
}
