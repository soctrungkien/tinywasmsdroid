package id.tinydroid.suite;

import android.accounts.*;
import android.content.*;
import android.content.pm.*;
import android.content.pm.PackageManager.NameNotFoundException;
import android.net.Uri;
import android.os.IBinder;
import android.provider.Settings;
import java.lang.reflect.*;
import static id.tinydroid.suite.Suite.eq;

/**
 * There is nothing of Google's here, and nothing that stands in for it: an app that looks for it hears what it hears on a phone without Google. Nor does
 * anybody make up where an app has come from.
 */
final class Google {
    static final String GMS = "com.google.android.gms", SHOP = "com.android.vending", TYPE = "com.google";
    /** Refused, and in the way that apps are prepared for */
    static void no(Class<? extends Throwable> how, Suite.T t) {
        try { t.run(); } catch (Throwable e) { if (how.isInstance(e)) return; throw new AssertionError("not " + how.getSimpleName(), e); }
        throw new AssertionError("no " + how.getSimpleName());
    }
    static boolean bind(Context s, Intent i) {
        ServiceConnection c = new ServiceConnection() { public void onServiceConnected(ComponentName n, IBinder b) { } public void onServiceDisconnected(ComponentName n) { } };
        try { return s.bindService(i, c, Context.BIND_AUTO_CREATE); } finally { s.unbindService(c); }
    }
    static boolean theirs(String n) { return n.equals(SHOP) || n.equals(TYPE) || n.startsWith("com.google."); }
    static void all(Suite s) {
        PackageManager pm = s.getPackageManager();
        String me = s.getPackageName();
        s.test("no package of Google's", () -> {
            for (String p : new String[] { GMS, SHOP, "com.google.android.gsf", "com.google.android.play.games", "com.google.android.webview" }) {
                // the library in apps (isGooglePlayServicesAvailable) begins with the third one for the store, and with the second one for the services: if one of them is not there, it says so
                for (int f : new int[] { 0, PackageManager.GET_SIGNATURES, PackageManager.GET_SIGNATURES | PackageManager.MATCH_UNINSTALLED_PACKAGES, PackageManager.GET_SIGNING_CERTIFICATES | PackageManager.MATCH_DISABLED_COMPONENTS }) no(NameNotFoundException.class, () -> pm.getPackageInfo(p, f));
                no(NameNotFoundException.class, () -> pm.getApplicationInfo(p, PackageManager.MATCH_UNINSTALLED_PACKAGES)); no(NameNotFoundException.class, () -> pm.getPackageUid(p, 0)); no(NameNotFoundException.class, () -> pm.getResourcesForApplication(p)); no(NameNotFoundException.class, () -> pm.getApplicationIcon(p));
                no(NameNotFoundException.class, () -> s.createPackageContext(p, Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY));
                no(IllegalArgumentException.class, () -> pm.getApplicationEnabledSetting(p)); no(IllegalArgumentException.class, () -> pm.getComponentEnabledSetting(new ComponentName(p, p + ".Any")));
                eq(pm.getLaunchIntentForPackage(p), null); eq(pm.checkSignatures(me, p), PackageManager.SIGNATURE_UNKNOWN_PACKAGE); eq(pm.checkPermission("android.permission.INTERNET", p), PackageManager.PERMISSION_DENIED);
            }
            for (PackageInfo p : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)) eq(p.packageName + theirs(p.packageName), p.packageName + false);
            for (ApplicationInfo a : pm.getInstalledApplications(0)) eq(a.packageName + theirs(a.packageName), a.packageName + false);
            for (FeatureInfo f : pm.getSystemAvailableFeatures()) if (f.name != null) eq(f.name + theirs(f.name), f.name + false);
            // and nobody is on the way
            for (PackageInstaller.SessionInfo i : pm.getPackageInstaller().getAllSessions()) eq(theirs(String.valueOf(i.getAppPackageName())), false);
            // what is a package on every phone and part of the system here has not been switched off
            eq(pm.getApplicationEnabledSetting("com.android.providers.downloads"), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT); eq(pm.getApplicationEnabledSetting(me), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT); eq(pm.getComponentEnabledSetting(null), PackageManager.COMPONENT_ENABLED_STATE_DEFAULT); eq(pm.checkSignatures(me, me), PackageManager.SIGNATURE_MATCH);
        });
        s.test("no service of Google's", () -> {
            for (String[] a : new String[][] { { GMS, GMS + ".ads.identifier.service.START" }, { GMS, GMS + ".auth.GOOGLE_SIGN_IN" }, { GMS, GMS + ".auth.api.signin.service.START" }, { GMS, GMS + ".auth.api.identity.service.signin.START" }, { GMS, GMS + ".safetynet.service.START" }, { GMS, GMS + ".games.service.START" }, { GMS, GMS + ".auth.GetToken" }, { GMS, "com.google.android.c2dm.intent.REGISTER" },
                { SHOP, "com.android.vending.billing.InAppBillingService.BIND" }, { SHOP, "com.android.vending.licensing.ILicensingService" }, { SHOP, "com.google.android.finsky.BIND_GET_INSTALL_REFERRER_SERVICE" }, { SHOP, "com.google.android.play.core.integrityservice.BIND_INTEGRITY_SERVICE" }, { SHOP, "com.google.android.play.core.install.BIND_UPDATE_SERVICE" } })
                for (Intent i : new Intent[] { new Intent(a[1]), new Intent(a[1]).setPackage(a[0]), new Intent().setClassName(a[0], a[1]), /* a class that the app has itself, as those that are in both */ new Intent().setClassName(a[0], Logins.Guard.class.getName()), new Intent().setClassName(a[0], Logins.Lasting.class.getName()) }) {
                    eq(pm.resolveService(i, 0), null); eq(pm.queryIntentServices(i, PackageManager.MATCH_ALL).size(), 0); eq(pm.resolveActivity(i, 0), null); eq(pm.queryIntentActivities(i, PackageManager.MATCH_ALL).size(), 0); eq(pm.queryBroadcastReceivers(i, 0).size(), 0);
                    // without the name of a package it is for nobody in particular, and a phone does not take that at all
                    if (i.getPackage() != null || i.getComponent() != null) { eq(bind(s, i), false); eq(s.startService(i), null); }
                    no(ActivityNotFoundException.class, () -> s.startActivity(i));
                }
            for (String n : new String[] { "com.google.android.gsf.gservices", GMS + ".chimera", GMS + ".phenotype" }) { eq(pm.resolveContentProvider(n, 0), null); eq(s.getContentResolver().query(Uri.parse("content://" + n + "/api/x"), null, null, null, null), null); eq(s.getContentResolver().acquireUnstableContentProviderClient(n), null); }
        });
        s.test("no account of Google's", () -> {
            AccountManager m = AccountManager.get(s); Account a = new Account("person@example.test", TYPE);
            eq(m.getAccountsByType(TYPE).length, 0); for (Account x : m.getAccounts()) eq(theirs(x.type), false); for (AuthenticatorDescription d : m.getAuthenticatorTypes()) eq(theirs(d.type), false);
            eq(Logins.soon(m.getAccountsByTypeAndFeatures(TYPE, new String[] { "service_mail" }, null, null)).length, 0);
            no(AuthenticatorException.class, () -> Logins.soon(m.addAccount(TYPE, null, null, null, s, null, null))); no(AuthenticatorException.class, () -> Logins.soon(m.getAuthToken(a, "oauth2:email", null, s, null, null))); no(AuthenticatorException.class, () -> Logins.soon(m.getAuthToken(a, "oauth2:email", null, false, null, null)));
            no(SecurityException.class, () -> m.addAccountExplicitly(a, null, null)); no(SecurityException.class, () -> m.getPassword(a));
            // the page on which somebody chooses one says that there is none, and the app goes on without
            Intent of = AccountManager.newChooseAccountIntent(null, null, new String[] { TYPE }, null, null, null, null), more = new Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, new String[] { TYPE });
            eq(of.resolveActivity(pm) != null, true); eq(Phonebook.ask(s, new Intent(s, Phonebook.Request.class).putExtra("i", of), "OK"), "9 0"); eq(Phonebook.Request.back, null);
            eq(Phonebook.ask(s, new Intent(s, Phonebook.Request.class).putExtra("i", more)), "9 0"); eq(Phonebook.Request.back, null);
        });
        s.test("pages of the Play Store", () -> {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.example"));
            for (String u : new String[] { "market://details?id=org.example", "market://search?q=map", "https://play.google.com/store/apps/details?id=org.example&hl=id" }) eq(new Intent(Intent.ACTION_VIEW, Uri.parse(u)).resolveActivity(pm).getClassName(), "tinydroid.Install");
            // what is meant for that app and no other finds nobody
            for (String p : new String[] { SHOP, "shop.other" }) { Intent x = new Intent(i).setPackage(p); eq(x.resolveActivity(pm), null); no(ActivityNotFoundException.class, () -> s.startActivity(x)); }
            eq(new Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/about")).resolveActivity(pm).getClassName(), "tinydroid.Browser");
            // the page says how it is, and where else the app may be
            Phonebook.Request.got.clear(); s.runOnUiThread(() -> s.startActivity(new Intent(s, Phonebook.Request.class).putExtra("i", i)));
            Phonebook.until(s, () -> Touch.windows().stream().anyMatch(w -> w.hasWindowFocus() && Touch.see(w).startsWith("There is no Play Store here | org.example | "))); String[] see = { "" };
            Phonebook.until(s, () -> { for (android.view.View w : Touch.windows()) if (w.hasWindowFocus()) see[0] = Touch.see(w); return true; }); eq(see[0].endsWith(" | Search on the F-Droid site | Open in the computer's browser | Cancel | "), true);
            Touch.tap(s, "Cancel"); eq(Phonebook.Request.got.poll(10, java.util.concurrent.TimeUnit.SECONDS), "9 0");
        });
        s.test("where an app has come from", () -> {
            // this one was put here by hand: nobody has brought it
            InstallSourceInfo i = pm.getInstallSourceInfo(me); eq(pm.getInstallerPackageName(me), null); eq(i.getInstallingPackageName(), null); eq(i.getInitiatingPackageName(), null); eq(i.getOriginatingPackageName(), null); eq(pm.getInstallerPackageName("android"), null);
            for (String p : new String[] { GMS, SHOP, "org.example.nothing" }) { no(IllegalArgumentException.class, () -> pm.getInstallerPackageName(p)); no(NameNotFoundException.class, () -> pm.getInstallSourceInfo(p)); }
            // and nobody can say so in the name of somebody else
            Field f = PackageInstaller.class.getDeclaredField("mInstaller"); f.setAccessible(true); PackageInstaller q = pm.getPackageInstaller(); Object o = f.get(q);
            Method m = Class.forName("android.content.pm.IPackageInstaller").getMethod("createSession", PackageInstaller.SessionParams.class, String.class, int.class);
            no(SecurityException.class, () -> { try { m.invoke(o, new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL), SHOP, 0); } catch (InvocationTargetException e) { throw (Exception) e.getCause(); } }); eq(q.getMySessions().size(), 0);
        });
        s.test("a number for each app", () -> {
            String x = Settings.Secure.getString(s.getContentResolver(), "android_id");
            eq(x.matches("[0-9a-f]{16}"), true); eq(x.equals("9774d56d682e549c"), false); eq(Settings.Secure.getString(s.getContentResolver(), "android_id"), x);
        });
    }
}
