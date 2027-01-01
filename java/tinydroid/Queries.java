// The rules are those of AppsFilter in Android 11 (Apache-2.0), see NOTICE
package tinydroid;

import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ComponentInfo;
import android.content.pm.PackageParser;
import android.content.pm.parsing.*;
import android.content.pm.parsing.result.*;
import android.content.res.*;
import java.io.File;
import java.io.IOException;
import java.util.*;

/** Which others an app for Android 11 sees although it may not see all: those that the <queries> of its manifest ask for, whoever brought it, what it has tests for, and the tests that run in it. */
final class Queries {
    private final Set<String> names = new HashSet<>(), providers = new HashSet<>();
    private final List<Intent> intents = new ArrayList<>();
    /** What was found in the manifests of others, by file, size and time: a new version is looked into again */
    private final Map<String, Boolean> known = Collections.synchronizedMap(new HashMap<>());

    Queries(PackageParser.Package app) {
        for (PackageParser.Instrumentation i : app.instrumentation) names.add(i.info.targetPackage);
        if (Probe.now != null) names.add(Probe.now.name.getPackageName());
        Apps.App me = Apps.find(app.packageName);
        String from = me == null ? null : Apps.from(me);
        if (from != null) names.add(from);
        // a phone does not install an app with a mistake in there. Here it runs, and sees nobody for it
        try { read(app.baseCodePath); } catch (Exception e) { android.util.Log.w("tinydroid", "queries of " + app.packageName + " not read: " + e); }
        names.remove(app.packageName);
    }
    /** The old PackageParser skips them, and the new one would read everything once more: only its method for this part is called, if there is such a part. */
    private void read(String file) throws Exception {
        ParsingPackageImpl p = null;
        try (AssetManager am = new AssetManager.Builder().addApkAssets(ApkAssets.loadFromPath(file)).build(); XmlResourceParser x = am.openXmlResourceParser("AndroidManifest.xml")) {
            for (int t; (t = x.next()) != XmlResourceParser.END_DOCUMENT; ) if (t == XmlResourceParser.START_TAG && x.getDepth() == 2 && x.getName().equals("queries")) {
                if (p == null) p = new ParsingPackageImpl("", file, file, null);
                java.lang.reflect.Method m = ParsingPackageUtils.class.getDeclaredMethod("parseQueries", ParseInput.class, ParsingPackage.class, Resources.class, XmlResourceParser.class);
                m.setAccessible(true);
                ParseResult<?> r = (ParseResult<?>) m.invoke(null, ParseTypeImpl.forDefaultParsing(), p, new Resources(am, null, null), x);
                if (r.isError()) throw new IOException(r.getErrorMessage());
            }
        }
        if (p == null) return;
        names.addAll(p.getQueriesPackages()); providers.addAll(p.getQueriesProviders()); intents.addAll(p.getQueriesIntents());
    }
    /** Most apps ask for nobody: then there is no need to look who is there. */
    boolean nobody() { return names.isEmpty() && providers.isEmpty() && intents.isEmpty(); }
    boolean sees(Apps.App a) {
        if (names.contains(a.pkg)) return true;
        if (providers.isEmpty() && intents.isEmpty()) return false;
        String k = a.file + " " + a.size + " " + a.time;
        Boolean b = known.get(k);
        if (b == null) {
            try { b = finds(new PackageParser().parsePackage(new File(a.file), 0)); } catch (PackageParser.PackageParserException e) { return false; }
            known.put(k, b);
        }
        return b;
    }
    /** Is there something in it that others may use, and that is asked for? Whether it is switched on does not matter. */
    private boolean finds(PackageParser.Package p) {
        for (PackageParser.Provider x : p.providers) if (x.info.exported && x.info.authority != null) for (String s : x.info.authority.split(";")) if (providers.contains(s)) return true;
        for (Intent i : intents) {
            for (PackageParser.Activity x : p.activities) if (takes(x.info, x.intents, i, null)) return true;
            for (PackageParser.Service x : p.services) if (takes(x.info, x.intents, i, null)) return true;
            for (PackageParser.Provider x : p.providers) if (takes(x.info, x.intents, i, null)) return true;
            // to hear what only the system says is nothing that one has for others
            for (PackageParser.Activity x : p.receivers) if (takes(x.info, x.intents, i, null) && takes(x.info, x.intents, i, Pm.get().pkg("android").protectedBroadcasts)) return true;
        }
        return false;
    }
    private static boolean takes(ComponentInfo c, List<? extends IntentFilter> l, Intent i, List<String> not) {
        if (c.exported) for (IntentFilter f : l) if (f.match(i.getAction(), i.getType(), i.getScheme(), i.getData(), i.getCategories(), "tinydroid", true, not) > 0) return true;
        return false;
    }
}
