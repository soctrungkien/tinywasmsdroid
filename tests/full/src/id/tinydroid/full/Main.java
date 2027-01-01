package id.tinydroid.full;

import android.app.Activity;
import android.database.DatabaseUtils;
import android.database.sqlite.*;
import android.os.Bundle;
import android.util.Log;
import java.io.File;

/** Writes into a database until the disk is full, with a trigger, in every mode of the journal: in many transactions, and in one long statement that stands aside in the
 *  middle. What was there before has to be there afterwards. (tests/full.sh) */
public class Main extends Activity {
    static long one(SQLiteDatabase d, String q) { return DatabaseUtils.longForQuery(d, q, null); }
    static String state(SQLiteDatabase d) { return one(d, "SELECT count(*) FROM t") + " " + one(d, "SELECT count(*) FROM s") + " " + DatabaseUtils.stringForQuery(d, "PRAGMA integrity_check", null); }
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        new Thread(() -> {
            for (String mode : new String[] { "TRUNCATE", "DELETE", "PERSIST", "WAL" }) for (boolean big : new boolean[] { false, true }) {
                String r;
                try { r = run(mode, big); } catch (Throwable e) { r = "FAILED " + Log.getStackTraceString(e); }
                Log.i("Full", mode + (big ? ", one statement: " : ", many transactions: ") + r);
            }
            Log.i("Full", "done");
        }).start();
    }
    String run(String mode, boolean big) {
        File f = new File(getFilesDir(), "x.db"); SQLiteDatabase.deleteDatabase(f); SQLiteDatabase d = SQLiteDatabase.openOrCreateDatabase(f, null); boolean wal = mode.equals("WAL");
        if (wal) d.enableWriteAheadLogging(); else DatabaseUtils.stringForQuery(d, "PRAGMA journal_mode=" + mode, null);
        d.execSQL("CREATE TABLE t(a INTEGER PRIMARY KEY, b BLOB)"); d.execSQL("CREATE TABLE s(n)"); d.execSQL("CREATE TRIGGER g AFTER INSERT ON t BEGIN INSERT INTO s VALUES(new.a); END");
        long all = 0; boolean full = false;
        if (big) {
            d.execSQL("INSERT INTO t(b) VALUES(randomblob(900))"); all = 1;
            try { d.execSQL("INSERT INTO t(b) WITH RECURSIVE n(x) AS (SELECT 1 UNION ALL SELECT x+1 FROM n WHERE x<300000) SELECT randomblob(900) FROM n"); } catch (SQLiteFullException e) { full = true; }
        } else while (!full && all < 40000) {
            d.beginTransaction(); try { for (int k = 0; k < 100; k++) d.execSQL("INSERT INTO t(b) VALUES(randomblob(9000))"); d.setTransactionSuccessful(); } catch (SQLiteFullException e) { full = true; }
            // (what SQLite has rolled back itself cannot be rolled back again)
            try { d.endTransaction(); } catch (SQLiteFullException e) { full = true; } catch (SQLiteException e) { if (!full) throw e; }
            if (!full) all += 100;
        }
        String want = all + " " + all + " ok", got = state(d);
        if (!full || !got.equals(want)) return "FAILED full " + full + ", got " + got + ", want " + want;
        // (what is in the log cannot get out of it before there is room again)
        if (wal) { d.close(); return "ok " + got; }
        d.close(); d = SQLiteDatabase.openOrCreateDatabase(f, null); got = state(d); if (!got.equals(want)) return "FAILED opened again " + got + ", want " + want;
        d.execSQL("DELETE FROM t WHERE a>10"); d.execSQL("INSERT INTO t(b) VALUES(x'00')"); d.close(); return "ok " + got;
    }
}
