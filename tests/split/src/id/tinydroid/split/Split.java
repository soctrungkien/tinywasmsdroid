package id.tinydroid.split;

import android.app.Activity;
import android.content.res.*;
import android.os.Bundle;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.nio.channels.FileChannel;
import java.util.*;

/** An app in several parts (see tests/split.sh) that looks whether all of them are there. */
public class Split extends Activity {
    interface T { Object get() throws Throwable; }
    private void test(String name, String want, T t) {
        String s;
        try { s = String.valueOf(t.get()); } catch (Throwable e) { s = e.toString(); }
        Log.i("Split", name + (s.equals(want) ? ": ok" : ": FAILED: " + s + ", not " + want));
    }
    static native int three();
    static native long content(AssetManager m, String name, int how);
    static native int many(AssetManager m, String folder);
    static native long files(String path);
    /** The same as native code makes of a file */
    static long sum(InputStream i) throws IOException { long s = 0; int k; byte[] b = new byte[1000]; try (InputStream x = i) { while ((k = x.read(b)) > 0) for (int j = 0; j < k; j++) s = s * 31 + (b[j] & 255) & 0xffffffffL; } return s; }
    /** What `seq 1 n` prints */
    static long seq(int n) throws IOException { StringBuilder s = new StringBuilder(); for (int i = 1; i <= n; i++) s.append(i).append('\n'); return sum(new ByteArrayInputStream(s.toString().getBytes())); }
    private String part(String name) { for (String s : getApplicationInfo().splitSourceDirs) if (s.endsWith("/split_" + name + ".apk")) return s; return "no part " + name; }
    static long seq0(int n) { try { return seq(n); } catch (IOException e) { return -9; } }
    static final String BIG = "bin/Data/data.unity3d", PACKED = "bin/Data/level0.txt";
    static String read(InputStream i) throws IOException { try (BufferedReader r = new BufferedReader(new InputStreamReader(i))) { return r.readLine(); } }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        test("names of the parts", "[assetpack, config.arm64_v8a, config.in, config.xhdpi, feature]", () -> { String[] s = getPackageManager().getPackageInfo(getPackageName(), 0).splitNames.clone(); Arrays.sort(s); return Arrays.toString(s); });
        test("files of the parts", "5", () -> { int n = 0; for (String s : getApplicationInfo().splitSourceDirs) if (new File(s).length() > 0) n++; return n; });
        test("density", "xhdpi", () -> getString(R.string.screen));
        test("language", "indonesia", () -> getString(R.string.language));
        test("library", "3", () -> { System.loadLibrary("split"); return three(); });
        // the manifest says that they stay in the archive
        test("where it lies", "/config.arm64_v8a.apk!/lib/arm64-v8a/libsplit.so false", () -> { String l = ((dalvik.system.BaseDexClassLoader) getClassLoader()).findLibrary("split"); return l.substring(l.lastIndexOf("/", l.indexOf('!'))).replace("/split_", "/") + " " + new java.io.File(getApplicationInfo().nativeLibraryDir, "libsplit.so").exists(); });
        test("code of a feature", "feature", () -> Class.forName("id.tinydroid.split.Feature").getMethod("word").invoke(null));
        test("assets of a feature", "assetpack", () -> read(getAssets().open("feature.txt")));
        test("activity of a feature", "Feature", () -> getPackageManager().getActivityInfo(new android.content.ComponentName(this, "id.tinydroid.split.Feature"), 0).nonLocalizedLabel);
        test("data", "obb", () -> read(new FileInputStream(new File(getObbDir(), "main.1.id.tinydroid.split.obb"))));
        // ---- the pack of data: every way to it that Java, the engines of games and native code know ----
        long big = seq0(10000), packed = seq0(3000);
        AssetManager m = getAssets();
        test("pack: open", "" + big, () -> sum(m.open(BIG)));
        test("pack: open, packed", "" + packed, () -> sum(m.open(PACKED)));
        test("pack: descriptor", "" + big, () -> { try (AssetFileDescriptor d = m.openFd(BIG)) { return sum(d.createInputStream()); } });
        test("pack: mapped", "" + big, () -> { try (AssetFileDescriptor d = m.openFd(BIG); FileInputStream f = new FileInputStream(d.getFileDescriptor())) { byte[] a = new byte[(int) d.getLength()]; f.getChannel().map(FileChannel.MapMode.READ_ONLY, d.getStartOffset(), a.length).get(a); return sum(new ByteArrayInputStream(a)); } });
        test("pack: packed has no descriptor", "true", () -> { try { m.openFd(PACKED).close(); return "a descriptor"; } catch (FileNotFoundException e) { return e.getMessage().contains("compressed"); } });
        test("one folder of all parts", "[base.txt, data.unity3d, level0.txt]", () -> { String[] l = m.list("bin/Data"); Arrays.sort(l); return Arrays.toString(l); });
        test("top folder of all parts", "true", () -> new HashSet<>(Arrays.asList(m.list(""))).containsAll(Arrays.asList("assetpack.txt", "feature.txt", "bin")));
        test("jar: of a part", "" + big, () -> sum(new URL("jar:file://" + part("assetpack") + "!/assets/" + BIG).openStream()));
        test("jar: of a part, packed", "" + packed, () -> sum(new URL("jar:file://" + part("assetpack") + "!/assets/" + PACKED).openStream()));
        test("zip of a part", "" + big, () -> { try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(part("assetpack"))) { return sum(z.getInputStream(z.getEntry("assets/" + BIG))); } });
        test("class loader: getResource", "" + big, () -> sum(getClassLoader().getResource("assets/" + BIG).openStream()));
        test("class loader: getResourceAsStream", "pak", () -> read(getClassLoader().getResourceAsStream("assets/assetpack.txt")));
        test("class: getResourceAsStream", "assetpack", () -> read(getClass().getResourceAsStream("/assets/feature.txt")));
        test("class loader: getResources", "1", () -> Collections.list(getClassLoader().getResources("assets/assetpack.txt")).size());
        test("another context of the app", "" + big, () -> sum(createPackageContext(getPackageName(), 0).getAssets().open(BIG)));
        test("application", "" + big, () -> sum(getApplication().getAssets().open(BIG)));
        test("resources for the app", "" + big, () -> sum(getPackageManager().getResourcesForApplication(getPackageName()).getAssets().open(BIG)));
        test("another configuration", "" + big, () -> { Configuration c = new Configuration(); c.setLocale(Locale.FRANCE); return sum(createConfigurationContext(c).getAssets().open(BIG)); });
        test("a feature that was added later", "" + big, () -> { AssetManager x = AssetManager.class.newInstance(); AssetManager.class.getMethod("addAssetPath", String.class).invoke(x, part("assetpack")); return sum(x.open(BIG)); });
        test("installed parts by the list of apps", "5", () -> { for (android.content.pm.PackageInfo p : getPackageManager().getInstalledPackages(0)) if (p.packageName.equals(getPackageName())) return p.splitNames.length; return "not there"; });
        test("public folders of the parts", "true", () -> Arrays.equals(getApplicationInfo().splitSourceDirs, getApplicationInfo().splitPublicSourceDirs));
        for (int i = 0; i < 4; i++) { int k = i; test("native: " + new String[] { "read", "block", "descriptor", "mapped" }[i], "" + big, () -> content(m, BIG, k)); }
        for (int i = 0; i < 2; i++) { int k = i; test("native, packed: " + new String[] { "read", "block" }[i], "" + packed, () -> content(m, PACKED, k)); }
        test("native, packed: no descriptor", "-4", () -> content(m, PACKED, 2));
        test("native: folder", "3", () -> many(m, "bin/Data"));
        test("native: the file of a part", "" + 0x04034b50, () -> files(part("assetpack")));
        Log.i("Split", "end");
    }
}
