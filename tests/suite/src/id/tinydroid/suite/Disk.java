package id.tinydroid.suite;

import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.*;
import android.system.Os;
import android.system.OsConstants;
import java.io.*;
import java.util.*;

/** Files that are only in memory, files on the disk, and what moves from one to the other. */
class Disk {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static byte[] read(File f) throws IOException { try (InputStream i = new FileInputStream(f)) { return Suite.all(i); } }
    static String text(SQLiteDatabase d, String q) { return android.database.DatabaseUtils.stringForQuery(d, q, null); }
    static long one(SQLiteDatabase d, String q) { try (Cursor c = d.rawQuery(q, null)) { c.moveToFirst(); return c.getLong(0); } }
    static void all(Suite s) {
        s.test("caches", () -> {
            File c = s.getCacheDir(), f = s.getFilesDir();
            eq(Arrays.asList(new File(s.getApplicationInfo().dataDir).list()).containsAll(Arrays.asList("cache", "code_cache", "files")), true);
            // written under one name, finished under another one in a folder that is not a cache; whoever has it open goes on
            File a = new File(c, "download.tmp"), b = new File(f, "download.bin"); b.delete();
            byte[] d = new byte[300_000]; new Random(5).nextBytes(d);
            try (RandomAccessFile o = new RandomAccessFile(a, "rw")) {
                o.write(d, 0, 200_000); eq(a.setLastModified(1_600_000_000_000L), true); eq(a.renameTo(b), true); eq(a.exists(), false); eq(b.lastModified(), 1_600_000_000_000L);
                o.write(d, 200_000, 100_000); o.getFD().sync(); o.seek(5); eq(o.read(), d[5] & 255);
            }
            eq(Arrays.equals(read(b), d), true);
            // a database that is busy does this with its journal
            for (int k = 0; k < 1200; k++) { File j = new File(f, "journal"); try (RandomAccessFile o = new RandomAccessFile(j, "rw")) { o.write(k); o.getFD().sync(); } eq(j.delete(), true); }
            // the other way, over a file that is there
            Suite.write(a, "old"); eq(b.renameTo(a), true); eq(b.exists(), false); eq(a.length(), 300_000L);
            // whole folders
            File x = new File(c, "map/inside"), y = new File(f, "map"); eq(x.mkdirs(), true); Suite.write(new File(x, "1"), "one"); Suite.write(new File(c, "map/2"), "two");
            eq(new File(c, "map").renameTo(y), true); eq(new File(c, "map").exists(), false); eq(new String(read(new File(y, "inside/1"))), "one"); eq(y.list().length, 2);
            eq(y.renameTo(new File(c, "map")), true); eq(new String(read(new File(c, "map/inside/1"))), "one"); eq(y.exists(), false);
            for (File g : new File[] { new File(x, "1"), x, new File(c, "map/2"), new File(c, "map"), a }) eq(g.delete(), true);
            eq(c.isDirectory(), true); eq(new File(c, "map").exists(), false);
            // mapped, and gone while somebody still has it
            File m = new File(c, "map");
            try (RandomAccessFile o = new RandomAccessFile(m, "rw")) {
                o.setLength(70_000); java.nio.MappedByteBuffer p = o.getChannel().map(java.nio.channels.FileChannel.MapMode.READ_WRITE, 0, 70_000);
                p.put(69_999, (byte) 7); p.force(); o.seek(69_999); eq(o.read(), 7); eq(m.delete(), true); eq(p.get(69_999), (byte) 7); eq(m.exists(), false);
            }
            eq((Os.lstat(c.getPath()).st_mode & OsConstants.S_IFMT) == OsConstants.S_IFDIR, true);
        });
        s.test("settings of java.util.prefs, in a folder that the app names", () -> {
            // where Java would keep them by itself nobody can write, as on a phone
            eq(new File("/.java/.userPrefs").mkdirs(), false); eq(new File("/.java").exists(), false);
            for (Object[] k : new Object[][] { { "/fresh", OsConstants.EROFS }, { "/data", OsConstants.EEXIST } }) try { Os.mkdir((String) k[0], 0700); eq(1, 2); } catch (android.system.ErrnoException e) { eq(e.errno, k[1]); }
            File d = new File(s.getFilesDir(), "settings"); System.setProperty("java.util.prefs.userRoot", d.getPath());
            java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("one/two"); p.put("a", "é😀"); p.putInt("b", 7); p.flush();
            File x = new File(d, ".java/.userPrefs/one/two/prefs.xml"); String t = new String(read(x), "UTF-8"); eq(t.contains("key=\"b\" value=\"7\""), true);
            // somebody else has changed the file
            Suite.write(x, t.replace("value=\"7\"", "value=\"8\"")); eq(x.setLastModified(System.currentTimeMillis() + 60_000), true); p.sync(); eq(p.getInt("b", 0), 8); eq(p.get("a", ""), "é😀");
            p.removeNode(); java.util.prefs.Preferences.userRoot().flush(); eq(x.getParentFile().exists(), false);
        });
        s.test("one database, and everybody has another journal", () -> {
            // money goes from one to the other, some of it back in the middle of that, some connections are closed and opened again: what there is altogether never changes, whoever looks
            File f = new File(s.getFilesDir(), "journal.db"); SQLiteDatabase.deleteDatabase(f); try (SQLiteDatabase d = SQLiteDatabase.openOrCreateDatabase(f, null)) { d.execSQL("CREATE TABLE t(id INTEGER PRIMARY KEY, n INTEGER, x TEXT)"); for (int i = 0; i < 60; i++) d.execSQL("INSERT INTO t VALUES(" + i + ", 100, hex(randomblob(300)))"); }
            String[] how = { "DELETE", "TRUNCATE", "PERSIST", "MEMORY", "DELETE", "TRUNCATE" }; Throwable[] bad = new Throwable[1]; int[] done = new int[1]; List<Thread> l = new ArrayList<>();
            for (int k = 0; k < how.length; k++) { int me = k; Thread t = new Thread(() -> { try {
                Random r = new Random(me); SQLiteDatabase d = null;
                for (int i = 0; i < 40 && bad[0] == null; i++) {
                    if (d == null) { d = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READWRITE); eq(text(d, "PRAGMA journal_mode=" + how[me]).toUpperCase(), how[me]); }
                    int a = r.nextInt(60), b = r.nextInt(60), n = r.nextInt(50); d.beginTransaction(); try { d.execSQL("UPDATE t SET n = n - " + n + ", x = hex(randomblob(" + (100 + r.nextInt(900)) + ")) WHERE id = " + a); if (i % 7 == 3) Thread.sleep(1); if (i % 5 != 2) { d.execSQL("UPDATE t SET n = n + " + n + " WHERE id = " + b); eq(one(d, "SELECT sum(n) FROM t"), 6000L); d.setTransactionSuccessful(); } } finally { d.endTransaction(); }
                    eq(one(d, "SELECT sum(n) FROM t"), 6000L); if (i % 9 == me) { d.close(); d = null; } synchronized (done) { done[0]++; }
                }
                if (d != null) d.close();
            } catch (Throwable e) { synchronized (bad) { bad[0] = e; } } }); t.start(); l.add(t); }
            for (Thread t : l) t.join(); if (bad[0] != null) throw new Exception(bad[0]); eq(done[0], 240); try (SQLiteDatabase d = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) { eq(text(d, "PRAGMA integrity_check"), "ok"); eq(one(d, "SELECT sum(n) FROM t"), 6000L); } eq(SQLiteDatabase.deleteDatabase(f), true);
        });
        s.test("many who open files at once", () -> {
            File d = new File(s.getFilesDir(), "busy"); Suite.wipe(d); eq(d.mkdirs(), true); int[] made = new int[12], bad = new int[1]; List<Thread> l = new ArrayList<>(); File now = new File(d, "now"); Suite.write(now, "0"); int[] at = { 0, 0 };
            java.util.function.Consumer<Suite.T> go = r -> { Thread t = new Thread(() -> { try { r.run(); } catch (Throwable e) { e.printStackTrace(); synchronized (bad) { bad[0]++; } } }); t.start(); l.add(t); };
            // one of them makes it, whoever asks first
            for (int k = 0; k < 6; k++) { boolean nio = k % 2 == 1; go.accept(() -> { for (int i = 0; i < made.length; i++) { File f = new File(d, "one" + i); boolean x; if (nio) try { java.nio.file.Files.createFile(f.toPath()); x = true; } catch (java.nio.file.FileAlreadyExistsException e) { x = false; } else x = f.createNewFile(); if (x) synchronized (made) { made[i]++; } } }); }
            // replaced again and again: who opens it afterwards finds the new one, whatever others have asked for before
            go.accept(() -> { try { for (int i = 1; i <= 25; i++) { File f = new File(d, "fresh"); Suite.write(f, "" + i); if (!f.renameTo(now)) throw new IOException("rename"); at[0] = i; } } finally { at[1] = 1; } });
            for (int k = 0; k < 4; k++) go.accept(() -> { while (at[1] == 0) { Thread.sleep(8); int[] i = { at[0] }; Thread t = new Thread(() -> { try { int n = Integer.parseInt(new String(read(now))); if (n < i[0]) throw new IOException(n + " after " + i[0]); } catch (Throwable e) { e.printStackTrace(); synchronized (bad) { bad[0]++; } } }); t.start(); t.interrupt(); t.join(); } });
            // deleted and made again by its only owner, with something in it each time
            go.accept(() -> { File f = new File(d, "own"); for (int i = 0; i < 15; i++) { try (RandomAccessFile o = new RandomAccessFile(f, "rw")) { eq(o.length(), 0L); o.writeInt(i); } try (FileOutputStream o = new FileOutputStream(f, true)) { o.write(1); } eq(f.length(), 5L); eq(f.delete(), true); eq(f.exists(), false); } });
            // databases that nobody has had open yet
            for (int k = 0; k < 3; k++) { int n = k; go.accept(() -> { for (int i = 0; i < 3; i++) { File f = new File(d, "d" + n + "-" + i); try (SQLiteDatabase b = SQLiteDatabase.openOrCreateDatabase(f, null)) { b.execSQL("CREATE TABLE t(a)"); b.execSQL("INSERT INTO t VALUES(" + i + ")"); } try (SQLiteDatabase b = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY)) { eq(one(b, "SELECT a FROM t"), (long) i); } } }); }
            for (Thread t : l) t.join();
            eq(bad[0], 0); for (int m : made) eq(m, 1); Suite.wipe(d);
        });
        s.test("long transactions", () -> {
            File f = s.getDatabasePath("save.db"), j = new File(f.getPath() + "-journal"); s.deleteDatabase("save.db");
            SQLiteDatabase d = s.openOrCreateDatabase("save.db", 0, null);
            try (Cursor q = d.rawQuery("PRAGMA cache_size=8", null)) { q.moveToFirst(); }
            d.execSQL("CREATE TABLE t(a INTEGER PRIMARY KEY, b BLOB)");
            for (int k = 0; k < 3; k++) {
                // more than fits into the memory of SQLite: pages go to the file before the end, and the journal has to be there as long
                long n = one(d, "SELECT count(*) FROM t");
                d.beginTransaction();
                try {
                    for (int i = 0; i < 300; i++) d.execSQL("INSERT INTO t(b) VALUES(randomblob(900))"); d.execSQL("UPDATE t SET b=zeroblob(900) WHERE a%2=0"); Thread.sleep(40);
                    eq(j.length() > 512, true);
                    d.execSQL("INSERT INTO t(b) VALUES(randomblob(900))"); Thread.sleep(40);
                    if (k == 1) d.setTransactionSuccessful();
                } finally { d.endTransaction(); }
                eq(one(d, "SELECT count(*) FROM t"), k == 1 ? n + 301 : n); eq(j.length(), 0L);
                d.execSQL("INSERT INTO t(b) VALUES('small')");
            }
            try (Cursor q = d.rawQuery("PRAGMA integrity_check", null)) { q.moveToFirst(); eq(q.getString(0), "ok"); }
            d.close(); eq(s.deleteDatabase("save.db"), true); eq(j.exists(), false); eq(f.exists(), false);
        });
        s.test("journals that stay open", () -> {
            File f = s.getDatabasePath("journal.db"), j = new File(f.getPath() + "-journal"), g = s.getDatabasePath("copy.db"); s.deleteDatabase("journal.db"); s.deleteDatabase("copy.db");
            SQLiteDatabase a = s.openOrCreateDatabase("journal.db", 0, null), b = SQLiteDatabase.openDatabase(f.getPath(), null, 0);
            eq(text(a, "PRAGMA journal_mode"), "truncate"); eq(text(b, "PRAGMA journal_mode=DELETE"), "delete"); a.execSQL("CREATE TABLE t(x INTEGER PRIMARY KEY, y BLOB)");
            // one empties it after each transaction, the other one deletes it, and both see what was done, and nothing of what was taken back
            for (int i = 0; i < 20; i++) {
                SQLiteDatabase w = i % 2 == 0 ? a : b, r = i % 2 == 0 ? b : a; w.beginTransaction();
                try { w.execSQL("INSERT INTO t(y) VALUES(randomblob(3000))"); if (i % 5 != 4) w.setTransactionSuccessful(); } finally { w.endTransaction(); }
                eq(one(r, "SELECT count(*) FROM t"), i + 1L - (i + 1) / 5); eq(j.length(), 0L);
            }
            // a program that ends in the middle of a transaction leaves this behind: whoever opens it next takes it back
            try (Cursor q = a.rawQuery("PRAGMA cache_size=4", null)) { q.moveToFirst(); } a.beginTransaction();
            try { a.execSQL("UPDATE t SET y=zeroblob(3000)"); for (int i = 0; i < 20; i++) a.execSQL("INSERT INTO t(y) VALUES(zeroblob(3000))"); eq(j.length() > 512, true); java.nio.file.Files.write(g.toPath(), read(f)); java.nio.file.Files.write(new File(g + "-journal").toPath(), read(j)); } finally { a.endTransaction(); }
            for (File x : new File[] { f, g }) try (SQLiteDatabase c = SQLiteDatabase.openDatabase(x.getPath(), null, 0)) { eq(one(c, "SELECT count(*) FROM t"), 16L); eq(one(c, "SELECT count(*) FROM t WHERE y=zeroblob(3000)"), 0L); eq(text(c, "PRAGMA integrity_check"), "ok"); }
            a.close(); b.execSQL("DELETE FROM t"); b.close(); eq(s.deleteDatabase("journal.db"), true); eq(s.deleteDatabase("copy.db"), true); eq(j.exists(), false);
        });
        s.test("write-ahead log", () -> {
            File f = new File(s.getCacheDir(), "log.db"), w = new File(f + "-wal"); SQLiteDatabase.deleteDatabase(f);
            SQLiteDatabase a = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.CREATE_IF_NECESSARY | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING), b = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING);
            a.execSQL("CREATE TABLE t(x INTEGER, y TEXT)"); eq(android.database.DatabaseUtils.stringForQuery(b, "PRAGMA journal_mode", null), "wal"); eq(w.exists(), true);
            // whoever reads sees what was there when it began, while another one writes
            a.beginTransactionNonExclusive(); for (int i = 0; i < 2000; i++) a.execSQL("INSERT INTO t VALUES(" + i + ", 'row number " + i + "')"); eq(one(b, "SELECT count(*) FROM t"), 0L); a.setTransactionSuccessful(); a.endTransaction(); eq(one(b, "SELECT count(*) FROM t"), 2000L);
            b.beginTransactionNonExclusive(); eq(one(b, "SELECT max(x) FROM t"), 1999L); b.execSQL("INSERT INTO t VALUES(5000, '')"); eq(one(a, "SELECT max(x) FROM t"), 1999L);
            // two cannot write at the same time
            a.rawQuery("PRAGMA busy_timeout = 1", null).moveToFirst(); try { a.execSQL("DELETE FROM t"); eq(1, 2); } catch (SQLiteDatabaseLockedException e) { eq(e.getMessage().startsWith("database is locked (code 5 SQLITE_BUSY"), true); }
            b.setTransactionSuccessful(); b.endTransaction(); eq(one(a, "SELECT max(x) FROM t"), 5000L);
            // the last one to go puts everything in order
            a.close(); eq(w.exists(), true); b.close(); eq(w.exists(), false); try (SQLiteDatabase c = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.OPEN_READONLY)) { eq(one(c, "SELECT count(*) FROM t"), 2001L); }
            // one that was never closed does not stand in the way of a new one with its name
            SQLiteDatabase old = SQLiteDatabase.openOrCreateDatabase(f, null); old.beginTransaction(); eq(f.delete(), true); SQLiteDatabase n = SQLiteDatabase.openOrCreateDatabase(f, null); n.execSQL("CREATE TABLE u(x)"); n.close(); old.endTransaction(); old.close();
        });
        s.test("a long query steps aside, and ends when it is told to", () -> {
            File f = new File(s.getCacheDir(), "old.db"); SQLiteDatabase.deleteDatabase(f); String count = "WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x+1 FROM n WHERE x<%d) SELECT %s FROM n";
            try (SQLiteDatabase d = SQLiteDatabase.openDatabase(f.getPath(), null, SQLiteDatabase.CREATE_IF_NECESSARY | SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING); SQLiteDatabase e = SQLiteDatabase.create(null)) {
                d.execSQL("CREATE TABLE t(x INTEGER)"); e.execSQL("CREATE TABLE u(x INTEGER)");
                // three of them at the same time: a count, a window full of rows, and one that writes. This thread goes on with a database of its own
                long[] got = new long[3]; Throwable[] bad = new Throwable[1]; List<Thread> l = new ArrayList<>();
                java.util.function.BiConsumer<Integer, java.util.concurrent.Callable<Long>> go = (k, c) -> { Thread t = new Thread(() -> { try { got[k] = c.call(); } catch (Throwable x) { bad[0] = x; } }); t.start(); l.add(t); };
                go.accept(0, () -> one(d, String.format(count, 1_500_000, "sum(x)")));
                go.accept(1, () -> { try (Cursor c = d.rawQuery(String.format(count, 400_000, "x"), null)) { long n = c.getCount(); c.moveToPosition(399_000); return n + c.getLong(0); } });
                go.accept(2, () -> { d.execSQL("INSERT INTO t " + String.format(count, 200_000, "x")); return one(d, "SELECT count(*) FROM t"); });
                long most = 0, turns = 0, last = System.nanoTime();
                while (l.stream().anyMatch(Thread::isAlive)) { Thread.sleep(1); e.execSQL("INSERT INTO u VALUES(1)"); turns++; long now = System.nanoTime(); most = Math.max(most, now - last); last = now; }
                if (bad[0] != null) throw new Exception(bad[0]);
                eq(got[0], 1_500_000L * 1_500_001 / 2); eq(got[1], 400_000L + 399_001); eq(got[2], 200_000L); eq(one(e, "SELECT count(*) FROM u"), turns); android.util.Log.i("Suite", "a long query: " + turns + " turns, the longest " + most / 1000 + " us"); eq(turns > 10, true);
                // one that never ends
                for (String q : new String[] { String.format(count, Long.MAX_VALUE, "count(*)"), String.format(count, Long.MAX_VALUE, "x") }) {
                    android.os.CancellationSignal no = new android.os.CancellationSignal(); Thread t = new Thread(() -> { try { Thread.sleep(60); } catch (InterruptedException x) { } no.cancel(); }); t.start();
                    try (Cursor c = d.rawQuery(q, null, no)) { c.getCount(); eq(1, 2); } catch (android.os.OperationCanceledException x) { }
                    t.join(); eq(one(d, "SELECT count(*) FROM t"), 200_000L);
                }
            }
        });
        s.test("numbers and text in databases", () -> {
            try (SQLiteDatabase d = SQLiteDatabase.create(null); Cursor c = d.rawQuery("SELECT 1.0/3, 100000000.0, '0x1f', ' 42abc', x'0102', NULL, 9223372036854775807", null)) {
                c.moveToFirst(); eq(c.getString(0), "0.333333"); eq(c.getString(1), "1e+08"); eq(c.getLong(2), 31L); eq(c.getInt(3), 42); eq(c.getBlob(4).length, 2); eq(c.getString(5), null); eq(c.getInt(5), 0); eq(c.getLong(6), Long.MAX_VALUE); eq(c.getDouble(3), 42.0);
                try { c.getString(4); eq(1, 2); } catch (SQLiteException e) { } try { c.getInt(4); eq(1, 2); } catch (SQLiteException e) { }
                try { d.rawQuery("SELECT * FROM missing", null); eq(1, 2); } catch (SQLiteException e) { eq(e.getMessage(), "no such table: missing (code 1 SQLITE_ERROR): , while compiling: SELECT * FROM missing"); }
            }
        });
    }

    /** A feed for which so many videos of 4 MB are fetched, one after the other: what does it write to the disk? */
    static void feed(Suite s, int n) throws Exception {
        File d = new File(s.getCacheDir(), "video"); d.mkdirs(); byte[] b = new byte[64 << 10]; new Random(1).nextBytes(b); int there = 0;
        for (int i = 0; i < n; i++) {
            File t = new File(d, i + ".tmp"), v = new File(d, i + ".mp4");
            try (FileOutputStream o = new FileOutputStream(t)) { for (int k = 0; k < 64; k++) { b[k] = (byte) i; o.write(b); } }
            eq(t.renameTo(v), true); eq(v.length(), 4L << 20); eq(read(v)[0], (byte) i);
        }
        for (String f : d.list()) if (f.endsWith(".mp4")) there++;
        android.util.Log.i("Suite", n + " videos, " + there + " are still there"); android.util.Log.i("Suite", "done");
    }
    /** Writes until somebody kills the process, for tests/kill.sh. After the start it says what it has found. */
    static void loop(Suite s) throws Exception {
        String w = Suite.prop("debug.write"); if (w.startsWith("video ")) { feed(s, Integer.parseInt(w.substring(6))); return; }
        SQLiteDatabase d = s.openOrCreateDatabase("kill.db", 0, null);
        d.execSQL("CREATE TABLE IF NOT EXISTS t(a INTEGER PRIMARY KEY, b BLOB)"); d.execSQL("CREATE TABLE IF NOT EXISTS n(a INTEGER)");
        String ok; try (Cursor q = d.rawQuery("PRAGMA integrity_check", null)) { q.moveToFirst(); ok = q.getString(0); }
        android.content.SharedPreferences p = s.getSharedPreferences("kill", 0);
        long n = one(d, "SELECT count(*) FROM t");
        android.util.Log.i("Suite", "found " + n + " rows, twice " + one(d, "SELECT count(*) FROM n") + ", preferences " + p.getLong("n", 0) + ", check " + ok);
        d.execSQL("PRAGMA cache_size=8");
        Random r = new Random();
        while (true) {
            // every row is in both tables, or in none
            int k = r.nextInt(10) == 0 ? 200 : 1 + r.nextInt(5);
            d.beginTransaction();
            try { for (int i = 0; i < k; i++) { d.execSQL("INSERT INTO t(b) VALUES(randomblob(700))"); d.execSQL("INSERT INTO n VALUES(1)"); } d.setTransactionSuccessful(); } finally { d.endTransaction(); }
            n += k;
            p.edit().putLong("n", n).commit();
            android.util.Log.i("Suite", "rows " + n);
        }
    }
}
