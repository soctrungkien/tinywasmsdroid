package id.tinydroid.suite;

import android.Manifest.permission;
import android.app.*;
import android.app.role.RoleManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.*;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.*;
import android.provider.ContactsContract.Contacts;
import android.provider.ContactsContract.*;
import android.provider.ContactsContract.CommonDataKinds.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Contacts, calendars, calls and messages: what apps write there, and who may. */
class Phonebook {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    /** Asks for permissions, or for a role */
    public static class Request extends Activity { static Intent back;
        static volatile Uri uri;
        static final LinkedBlockingQueue<String> got = new LinkedBlockingQueue<>();
        @Override protected void onCreate(Bundle b) {
            super.onCreate(b);
            String[] p = getIntent().getStringArrayExtra("p");
            if (b != null) return;
            if (getIntent().hasExtra("i")) startActivityForResult(getIntent().getParcelableExtra("i"), 9); else if (p != null) requestPermissions(p, 7); else startActivityForResult(getSystemService(RoleManager.class).createRequestRoleIntent(getIntent().getStringExtra("r")), 8);
        }
        @Override public void onRequestPermissionsResult(int c, String[] n, int[] g) { got.add(c + Arrays.toString(g)); finish(); }
        @Override protected void onActivityResult(int c, int r, Intent i) { back = i; uri = i == null ? null : i.getData(); got.add(c + " " + r); finish(); }
    }
    // the parts that an app for messages has to have
    public static class Arrived extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { } }
    public static class ArrivedMms extends Arrived { }
    public static class Answer extends Service { @Override public android.os.IBinder onBind(Intent i) { return null; } }
    public static class Screen extends Activity { static Screen now; static int keys; @Override public void onBackPressed() { keys++; super.onBackPressed(); } @Override protected void onCreate(Bundle b) { super.onCreate(b); now = this; } }
    /** Waits until something is so, asked on the main thread. */
    static void until(Suite s, java.util.concurrent.Callable<Boolean> c) throws Exception { for (int i = 0; i < 300; i++) { FutureTask<Boolean> f = new FutureTask<>(c); s.runOnUiThread(f); if (f.get()) return; Thread.sleep(15); } throw new AssertionError("waited for nothing"); }
    static Paint color(int c) { Paint p = new Paint(); p.setColor(c); return p; }
    /** Touches the line of a list with this text. */
    static void row(Suite s, String t) throws Exception {
        until(s, () -> {
            for (android.view.View w : Touch.windows()) for (android.view.View v = Touch.find(w, t); v != null; v = v.getParent() instanceof android.view.View ? (android.view.View) v.getParent() : null)
                if (v.getParent() instanceof android.widget.AdapterView) { android.widget.AdapterView<?> l = (android.widget.AdapterView<?>) v.getParent(); int k = l.getPositionForView(v); return l.performItemClick(v, k, l.getItemIdAtPosition(k)); }
            return false;
        });
    }
    static String ask(Suite s, Intent i, String... taps) throws Exception {
        // the window of the last question has to be gone, or its buttons are touched
        until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1);
        Request.got.clear(); s.runOnUiThread(() -> s.startActivity(i)); for (String t : taps) if (t.startsWith("*")) row(s, t.substring(1)); else Touch.tap(s, t); return Request.got.poll(10, TimeUnit.SECONDS); }
    static Intent want(Suite s, String... p) { return new Intent(s, Request.class).putExtra("p", p); }
    /** Every row, columns with a comma, rows with a line in between */
    static String all(Suite s, Uri u, String cols, String sel, String sort, String... args) {
        StringBuilder o = new StringBuilder();
        try (Cursor c = s.getContentResolver().query(u, cols.split(" "), sel, args.length == 0 ? null : args, sort)) { while (c.moveToNext()) { if (o.length() > 0) o.append('|'); for (int i = 0; i < c.getColumnCount(); i++) o.append(i > 0 ? "," : "").append(c.getString(i)); } }
        return o.toString();
    }
    static ContentValues of(Object... kv) { ContentValues v = new ContentValues(); for (int i = 0; i < kv.length; i += 2) if (kv[i + 1] instanceof byte[]) v.put((String) kv[i], (byte[]) kv[i + 1]); else if (kv[i + 1] == null) v.putNull((String) kv[i]); else if (kv[i + 1] instanceof Long) v.put((String) kv[i], (Long) kv[i + 1]); else if (kv[i + 1] instanceof Integer) v.put((String) kv[i], (Integer) kv[i + 1]); else v.put((String) kv[i], kv[i + 1].toString()); return v; }
    static long time(String zone, int... t) { Calendar c = Calendar.getInstance(TimeZone.getTimeZone(zone)); c.clear(); c.set(t[0], t[1] - 1, t[2], t.length > 3 ? t[3] : 0, t.length > 4 ? t[4] : 0); return c.getTimeInMillis(); }

    interface Times { String of(long id, long a, long b); }
    static void all(Suite s) {
        ContentResolver r = s.getContentResolver();
        // our pages run in the process of the app, but its rules for the network stay (res/xml/network.xml): the page of another package ended it, or left it without them
        s.test("network rules beside a page of the system", () -> {
            Request.got.clear(); s.runOnUiThread(() -> s.startActivity(new Intent(s, Request.class).putExtra("i", new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"))));
            until(s, () -> Touch.windows().stream().anyMatch(w -> w.hasWindowFocus() && Touch.see(w).contains("Choose a file"))); new Instrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            eq(Request.got.poll(10, TimeUnit.SECONDS), "9 0");
            Object c = Class.forName("android.security.net.config.ApplicationConfig").getMethod("getDefaultInstance").invoke(null);
            eq(c.getClass().getMethod("isCleartextTrafficPermitted", String.class).invoke(c, "safe.example.test"), false); eq(c.getClass().getMethod("isCleartextTrafficPermitted", String.class).invoke(c, "example.test"), true);
        });
        s.test("who hides the status bar", () -> {
            int bars = android.view.WindowInsets.Type.statusBars(); android.view.View v = s.getWindow().getDecorView(); until(s, () -> s.hasWindowFocus() && v.getRootWindowInsets() != null);
            until(s, () -> v.getRootWindowInsets().isVisible(bars)); s.runOnUiThread(() -> v.getWindowInsetsController().hide(bars)); until(s, () -> !v.getRootWindowInsets().isVisible(bars) && v.getRootWindowInsets().getInsets(bars).top == 0);
            // the one above it has its own bar, whatever this one wants, and this one has none again when it is gone
            s.runOnUiThread(() -> s.startActivity(new Intent(s, Screen.class))); until(s, () -> Screen.now != null && Screen.now.hasWindowFocus() && Screen.now.getWindow().getDecorView().getRootWindowInsets().isVisible(bars));
            Thread.sleep(300); until(s, () -> Screen.now.getWindow().getDecorView().getRootWindowInsets().isVisible(bars)); s.runOnUiThread(() -> Screen.now.finish()); until(s, () -> s.hasWindowFocus() && !v.getRootWindowInsets().isVisible(bars));
            s.runOnUiThread(() -> v.getWindowInsetsController().show(bars)); until(s, () -> v.getRootWindowInsets().isVisible(bars) && v.getRootWindowInsets().getInsets(bars).top > 0);
        });
        s.test("a key that comes before the page", () -> {
            until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1); Screen.now = null; Screen.keys = 0;
            java.lang.reflect.Method m = Class.forName("tinydroid.Wm").getDeclaredMethod("input", int.class, float.class, float.class, long.class, int.class, int.class); m.setAccessible(true);
            // back, before the page that somebody has asked for is there: it waits for that and does not touch the one below
            s.runOnUiThread(() -> { s.startActivity(new Intent(s, Screen.class)); for (int a = 0; a < 2; a++) try { m.invoke(null, a, 0f, 0f, System.nanoTime(), 4, 0); } catch (ReflectiveOperationException e) { android.util.Log.e("Suite", "key", e); } });
            until(s, () -> Screen.now != null && Screen.now.isDestroyed()); eq(Screen.keys, 1); eq(s.isFinishing(), false); until(s, () -> s.hasWindowFocus());
        });
        s.test("a part of a picture", () -> {
            // red, green, blue: the middle is green
            Bitmap b = Bitmap.createBitmap(300, 100, Bitmap.Config.ARGB_8888); for (int i = 0; i < 3; i++) new Canvas(b).drawRect(i * 100, 0, i * 100 + 100, 100, color(new int[] { 0xffff0000, 0xff00ff00, 0xff0000ff }[i]));
            Uri from = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, of("_display_name", "cut.png", "mime_type", "image/png")), to = r.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, of("_display_name", "results.png", "mime_type", "image/png"));
            try (OutputStream o = r.openOutputStream(from)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
            Intent i = new Intent("com.android.camera.action.CROP").setDataAndType(from, "image/*").putExtra("aspectX", 1).putExtra("aspectY", 1).putExtra("outputX", 50).putExtra("outputY", 50).putExtra("outputFormat", "PNG").putExtra(MediaStore.EXTRA_OUTPUT, to);
            eq(i.resolveActivity(s.getPackageManager()) != null, true); eq(ask(s, new Intent(s, Request.class).putExtra("i", i), "Cancel"), "9 0"); eq(ask(s, new Intent(s, Request.class).putExtra("i", i), "Done"), "9 -1");
            try (InputStream n = r.openInputStream(to)) { Bitmap c = BitmapFactory.decodeStream(n); eq(c.getWidth() + "x" + c.getHeight(), "50x50"); for (int k : new int[] { 3, 25, 46 }) { int x = c.getPixel(k, 25); if (Color.green(x) < 240 || Color.red(x) > 15 || Color.blue(x) > 15) throw new AssertionError(k + ": " + Integer.toHexString(x)); } }
            r.delete(from, null, null); r.delete(to, null, null);
        });
        s.test("a certificate to log in with", () -> {
            // there is none; whoever asks is told so, and does not wait
            LinkedBlockingQueue<String> got = new LinkedBlockingQueue<>();
            until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1);
            s.runOnUiThread(() -> android.security.KeyChain.choosePrivateKeyAlias(s, a -> got.add("" + a), null, null, null, -1, null));
            Touch.tap(s, "OK"); eq(got.poll(10, TimeUnit.SECONDS), "null"); until(s, () -> s.hasWindowFocus());
        });
        // an app may ask for an account of any kind; that there is none is no reason to end it
        s.test("which account", () -> eq(ask(s, new Intent(s, Request.class).putExtra("i", android.accounts.AccountManager.newChooseAccountIntent(null, null, new String[] { "id.tinydroid.nobody" }, null, null, null, null)), "OK"), "9 0"));
        s.test("which sound", () -> {
            Intent i = new Intent(s, Request.class).putExtra("i", new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER).putExtra("android.intent.extra.ringtone.TYPE", android.media.RingtoneManager.TYPE_NOTIFICATION));
            eq(ask(s, i, "Cancel"), "9 0"); eq(ask(s, i, "*Default sound", "OK"), "9 -1"); eq(Request.back.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI), android.provider.Settings.System.DEFAULT_NOTIFICATION_URI);
            // none is an answer, too
            eq(ask(s, i, "*Silent", "OK"), "9 -1"); eq(Request.back.hasExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI), true); eq(Request.back.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI) == null, true);
        });
        s.test("permissions are asked for", () -> {
            try { r.query(Contacts.CONTENT_URI, null, null, null, null); eq(1, 2); } catch (SecurityException e) { eq(e.getMessage().contains("android.permission.READ_CONTACTS"), true); }
            // there is no camera, so nobody is asked about it
            eq(ask(s, want(s, permission.CAMERA)), "7[-1]");
            eq(s.shouldShowRequestPermissionRationale(permission.READ_CONTACTS), false);
            eq(ask(s, want(s, permission.READ_CONTACTS), "Don't allow"), "7[-1]"); eq(s.shouldShowRequestPermissionRationale(permission.READ_CONTACTS), true);
            eq(ask(s, want(s, permission.READ_CONTACTS, permission.READ_CALENDAR), "Allow", "Allow"), "7[0, 0]");
            eq(s.checkSelfPermission(permission.READ_CONTACTS), PackageManager.PERMISSION_GRANTED); eq(s.shouldShowRequestPermissionRationale(permission.READ_CONTACTS), false);
            // the other one of the same group, without a question
            eq(ask(s, want(s, permission.WRITE_CONTACTS, permission.WRITE_CALENDAR)), "7[0, 0]");
            // after the second time nobody asks any more
            eq(ask(s, want(s, permission.READ_CALL_LOG), "Don't allow"), "7[-1]"); eq(ask(s, want(s, permission.READ_CALL_LOG), "Don't allow"), "7[-1]"); eq(ask(s, want(s, permission.READ_CALL_LOG)), "7[-1]"); eq(s.shouldShowRequestPermissionRationale(permission.READ_CALL_LOG), false);
        });
        s.test("contacts", () -> {
            eq(all(s, Contacts.CONTENT_URI, "_id", null, null), "");
            CountDownLatch heard = new CountDownLatch(1); ContentObserver o = new ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) { @Override public void onChange(boolean self) { heard.countDown(); } };
            r.registerContentObserver(Contacts.CONTENT_URI, true, o);
            ArrayList<ContentProviderOperation> l = new ArrayList<>();
            l.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_NAME, null).withValue(RawContacts.ACCOUNT_TYPE, null).build());
            l.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0).withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.GIVEN_NAME, "Siti").withValue(StructuredName.FAMILY_NAME, "Aminah").build());
            l.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0).withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, "0812-0000-1111").withValue(Phone.TYPE, Phone.TYPE_MOBILE).build());
            l.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0).withValue(Data.MIMETYPE, Email.CONTENT_ITEM_TYPE).withValue(Email.ADDRESS, "siti@example.com").withValue(Email.TYPE, Email.TYPE_HOME).build());
            ContentProviderResult[] x = r.applyBatch(ContactsContract.AUTHORITY, l); eq(x.length, 4); long raw = ContentUris.parseId(x[0].uri);
            eq(heard.await(5, TimeUnit.SECONDS), true); r.unregisterContentObserver(o);
            eq(all(s, Contacts.CONTENT_URI, "display_name display_name_alt has_phone_number starred phonebook_label", null, Contacts.DISPLAY_NAME + " COLLATE LOCALIZED ASC"), "Siti Aminah,Aminah, Siti,1,0,S");
            long id = Long.parseLong(all(s, Contacts.CONTENT_URI, "_id", null, null)); String key = all(s, Contacts.CONTENT_URI, "lookup", null, null);
            eq(all(s, Phone.CONTENT_URI, "contact_id display_name data1 data2", Phone.TYPE + "=? AND " + Phone.CONTACT_ID + "=" + id, null, "2"), id + ",Siti Aminah,0812-0000-1111,2");
            eq(all(s, Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, "+6281200001111"), "display_name number", null, null), "Siti Aminah,0812-0000-1111"); eq(all(s, Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, "081234567890"), "display_name", null, null), "");
            eq(all(s, Uri.withAppendedPath(Contacts.CONTENT_FILTER_URI, "ami"), "_id", null, null), "" + id); eq(all(s, Uri.withAppendedPath(Contacts.CONTENT_FILTER_URI, "minah"), "_id", null, null), ""); eq(all(s, Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, "0812"), "contact_id", null, null), "" + id);
            eq(Contacts.lookupContact(r, Contacts.getLookupUri(id, key)), Uri.withAppendedPath(Contacts.CONTENT_URI, "" + id).buildUpon().build());
            eq(r.update(ContentUris.withAppendedId(Contacts.CONTENT_URI, id), of(Contacts.STARRED, 1), null, null), 1); eq(all(s, Contacts.CONTENT_URI, "starred", "starred=?", null, "1"), "1");
            eq(r.update(Data.CONTENT_URI, of(StructuredName.DISPLAY_NAME, "Budi Setia Santoso"), Data.RAW_CONTACT_ID + "=? AND " + Data.MIMETYPE + "=?", new String[] { "" + raw, StructuredName.CONTENT_ITEM_TYPE }), 1);
            eq(all(s, Data.CONTENT_URI, "data1 data2 data5 data3", "mimetype='" + StructuredName.CONTENT_ITEM_TYPE + "'", null), "Budi Setia Santoso,Budi,Setia,Santoso"); eq(all(s, RawContacts.CONTENT_URI, "display_name dirty", null, null), "Budi Setia Santoso,1");
            // a picture, big and small
            Bitmap b = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888); b.eraseColor(0xff2060a0); ByteArrayOutputStream p = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, p);
            try (OutputStream w = r.openAssetFileDescriptor(Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), RawContacts.DisplayPhoto.CONTENT_DIRECTORY), "rw").createOutputStream()) { w.write(p.toByteArray()); }
            String big = "null"; for (int i = 0; i < 100 && big.equals("null"); i++) { Thread.sleep(30); big = all(s, Contacts.CONTENT_URI, "photo_uri", null, null); }
            try (InputStream i = r.openInputStream(Uri.parse(big))) { Bitmap q = BitmapFactory.decodeStream(i); eq(q.getWidth() + "x" + q.getHeight(), "720x360"); }
            try (InputStream i = Contacts.openContactPhotoInputStream(r, ContentUris.withAppendedId(Contacts.CONTENT_URI, id))) { Bitmap q = BitmapFactory.decodeStream(i); eq(q.getWidth() + "x" + q.getHeight(), "96x48"); }
            // written while others change contacts, too: it is still there after that
            CountDownLatch end = new CountDownLatch(1); Thread other = new Thread(() -> { while (end.getCount() > 0) r.update(Data.CONTENT_URI, of(Data.IS_PRIMARY, true), Data.MIMETYPE + "=?", new String[] { Photo.CONTENT_ITEM_TYPE }); }); other.start();
            for (int k = 0; k < 6; k++) { String old = big; try (OutputStream w = r.openAssetFileDescriptor(Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), RawContacts.DisplayPhoto.CONTENT_DIRECTORY), "rw").createOutputStream()) { w.write(p.toByteArray()); } for (int i = 0; i < 200 && big.equals(old); i++) { Thread.sleep(10); big = all(s, Contacts.CONTENT_URI, "photo_uri", null, null); } eq(big.equals(old), false); r.openInputStream(Uri.parse(big)).close(); }
            end.countDown(); other.join();
            // an activity from long ago lets the framework look after its cursor
            for (Uri u : new Uri[] { Contacts.CONTENT_URI, MediaStore.Audio.Media.INTERNAL_CONTENT_URI, MediaStore.Files.getContentUri("external") }) { Cursor c = r.query(u, null, null, null, null); int n = c.getCount(); c.deactivate(); eq(c.requery(), true); eq(c.getCount(), n); eq(c.moveToFirst(), n > 0); if (n > 0) eq(c.getString(c.getColumnIndexOrThrow("_id")) != null, true); c.close(); eq(c.requery(), false); }
            eq(new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ALARM).build().getVolumeControlStream(), android.media.AudioManager.STREAM_ALARM);
            // somebody picks one of them
            Request.uri = null; eq(ask(s, new Intent(s, Request.class).putExtra("i", new Intent(Intent.ACTION_PICK, Phone.CONTENT_URI)), "*Budi Setia Santoso\n0812-0000-1111"), "9 -1"); eq(all(s, Request.uri, "data1 display_name", null, null), "0812-0000-1111,Budi Setia Santoso");
            Request.uri = null; eq(ask(s, new Intent(s, Request.class).putExtra("i", new Intent(Intent.ACTION_PICK).setType(Contacts.CONTENT_TYPE)), "*Budi Setia Santoso"), "9 -1"); eq(all(s, Request.uri, "_id", null, null), "" + id);
            // groups
            long g = ContentUris.parseId(r.insert(Groups.CONTENT_URI, of(Groups.TITLE, "Family"))); r.insert(Data.CONTENT_URI, of(Data.RAW_CONTACT_ID, raw, Data.MIMETYPE, GroupMembership.CONTENT_ITEM_TYPE, GroupMembership.GROUP_ROW_ID, g));
            eq(all(s, Groups.CONTENT_SUMMARY_URI, "title summ_count summ_phones", null, null), "Family,1,1"); eq(all(s, Data.CONTENT_URI, "contact_id", Data.MIMETYPE + "=? AND data1=?", null, GroupMembership.CONTENT_ITEM_TYPE, "" + g), "" + id);
            // two that are one, and a batch that fails leaves nothing
            long two = ContentUris.parseId(r.insert(RawContacts.CONTENT_URI, of(RawContacts.ACCOUNT_NAME, "me", RawContacts.ACCOUNT_TYPE, "example"))); eq(all(s, Contacts.CONTENT_URI, "count(*)", null, null), "2");
            r.update(AggregationExceptions.CONTENT_URI, of(AggregationExceptions.TYPE, AggregationExceptions.TYPE_KEEP_TOGETHER, AggregationExceptions.RAW_CONTACT_ID1, raw, AggregationExceptions.RAW_CONTACT_ID2, two), null, null); eq(all(s, Contacts.CONTENT_URI, "_id", null, null), "" + id);
            l.clear(); l.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.STARRED, 1).build()); l.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).build());
            try { r.applyBatch(ContactsContract.AUTHORITY, l); eq(1, 2); } catch (IllegalArgumentException e) { } eq(all(s, RawContacts.CONTENT_URI, "count(*)", null, null), "2");
            try (InputStream i = r.openInputStream(Uri.withAppendedPath(Contacts.CONTENT_VCARD_URI, key))) { String v = new String(Suite.all(i), "UTF-8"); eq(v.contains("FN:Budi Setia Santoso\r\n") && v.contains("TEL;TYPE=CELL:0812-0000-1111\r\n") && v.contains("N:Santoso;Budi;Setia;;\r\n"), true); }
            // many: more than one window of the cursor holds
            char[] many = new char[4000]; Arrays.fill(many, 'x'); ContentValues[] v = new ContentValues[800]; for (int i = 0; i < v.length; i++) v[i] = of(Data.RAW_CONTACT_ID, raw, Data.MIMETYPE, Note.CONTENT_ITEM_TYPE, Note.NOTE, i + new String(many)); long began = System.nanoTime(); eq(r.bulkInsert(Data.CONTENT_URI, v), 800); Suite.within(began, 2000, "800 rows");
            try (Cursor c = r.query(Data.CONTENT_URI, new String[] { "data1" }, Data.MIMETYPE + "=?", new String[] { Note.CONTENT_ITEM_TYPE }, "_id")) { int n = 0; while (c.moveToNext()) eq(c.getString(0).startsWith(n++ + "x"), true); eq(n, 800); }
            // the one of an account waits for it, the other one is gone
            eq(r.delete(ContentUris.withAppendedId(Contacts.CONTENT_URI, id), null, null), 1); eq(all(s, Contacts.CONTENT_URI, "_id", null, null), ""); eq(all(s, RawContacts.CONTENT_URI, "_id deleted contact_id", null, null), two + ",1,null"); eq(all(s, Data.CONTENT_URI, "count(*)", null, null), "0");
            eq(r.delete(RawContacts.CONTENT_URI.buildUpon().appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true").build(), null, null), 1); eq(all(s, RawContacts.CONTENT_URI, "_id", null, null), "");
        });
        s.test("calendar", () -> {
            Uri as = CalendarContract.Calendars.CONTENT_URI.buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true").appendQueryParameter("account_name", "me").appendQueryParameter("account_type", CalendarContract.ACCOUNT_TYPE_LOCAL).build();
            eq(all(s, CalendarContract.Calendars.CONTENT_URI, "_id", null, null), "");
            long cal = ContentUris.parseId(r.insert(as, of("calendar_displayName", "Home", "calendar_color", 0xff00aa00, "calendar_access_level", 700, "ownerAccount", "me", "visible", 1)));
            eq(all(s, CalendarContract.Calendars.CONTENT_URI, "calendar_displayName account_name account_type", "visible=?", null, "1"), "Home,me,LOCAL");
            try { r.insert(CalendarContract.Events.CONTENT_URI, of("title", "x")); eq(1, 2); } catch (IllegalArgumentException e) { }
            String z = "Asia/Jakarta"; long at = time(z, 2027, 1, 4, 9), end = time(z, 2027, 12, 31);
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MMdd.HH", Locale.US); f.setTimeZone(TimeZone.getTimeZone(z));
            Times when = (id, a, b) -> { StringBuilder o = new StringBuilder(); try (Cursor c = CalendarContract.Instances.query(r, new String[] { "event_id", "begin", "end", "title" }, a, b)) { while (c.moveToNext()) if (c.getLong(0) == id) o.append(o.length() > 0 ? " " : "").append(f.format(new Date(c.getLong(1)))); } return o.toString(); };
            // a working week, twice a month and so on: the first time always counts
            String[] rules = { "FREQ=WEEKLY;BYDAY=MO,WE;COUNT=5", "0104.09 0106.09 0111.09 0113.09 0118.09", "FREQ=DAILY;INTERVAL=10;UNTIL=20270125T020000Z", "0104.09 0114.09 0124.09", "FREQ=MONTHLY;BYDAY=-1FR;COUNT=4", "0104.09 0129.09 0226.09 0326.09", "FREQ=MONTHLY;BYMONTHDAY=-1,15;COUNT=4", "0104.09 0115.09 0131.09 0215.09", "FREQ=WEEKLY;INTERVAL=2;BYDAY=SU,MO;WKST=SU;COUNT=4", "0104.09 0117.09 0118.09 0131.09", "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1;COUNT=3", "0104.09 0129.09 0226.09", "FREQ=YEARLY;BYMONTH=3,5;COUNT=3", "0104.09 0304.09 0504.09" };
            for (int i = 0; i < rules.length; i += 2) { Uri u = r.insert(CalendarContract.Events.CONTENT_URI, of("calendar_id", cal, "title", "meeting", "dtstart", at, "duration", "PT1H", "eventTimezone", z, "rrule", rules[i])); eq(rules[i] + ": " + when.of(ContentUris.parseId(u), at, end), rules[i] + ": " + rules[i + 1]); eq(r.delete(u, null, null), 1); }
            Uri u = r.insert(CalendarContract.Events.CONTENT_URI, of("calendar_id", cal, "title", "gymnastics", "dtstart", at, "duration", "P3600S", "eventTimezone", z, "rrule", "FREQ=DAILY", "exdate", "20270105T020000Z")); long id = ContentUris.parseId(u);
            eq(when.of(id, at, time(z, 2027, 1, 7)), "0104.09 0106.09"); eq(all(s, u, "displayColor account_name lastDate allDay", null, null), 0xff00aa00 + ",me,null,0");
            // one of them at another time, one not at all
            r.insert(Uri.withAppendedPath(CalendarContract.Events.CONTENT_EXCEPTION_URI, "" + id), of("originalInstanceTime", time(z, 2027, 1, 6, 9), "dtstart", time(z, 2027, 1, 6, 15))); r.insert(Uri.withAppendedPath(CalendarContract.Events.CONTENT_EXCEPTION_URI, "" + id), of("originalInstanceTime", time(z, 2027, 1, 7, 9), "eventStatus", 2));
            eq(when.of(id, at, time(z, 2027, 1, 9)), "0104.09 0108.09"); eq(all(s, CalendarContract.Events.CONTENT_URI, "title dtend", "original_id=? AND eventStatus IS NOT 2", null, "" + id), "gymnastics," + time(z, 2027, 1, 6, 16));
            r.insert(CalendarContract.Reminders.CONTENT_URI, of("event_id", id, "minutes", 15, "method", 1)); eq(all(s, CalendarContract.Reminders.CONTENT_URI, "minutes title", "event_id=?", null, "" + id), "15,gymnastics"); eq(all(s, u, "hasAlarm", null, null), "1");
            eq(r.delete(u, null, null), 1); eq(all(s, CalendarContract.Events.CONTENT_URI, "count(*)", null, null), "0"); eq(all(s, CalendarContract.Reminders.CONTENT_URI, "count(*)", null, null), "0");
            // for the whole day, wherever the device is
            Uri d = r.insert(CalendarContract.Events.CONTENT_URI, of("calendar_id", cal, "title", "holiday", "dtstart", time("UTC", 2027, 2, 1), "dtend", time("UTC", 2027, 2, 3), "allDay", 1, "eventTimezone", "UTC"));
            int day = android.text.format.Time.getJulianDay(time("UTC", 2027, 2, 1), 0); eq(all(s, Uri.parse("content://com.android.calendar/instances/whenbyday/" + (day + 1) + "/" + (day + 5)), "title startDay endDay", null, null), "holiday," + day + "," + (day + 1)); eq(all(s, Uri.parse("content://com.android.calendar/instances/whenbyday/" + (day + 2) + "/" + (day + 5)), "title", null, null), "");
            eq(r.delete(ContentUris.withAppendedId(as, cal), null, null), 1); eq(all(s, CalendarContract.Events.CONTENT_URI, "count(*)", null, null), "0");
        });
        s.test("messages, calls and words", () -> {
            RoleManager m = s.getSystemService(RoleManager.class);
            eq(m.isRoleAvailable(RoleManager.ROLE_SMS), true); eq(m.isRoleHeld(RoleManager.ROLE_SMS), false); eq(Telephony.Sms.getDefaultSmsPackage(s), null);
            eq(ask(s, new Intent(s, Request.class).putExtra("r", RoleManager.ROLE_SMS), "Cancel"), "8 0"); eq(m.isRoleHeld(RoleManager.ROLE_SMS), false);
            eq(ask(s, new Intent(s, Request.class).putExtra("r", RoleManager.ROLE_SMS), "Set as default"), "8 -1"); eq(m.isRoleHeld(RoleManager.ROLE_SMS), true); eq(Telephony.Sms.getDefaultSmsPackage(s), s.getPackageName()); eq(s.checkSelfPermission(permission.READ_SMS), 0);
            long a = Telephony.Threads.getOrCreateThreadId(s, "+6281200001111"); eq(Telephony.Threads.getOrCreateThreadId(s, "081200001111"), a);
            Uri u = r.insert(Telephony.Sms.Inbox.CONTENT_URI, of("address", "+6281200001111", "body", "hello", "date", 1000L)); r.insert(Telephony.Sms.Sent.CONTENT_URI, of("address", "+6281200001111", "body", "ya", "date", 2000L));
            eq(all(s, Telephony.Sms.CONTENT_URI, "thread_id body type read", null, null), a + ",ya,2,1|" + a + ",hello,1,0"); Uri t = Telephony.Threads.CONTENT_URI.buildUpon().appendQueryParameter("simple", "true").build();
            eq(all(s, t, "_id message_count snippet read date", null, null), a + ",2,ya,0,2000"); eq(all(s, Uri.parse("content://mms-sms/canonical-addresses"), "address", null, null), "+6281200001111"); eq(all(s, Telephony.MmsSms.CONTENT_CONVERSATIONS_URI, "thread_id body", null, null), a + ",ya");
            eq(r.update(Telephony.Sms.CONTENT_URI, of("read", 1), "thread_id=?", new String[] { "" + a }), 2); eq(all(s, t, "read", null, null), "1");
            eq(r.update(Telephony.Threads.CONTENT_URI, of("archived", 1), "_id=?", new String[] { "" + a }), 1); eq(all(s, t, "archived", null, null), "1"); eq(r.update(Telephony.Threads.CONTENT_URI, of("read", 1), null, null), 0); eq(r.update(Uri.parse("content://mms-sms/conversations/" + a), of("read", 1), "read=0", null), 0);
            Uri w = r.insert(Telephony.Mms.Inbox.CONTENT_URI, of("thread_id", a, "date", 3L, "m_type", 132, "sub", "photo")); Uri p = r.insert(Uri.parse("content://mms/" + w.getLastPathSegment() + "/part"), of("ct", "image/png", "cid", "<1>")); try (OutputStream o = r.openOutputStream(p)) { o.write(new byte[] { 1, 2, 3 }); } try (InputStream i = r.openInputStream(p)) { eq(Suite.all(i).length, 3); }
            eq(all(s, Uri.parse("content://mms-sms/conversations/" + a), "transport_type normalized_date", null, "normalized_date"), "sms,1000|sms,2000|mms,3000"); eq(all(s, t, "message_count snippet has_attachment", null, null), "3,photo,1");
            // it does not get out, and the app hears that
            LinkedBlockingQueue<Integer> code = new LinkedBlockingQueue<>(); BroadcastReceiver b = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { code.add(getResultCode()); } }; s.registerReceiver(b, new IntentFilter("sent"));
            android.telephony.SmsManager.getDefault().sendTextMessage("000", null, "hello", PendingIntent.getBroadcast(s, 1, new Intent("sent"), 0), null); eq(code.poll(5, TimeUnit.SECONDS), android.telephony.SmsManager.RESULT_ERROR_NO_SERVICE); s.unregisterReceiver(b);
            eq(r.delete(u, null, null), 1); eq(r.delete(Uri.parse("content://mms-sms/conversations/" + a), null, null), 2); eq(all(s, t, "_id", null, null), "");
            // who has the messages may see the calls as well
            Uri k = r.insert(CallLog.Calls.CONTENT_URI, of("number", "0812", "type", 2, "date", 5L, "duration", 7L)); eq(all(s, CallLog.Calls.CONTENT_URI, "number type duration new", "number=?", null, "0812"), "0812,2,7,null"); eq(r.delete(k, null, null), 1);
            eq(BlockedNumberContract.canCurrentUserBlockNumbers(s), true); r.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, of("original_number", "081200002222")); eq(BlockedNumberContract.isBlocked(s, "+6281200002222"), true); eq(BlockedNumberContract.unblock(s, "081200002222"), 1);
            eq(all(s, UserDictionary.Words.CONTENT_URI, "word", null, null), "");
        });
    }
}
