package id.tinydroid.suite;

import android.content.*;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** The media store with the rules of a phone */
final class Gallery {
    static final Uri IM = MediaStore.Images.Media.EXTERNAL_CONTENT_URI, VI = MediaStore.Video.Media.EXTERNAL_CONTENT_URI, AU = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, FI = MediaStore.Files.getContentUri("external");
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    interface Try { void run() throws Exception; }
    static void fails(Class<?> c, String words, Try t) throws Exception { try { t.run(); } catch (Exception e) { if (!c.isInstance(e) || words != null && !String.valueOf(e.getMessage()).contains(words)) throw new Exception("not what was expected", e); return; } throw new Exception("nothing was wrong: " + words); }
    static ContentValues values(Object... a) { ContentValues v = new ContentValues(); for (int i = 0; i < a.length; i += 2) { String k = (String) a[i]; if (a[i + 1] == null) v.putNull(k); else if (a[i + 1] instanceof Integer) v.put(k, (Integer) a[i + 1]); else v.put(k, a[i + 1].toString()); } return v; }
    static String get(ContentResolver c, Uri u, String col) { try (Cursor q = c.query(u, new String[] { col }, null, null)) { return q.moveToFirst() ? q.getString(0) : "none"; } }
    static Bundle args(String sel, Object... a) { Bundle b = new Bundle(); b.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, sel); for (int i = 0; i < a.length; i += 2) if (a[i + 1] instanceof Integer) b.putInt((String) a[i], (Integer) a[i + 1]); else if (a[i + 1] instanceof String[]) b.putStringArray((String) a[i], (String[]) a[i + 1]); else b.putString((String) a[i], (String) a[i + 1]); return b; }
    static String names(ContentResolver c, Uri u, Bundle b) { StringBuilder s = new StringBuilder(); try (Cursor q = c.query(u, new String[] { "_display_name" }, b, null)) { while (q.moveToNext()) s.append(s.length() > 0 ? " " : "").append(q.getString(0)); } return s.toString(); }
    static void paint(ContentResolver c, Uri u, int w, int h, Bitmap.CompressFormat f) throws IOException { Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(0xff1f57c3); try (OutputStream o = c.openOutputStream(u)) { b.compress(f, 90, o); } b.recycle(); }
    static void write(File f, String s) throws IOException { f.getParentFile().mkdirs(); Suite.write(f, s); }
    static void clean(ContentResolver c, String... dirs) { Bundle b = args("", MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE, MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE); for (String d : dirs) { Suite.wipe(new File("/sdcard/" + d)); b.putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "relative_path LIKE '" + d + "/%'"); c.delete(FI, b); } }
    static final String IN = "relative_path='Pictures/Gallery/'";

    static void ask(Suite s, android.app.PendingIntent p, String tap) throws Exception {
        Phonebook.until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1);
        s.runOnUiThread(() -> { try { s.startIntentSenderForResult(p.getIntentSender(), 77, null, 0, 0, 0); } catch (IntentSender.SendIntentException e) { throw new RuntimeException(e); } });
        if (tap != null) Touch.tap(s, tap);
        Phonebook.until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1);
    }
    static void all(Suite s) {
        ContentResolver c = s.getContentResolver();
        File d = new File("/sdcard/Pictures/Gallery");
        s.test("media: questions", () -> {
            clean(c, "Pictures/Gallery");
            for (int i = 0; i < 6; i++) { write(new File(d, "f" + i + ".jpg"), "other " + i); new File(d, "f" + i + ".jpg").setLastModified(1500000000000L + i * 1000000L); }
            // a photo for a post, as an app with the photo picker of its own asks
            Bundle b = args(IN + " AND mime_type=?", ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[] { "image/jpeg" }, ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[] { "date_modified" }, ContentResolver.QUERY_ARG_SORT_DIRECTION, 1, ContentResolver.QUERY_ARG_LIMIT, 2, ContentResolver.QUERY_ARG_OFFSET, 1);
            eq(names(c, IM, b), "f4.jpg f3.jpg");
            try (Cursor q = c.query(IM, new String[] { "_id" }, b, null)) { eq(new TreeSet<>(Arrays.asList(q.getExtras().getStringArray(ContentResolver.EXTRA_HONORED_ARGS))), new TreeSet<>(b.keySet())); eq(q.getNotificationUri(), IM); }
            // albums: a bucket is the checksum of its folder in small letters
            int bucket = "/storage/emulated/0/pictures/gallery".hashCode();
            try (Cursor q = c.query(IM, new String[] { "bucket_id", "bucket_display_name", "COUNT(_id)", "MAX(date_modified)" }, args("bucket_id=" + bucket, ContentResolver.QUERY_ARG_SQL_GROUP_BY, "bucket_id"), null)) { eq(q.getCount(), 1); q.moveToFirst(); eq(q.getInt(0), bucket); eq(q.getString(1), "Gallery"); eq(q.getInt(2), 6); eq(q.getLong(3), 1500005000L); }
            fails(IllegalArgumentException.class, "Invalid column COUNT(*)", () -> c.query(IM, new String[] { "COUNT(*)" }, null, null, null));
            fails(IllegalArgumentException.class, "Invalid column not_there", () -> c.query(IM, new String[] { "not_there" }, null, null, null));
            fails(IllegalArgumentException.class, "Invalid token", () -> c.query(IM, null, "_id IN (SELECT _id FROM files)", null, null));
            fails(UnsupportedOperationException.class, null, () -> c.query(Uri.parse("content://media/external/unknown"), null, null, null, null));
            try (Cursor q = c.query(MediaStore.Images.Media.INTERNAL_CONTENT_URI, null, null, null, null)) { eq(q.getCount(), 0); }
            // folders have rows, too, and what is hidden is no picture
            new File(d, "secret").mkdir(); write(new File(d, "secret/.nomedia"), ""); write(new File(d, "secret/x.jpg"), "x"); write(new File(d, ".dot.jpg"), "x");
            try (Cursor q = c.query(FI, new String[] { "_id", "media_type", "format" }, "_data=?", new String[] { "/storage/emulated/0/Pictures/Gallery" }, null)) { eq(q.getCount(), 0); }
            eq(names(c, IM, args("relative_path LIKE 'Pictures/Gallery/%'", ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_display_name")), "f0.jpg f1.jpg f2.jpg f3.jpg f4.jpg f5.jpg");
            eq(names(c, FI, args("_display_name IN ('x.jpg', '.dot.jpg') AND media_type=0", ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_display_name")), ".dot.jpg x.jpg");
            new File(d, "secret/.nomedia").delete(); eq(names(c, IM, args("relative_path='Pictures/Gallery/secret/'")), "x.jpg");
            // a name that Java counts in another way than SQLite, looked through twice
            for (int k = 0; k < 2; k++) { write(new File(d, "\ud83c\udf3aé/" + k + ".jpg"), "x"); write(new File(d, "\ud83c\udf3aé/.nomedia"), ""); new File(d, "\ud83c\udf3aé/.nomedia").delete(); eq(names(c, IM, args("bucket_display_name='\ud83c\udf3aé'", ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_display_name")), k == 0 ? "0.jpg" : "0.jpg 1.jpg"); }
            // a folder with another name keeps the numbers of what is in it
            String id = null; try (Cursor q = c.query(IM, new String[] { "_id" }, IN + " AND _display_name='f1.jpg'", null, null)) { q.moveToFirst(); id = q.getString(0); }
            clean(c, "Pictures/Gallery2"); eq(d.renameTo(new File("/sdcard/Pictures/Gallery2")), true); eq(get(c, Uri.withAppendedPath(IM, id), "relative_path"), "Pictures/Gallery2/"); eq(get(c, Uri.withAppendedPath(IM, id), "owner_package_name"), s.getPackageName());
            new File("/sdcard/Pictures/Gallery2").renameTo(d); eq(get(c, Uri.withAppendedPath(IM, id), "bucket_display_name"), "Gallery");
            new File(d, "f1.jpg").delete(); eq(get(c, Uri.withAppendedPath(IM, id), "_id"), "none"); eq(c.delete(Uri.withAppendedPath(IM, id), null, null), 0);
            fails(SecurityException.class, "has no access to", () -> c.delete(Uri.withAppendedPath(IM, "99999999"), null, null));
            clean(c, "Pictures/Gallery");
        });
        s.test("media: new items and their places", () -> {
            clean(c, "Pictures/Gallery", "DCIM/Gallery", "Documents/Gallery");
            // an app that saves a picture and finds it
            Uri u = c.insert(IM, values("_display_name", "photo.jpg", "mime_type", "image/jpeg", "relative_path", "Pictures/Gallery", "is_pending", 1));
            eq(get(c, u, "is_pending"), "1"); eq(get(c, u, "owner_package_name"), s.getPackageName()); eq(new File(get(c, u, "_data")).getName().matches("\\.pending-\\d+-photo\\.jpg"), true); eq(get(c, u, "_display_name"), "photo.jpg");
            paint(c, u, 40, 30, Bitmap.CompressFormat.JPEG);
            eq(names(c, IM, args(IN)), ""); eq(names(c, IM, args(IN, MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_ONLY)), "photo.jpg"); eq(names(c, MediaStore.setIncludePending(IM), args(IN)), "photo.jpg");
            eq(c.update(u, values("is_pending", 0), null, null), 1); eq(get(c, u, "_data"), "/storage/emulated/0/Pictures/Gallery/photo.jpg"); eq(get(c, u, "width"), "40"); eq(get(c, u, "date_expires"), null); eq(names(c, IM, args(IN)), "photo.jpg");
            // the same name once more; an ending that does not fit
            Uri v = c.insert(IM, values("_display_name", "photo.jpg", "mime_type", "image/jpeg", "relative_path", "Pictures/Gallery/")); eq(get(c, v, "_display_name"), "photo (1).jpg"); eq(get(c, v, "_size"), null);
            Uri w = c.insert(IM, values("_display_name", "a.jpg", "mime_type", "image/png", "relative_path", "Pictures/Gallery/")); eq(get(c, w, "_display_name"), "a.jpg.png");
            Uri x = c.insert(IM, values("_display_name", ".a:b?.png", "relative_path", "Pictures/Gallery/.c")); eq(get(c, x, "_data"), "/storage/emulated/0/Pictures/Gallery/_c/_a_b_.png");
            // cameras count
            Uri e = c.insert(IM, values("_display_name", "IMG_1000.JPG", "mime_type", "image/jpeg", "relative_path", "DCIM/Gallery")); paint(c, e, 9, 9, Bitmap.CompressFormat.JPEG);
            eq(get(c, c.insert(IM, values("_display_name", "IMG_1000.JPG", "mime_type", "image/jpeg", "relative_path", "DCIM/Gallery")), "_display_name"), "IMG_1001.JPG");
            Uri f = c.insert(VI, values("_display_name", "VID_20261226_170109.mp4", "relative_path", "DCIM/Gallery")); c.openOutputStream(f).close();
            eq(get(c, c.insert(VI, values("_display_name", "VID_20261226_170109.mp4", "relative_path", "DCIM/Gallery")), "_display_name"), "VID_20261226_170109~2.mp4");
            fails(IllegalArgumentException.class, "Primary directory Download not allowed", () -> c.insert(IM, values("_display_name", "b.png", "mime_type", "image/png", "relative_path", "Download/")));
            fails(IllegalArgumentException.class, "allowed directories are [Download, Documents]", () -> c.insert(FI, values("_display_name", "b.png", "mime_type", "image/png", "relative_path", "DCIM/")));
            fails(IllegalArgumentException.class, "expected MIME type under image/*", () -> c.insert(IM, values("_display_name", "b.txt", "mime_type", "text/plain")));
            fails(UnsupportedOperationException.class, "Writing to internal storage", () -> c.insert(MediaStore.Images.Media.INTERNAL_CONTENT_URI, values("_display_name", "b.png")));
            // beside a picture that may lie elsewhere; an app cannot say a path itself any more
            Bundle near = new Bundle(); near.putParcelable(MediaStore.QUERY_ARG_RELATED_URI, u); eq(get(c, c.insert(IM, values("_display_name", "c.jpg", "mime_type", "image/jpeg"), near), "relative_path"), "Pictures/Gallery/");
            Uri y = c.insert(FI, values("_display_name", "text", "mime_type", "text/plain", "relative_path", "Documents/Gallery", "_data", "/sdcard/other.txt")); eq(get(c, y, "_data"), "/storage/emulated/0/Documents/Gallery/text.txt"); eq(get(c, y, "media_type"), "6");
            // moving, and another name
            eq(c.update(u, values("relative_path", "DCIM/Gallery", "_display_name", "other.jpg"), null, null), 1); eq(get(c, u, "_data"), "/storage/emulated/0/DCIM/Gallery/other.jpg"); eq(new File("/sdcard/DCIM/Gallery/other.jpg").exists() && !new File(d, "photo.jpg").exists(), true); eq(get(c, u, "bucket_display_name"), "Gallery"); eq(get(c, u, "height"), "30");
            fails(android.database.sqlite.SQLiteConstraintException.class, null, () -> c.update(u, values("_display_name", "IMG_1000.JPG"), null, null)); eq(c.delete(IM, "_display_name='IMG_1001.JPG'", null), 1);
            eq(c.update(u, values("_display_name", "IMG_1000.JPG"), null, null), 1); eq(get(c, u, "_display_name"), "IMG_1001.JPG");
            eq(c.update(u, values("title", "title", "width", 7), null, null), 0); eq(get(c, u, "width"), "40");
            fails(IllegalArgumentException.class, "Movement of", () -> c.update(IM, values("relative_path", "DCIM/"), IN, null));
            // what somebody has just moved by its path is found at once
            eq(new File("/sdcard/DCIM/Gallery/IMG_1001.JPG").renameTo(new File(d, "moved.jpg")), true); eq(get(c, u, "relative_path"), "Pictures/Gallery/"); eq(get(c, u, "_display_name"), "moved.jpg");
            for (Uri z : new Uri[] { u, v, w, x, e, f, y }) eq(c.delete(z, null, null), 1); eq(new File(d, "moved.jpg").exists(), false); eq(c.delete(u, null, null), 0);
            fails(FileNotFoundException.class, null, () -> c.openInputStream(u));
            c.delete(IM, "bucket_display_name='Gallery'", null); c.delete(VI, "bucket_display_name='Gallery'", null); eq(names(c, FI, args("relative_path LIKE 'DCIM/Gallery/%'")), "");
            clean(c, "Pictures/Gallery", "DCIM/Gallery", "Documents/Gallery");
        });
        s.test("media: each download is its own", () -> {
            Uri dl = MediaStore.Downloads.EXTERNAL_CONTENT_URI, u[] = new Uri[3];
            Bundle in = args("relative_path='Download/Gallery/'", ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_display_name");
            clean(c, "Download/Gallery");
            for (int i = 0; i < 3; i++) { u[i] = c.insert(dl, values("_display_name", "download" + i + ".txt", "mime_type", "text/plain", "relative_path", "Download/Gallery", "is_pending", 1, "_size", 100 + i)); eq(get(c, u[i], "_size"), "" + (100 + i)); }
            for (int i = 2; i >= 0; i--) try (OutputStream o = c.openOutputStream(u[i])) { o.write(("old" + "!!".substring(0, i)).getBytes()); }
            // finished in another order than begun
            for (int i : new int[] { 1, 0, 2 }) eq(c.update(u[i], values("is_pending", 0), null, null), 1);
            for (int i = 0; i < 3; i++) { eq(get(c, u[i], "_display_name"), "download" + i + ".txt"); eq(get(c, u[i], "_size"), "" + (3 + i)); try (InputStream f = c.openInputStream(u[i])) { eq(new String(Suite.all(f)), "old" + "!!".substring(0, i)); } }
            try (Cursor q = c.query(u[1], null, null, null)) { eq(q.getCount(), 1); }
            eq(c.delete(u[1], null, null), 1); eq(names(c, dl, in), "download0.txt download2.txt"); eq(new File("/sdcard/Download/Gallery").list().length, 2);
            clean(c, "Download/Gallery");
        });
        s.test("media: what an app says about a file that is not there yet", () -> {
            clean(c, "Pictures/Gallery", "Music/Gallery");
            // it holds as long as the app writes
            Uri u = c.insert(IM, values("_display_name", "wide.jpg", "mime_type", "image/jpeg", "relative_path", "Pictures/Gallery", "is_pending", 1, "width", 7)); paint(c, u, 40, 30, Bitmap.CompressFormat.JPEG); eq(get(c, u, "width"), "7");
            eq(c.update(u, values("width", 8), null, null), 1); eq(get(c, u, "width"), "8"); eq(c.update(u, values("is_pending", 0), null, null), 1); eq(get(c, u, "width"), "40");
            // a sound has its album and its artist at once
            Uri v = c.insert(AU, values("_display_name", "song.mp3", "mime_type", "audio/mpeg", "relative_path", "Music/Gallery", "title", "Song", "artist", "Singer Gallery", "album", "Album Gallery", "is_music", 1));
            eq(get(c, v, "title"), "Song"); long id = Long.parseLong(get(c, v, "album_id"));
            try (Cursor q = c.query(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, new String[] { "_id", "artist", "numsongs" }, "album='Album Gallery'", null, null)) { eq(q.getCount(), 1); q.moveToFirst(); eq(q.getLong(0), id); eq(id > 0, true); eq(q.getString(1), "Singer Gallery"); eq(q.getInt(2), 1); }
            // small or capital letters: it is the same file
            try (Cursor q = c.query(MediaStore.getMediaScannerUri(), null, null, null, null)) { eq(q.getCount(), 1); }
            clean(c, "Pictures/Gallery", "Music/Gallery");
        });
        s.test("media: thrown away and liked", () -> {
            clean(c, "Pictures/Gallery");
            Uri u = c.insert(IM, values("_display_name", "a.png", "relative_path", "Pictures/Gallery")), v = c.insert(IM, values("_display_name", "b.png", "relative_path", "Pictures/Gallery")); paint(c, u, 8, 8, Bitmap.CompressFormat.PNG); paint(c, v, 8, 8, Bitmap.CompressFormat.PNG);
            long g = MediaStore.getGeneration(s, "external_primary"); eq(c.update(v, values("is_favorite", 1), null, null), 1); eq(MediaStore.getGeneration(s, "external_primary"), g + 1); eq(names(c, IM, args("generation_modified>" + g)), "b.png");
            eq(names(c, IM, args(IN, MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_ONLY)), "b.png"); eq(names(c, IM, args(IN, MediaStore.QUERY_ARG_MATCH_FAVORITE, MediaStore.MATCH_EXCLUDE)), "a.png");
            eq(c.update(u, values("is_trashed", 1), null, null), 1); eq(names(c, IM, args(IN)), "b.png"); eq(names(c, IM, args(IN, MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY)), "a.png"); eq(new File(get(c, u, "_data")).getName().startsWith(".trashed-"), true);
            eq(Math.abs(Long.parseLong(get(c, u, "date_expires")) - System.currentTimeMillis() / 1000 - 30 * 86400) < 60, true); eq(c.openInputStream(u).read(), 0x89);
            eq(c.update(u, values("is_trashed", 0), null, null), 1); eq(new File(d, "a.png").exists(), true); eq(names(c, IM, args(IN, ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "_display_name")), "a.png b.png");
            // all or nothing, and one generation
            g = MediaStore.getGeneration(s, "external_primary"); ArrayList<ContentProviderOperation> l = new ArrayList<>(); for (Uri x : new Uri[] { u, v }) l.add(ContentProviderOperation.newUpdate(x).withValue("is_favorite", 0).build()); eq(c.applyBatch("media", l).length, 2); eq(MediaStore.getGeneration(s, "external_primary"), g + 1);
            l.clear(); l.add(ContentProviderOperation.newUpdate(u).withValue("is_favorite", 1).build()); l.add(ContentProviderOperation.newAssertQuery(u).withExpectedCount(5).build()); fails(OperationApplicationException.class, null, () -> c.applyBatch("media", l)); eq(get(c, u, "is_favorite"), "0");
            eq(c.delete(IM, IN, null), 2); clean(c, "Pictures/Gallery");
        });
        s.test("media: whoever listens", () -> {
            clean(c, "Pictures/Gallery");
            LinkedBlockingQueue<String> got = new LinkedBlockingQueue<>(); android.os.HandlerThread t = new android.os.HandlerThread("listen"); t.start();
            android.database.ContentObserver o = new android.database.ContentObserver(new android.os.Handler(t.getLooper())) { @Override public void onChange(boolean self, Collection<Uri> u, int flags) { for (Uri x : u) got.add(x + " " + flags); } };
            c.registerContentObserver(IM, true, o);
            Uri u = c.insert(IM, values("_display_name", "a.png", "relative_path", "Pictures/Gallery")); eq(got.poll(3, TimeUnit.SECONDS), u + " " + ContentResolver.NOTIFY_INSERT);
            paint(c, u, 8, 8, Bitmap.CompressFormat.PNG); eq(got.poll(3, TimeUnit.SECONDS), u + " " + ContentResolver.NOTIFY_UPDATE); got.clear();
            c.delete(u, null, null); eq(got.poll(3, TimeUnit.SECONDS), u + " " + ContentResolver.NOTIFY_DELETE); got.clear();
            // a file that comes by its path: nobody asks, and the gallery hears of it
            write(new File(d, "b.jpg"), "x"); String n = got.poll(3, TimeUnit.SECONDS); eq(n != null && n.startsWith("content://media/external/images/media/") && n.endsWith(" 4"), true); eq(get(c, Uri.parse(n.split(" ")[0]), "_display_name"), "b.jpg");
            c.unregisterContentObserver(o); t.quit(); clean(c, "Pictures/Gallery");
        });
        s.test("media: what photos say", () -> {
            clean(c, "Pictures/Gallery"); File f = new File(d, "e.jpg"); d.mkdirs();
            Uri u = c.insert(IM, values("_display_name", "e.jpg", "mime_type", "image/jpeg", "relative_path", "Pictures/Gallery")); paint(c, u, 1600, 1200, Bitmap.CompressFormat.JPEG);
            android.media.ExifInterface e = new android.media.ExifInterface(f.getPath()); e.setAttribute("DateTimeOriginal", "2020:02:03 04:05:06"); e.setAttribute("OffsetTimeOriginal", "+07:00"); e.setAttribute("Orientation", "6"); e.setAttribute("ISOSpeedRatings", "200"); e.setAttribute("ImageDescription", "field"); e.setAttribute("GPSLatitude", "6/1,12/1,0/1"); e.setAttribute("GPSLatitudeRef", "S"); e.saveAttributes();
            try (Cursor q = c.query(u, new String[] { "width", "height", "resolution", "orientation", "datetaken", "iso", "description", "latitude" }, null, null)) { q.moveToFirst(); eq(q.getInt(0), 1600); eq(q.getInt(1), 1200); eq(q.getString(2), "1600×1200"); eq(q.getInt(3), 90); eq(q.getLong(4), 1580677506000L); eq(q.getInt(5), 200); eq(q.getString(6), "field"); eq(q.isNull(7), true); }
            // the small picture: upright, and there the next time
            Bitmap b = c.loadThumbnail(u, new android.util.Size(300, 300), null); eq(b.getHeight() > b.getWidth(), true); eq(Math.max(b.getWidth(), b.getHeight()) < 1200, true);
            File small = new File("/sdcard/Pictures/.thumbnails/" + u.getLastPathSegment() + ".jpg"); eq(small.length() > 100, true); try (InputStream i = c.openInputStream(Uri.withAppendedPath(u, "thumbnail"))) { eq(i.read(), 0xff); }
            // where it was taken is not for everybody, also not in the small picture of a photo that is small itself
            Uri k = c.insert(IM, values("_display_name", "k.jpg", "mime_type", "image/jpeg", "relative_path", "Pictures/Gallery")); paint(c, k, 160, 120, Bitmap.CompressFormat.JPEG);
            android.media.ExifInterface g = new android.media.ExifInterface(new File(d, "k.jpg").getPath()); g.setAttribute("GPSLatitude", "6/1,12/1,0/1"); g.setAttribute("GPSLatitudeRef", "S"); g.setAttribute("GPSLongitude", "106/1,48/1,0/1"); g.setAttribute("GPSLongitudeRef", "E"); g.saveAttributes(); eq(get(c, k, "width"), "160");
            Bundle size = new Bundle(); size.putParcelable(ContentResolver.EXTRA_SIZE, new android.graphics.Point(300, 300));
            for (boolean mine : new boolean[] { true, false }) {
                if (!mine) try (android.database.sqlite.SQLiteDatabase x = android.database.sqlite.SQLiteDatabase.openDatabase("/data/system/media.db", null, 0)) { x.execSQL("UPDATE files SET owner_package_name='id.other' WHERE _id=" + k.getLastPathSegment()); }
                float[] at = new float[2]; try (InputStream i = c.openInputStream(k)) { at[0] = 0; new android.media.ExifInterface(i).getLatLong(at); eq(Math.abs(at[0] + 6.2f) < .01f, mine); }
                try (android.content.res.AssetFileDescriptor a = c.openTypedAssetFileDescriptor(k, "image/*", size); InputStream i = a.createInputStream()) { at[0] = 0; new android.media.ExifInterface(i).getLatLong(at); eq(Math.abs(at[0] + 6.2f) < .01f, mine); }
            }
            new File(d, "k.jpg").delete();
            eq(c.delete(u, null, null), 1); eq(small.exists(), false); clean(c, "Pictures/Gallery");
        });
        s.test("media: sounds and lists of them", () -> {
            clean(c, "Music/Gallery"); File m = new File("/sdcard/Music/Gallery");
            for (String n : new String[] { "green.mp3", "blue.mp3", "red.mp3" }) write(new File(m, n), "other sound " + n);
            long[] id = new long[3]; try (Cursor q = c.query(AU, new String[] { "_id", "title", "artist", "album", "is_music", "album_id" }, "relative_path='Music/Gallery/'", null, "title")) { eq(q.getCount(), 3); for (int i = 0; q.moveToNext(); i++) id[i] = q.getLong(0); q.moveToFirst(); eq(q.getString(1), "blue"); eq(q.getString(2), "<unknown>"); eq(q.getString(3), "Gallery"); eq(q.getInt(4), 1); String al = q.getString(5); try (Cursor a = c.query(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, new String[] { "album", "numsongs" }, "_id=" + al, null, null)) { a.moveToFirst(); eq(a.getString(0), "Gallery"); eq(a.getInt(1), 3); } }
            Uri p = c.insert(MediaStore.Audio.Playlists.EXTERNAL_CONTENT_URI, values("name", "List", "relative_path", "Music/Gallery")); eq(get(c, p, "name"), "List"); File f = new File(get(c, p, "_data")); eq(f.exists(), true);
            Uri in = MediaStore.Audio.Playlists.Members.getContentUri("external", Long.parseLong(p.getLastPathSegment()));
            for (int i = 0; i < 3; i++) eq(c.insert(in, values("audio_id", "" + id[i])) != null, true); eq(MediaStore.Audio.Playlists.Members.moveItem(c, Long.parseLong(p.getLastPathSegment()), 1, 3), true);
            try (Cursor q = c.query(in, new String[] { "audio_id", "play_order", "title" }, null, null)) { eq(q.getCount(), 3); q.moveToFirst(); eq(q.getLong(0), id[1]); eq(q.getInt(1), 1); eq(q.getString(2), "green"); q.moveToLast(); eq(q.getString(2), "blue"); }
            eq(c.delete(in, "audio_id=" + id[1], null), 1); eq(new String(Suite.all(new FileInputStream(f))), "#EXTM3U\nred.mp3\nblue.mp3\n");
            write(f, "#EXTM3U\n" + new File(m, "green.mp3") + "\n"); try (Cursor q = c.query(in, new String[] { "title" }, null, null)) { eq(q.getCount(), 1); q.moveToFirst(); eq(q.getString(0), "green"); }
            fails(UnsupportedOperationException.class, "cannot be directly modified", () -> c.delete(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, null, null));
            clean(c, "Music/Gallery");
        });
        s.test("media: somebody else's", () -> {
            clean(c, "Pictures/Gallery");
            write(new File(d, "foreign.jpg"), "x"); Uri u; try (Cursor q = c.query(IM, new String[] { "_id" }, IN, null, null)) { q.moveToFirst(); u = ContentUris.withAppendedId(IM, q.getLong(0)); }
            eq(MediaStore.createWriteRequest(c, Arrays.asList(u)) != null, true); fails(IllegalArgumentException.class, "All requested items must be referenced by specific ID", () -> MediaStore.createDeleteRequest(c, Arrays.asList(IM)));
            fails(UnsupportedOperationException.class, "Unsupported call", () -> c.call("media", "unknown", null, null));
            eq(MediaStore.getVersion(s).equals(MediaStore.getVersion(s)), true); eq(MediaStore.getMediaUri(s, MediaStore.getDocumentUri(s, u)).getLastPathSegment(), u.getLastPathSegment());
            // now it belongs to another app: it can be seen, and changed when somebody allows it
            try (android.database.sqlite.SQLiteDatabase x = android.database.sqlite.SQLiteDatabase.openDatabase("/data/system/media.db", null, 0)) { x.execSQL("UPDATE files SET owner_package_name='id.other' WHERE _id=" + u.getLastPathSegment()); }
            eq(new String(Suite.all(c.openInputStream(u))), "x"); eq(c.update(IM, values("is_favorite", 1), IN, null), 0); eq(c.delete(IM, IN, null), 0);
            for (Try t : new Try[] { () -> c.delete(u, null, null), () -> c.update(u, values("is_trashed", 1), null, null), () -> c.openOutputStream(u) }) try { t.run(); throw new Exception("nothing was wrong"); } catch (android.app.RecoverableSecurityException e) { eq(e.getUserAction().getActionIntent() != null, true); eq(e.getMessage(), s.getPackageName() + " has no access to " + u); }
            fails(SecurityException.class, "has no access to", () -> c.delete(Uri.withAppendedPath(FI, u.getLastPathSegment()), null, null));
            try (Cursor q = c.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, new String[] { "_id" }, "owner_package_name='id.other'", null, null)) { eq(q.getCount(), 0); }
            // the user is asked: no, a favourite (which is no question), into the bin, and yes to all changes
            ask(s, MediaStore.createWriteRequest(c, Arrays.asList(u)), "Don't allow"); fails(SecurityException.class, null, () -> c.update(u, values("is_trashed", 1), null, null));
            ask(s, MediaStore.createFavoriteRequest(c, Arrays.asList(u), true), null); Phonebook.until(s, () -> "1".equals(get(c, u, "is_favorite")));
            ask(s, MediaStore.createTrashRequest(c, Arrays.asList(u), true), "Allow"); Phonebook.until(s, () -> "1".equals(get(c, u, "is_trashed")));
            ask(s, MediaStore.createWriteRequest(c, Arrays.asList(u)), "Allow"); Phonebook.until(s, () -> { try { return c.update(u, values("is_trashed", 0), null, null) == 1; } catch (SecurityException e) { return false; } }); eq(new File(d, "foreign.jpg").exists(), true);
            // a favourite is no question, so it is nothing but a favourite
            Intent sly = new Intent("create_favorite_request").setComponent(new ComponentName("android", "tinydroid.Allow")).putExtra("values", values("is_trashed", 1)); sly.setClipData(ClipData.newRawUri(null, u));
            Phonebook.until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1); s.runOnUiThread(() -> s.startActivityForResult(sly, 78)); Thread.sleep(300); Phonebook.until(s, () -> s.hasWindowFocus() && Touch.windows().size() == 1); eq(get(c, u, "is_trashed"), "0");
            ask(s, MediaStore.createDeleteRequest(c, Arrays.asList(u)), "Allow"); Phonebook.until(s, () -> !new File(d, "foreign.jpg").exists()); eq(c.delete(u, null, null), 0);
            clean(c, "Pictures/Gallery");
        });
    }
}
