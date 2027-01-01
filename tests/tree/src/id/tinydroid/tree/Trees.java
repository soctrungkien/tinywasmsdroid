package id.tinydroid.tree;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Keeps what an app keeps that got its settings from a server as JSON and read them with Gson into Object: maps like Gson's LinkedTreeMap (the same nine
 * fields in a node, balanced in the same way), lists, boxed numbers, and a new string for each key. It shows how small pages of the Java heap
 * get. About 25 MB.
 */
public final class Trees extends Activity {
    static final class Node {
        Node parent, left, right, next, prev;
        final String key;
        final int hash;
        Object value;
        int height = 1;
        Node(Node parent, String key, int hash, Node next, Node prev) {
            this.parent = parent; this.key = key; this.hash = hash; this.next = next; this.prev = prev;
            if (prev != null) { prev.next = this; next.prev = this; }
        }
    }
    static final class Tree {
        Node root;
        int size, changes;
        final Node header;
        Tree() { header = new Node(null, null, 0, null, null); header.next = header.prev = header; }
        void put(String key, Object value) {
            Node at = root;
            int c = 0;
            while (at != null) {
                c = key.compareTo(at.key);
                if (c == 0) { at.value = value; return; }
                Node n = c < 0 ? at.left : at.right;
                if (n == null) break;
                at = n;
            }
            Node n = new Node(at, key, 0, header, header.prev);
            n.value = value;
            if (at == null) root = n; else { if (c < 0) at.left = n; else at.right = n; balance(at); }
            size++;
            changes++;
        }
        static int h(Node n) { return n == null ? 0 : n.height; }
        void replace(Node a, Node b) {
            Node p = a.parent;
            a.parent = null;
            if (b != null) b.parent = p;
            if (p == null) root = b; else if (p.left == a) p.left = b; else p.right = b;
        }
        void turn(Node r, boolean left) {
            Node p = left ? r.right : r.left, m = left ? p.left : p.right;
            if (left) r.right = m; else r.left = m;
            if (m != null) m.parent = r;
            replace(r, p);
            if (left) p.left = r; else p.right = r;
            r.parent = p;
            r.height = Math.max(h(r.left), h(r.right)) + 1;
            p.height = Math.max(h(p.left), h(p.right)) + 1;
        }
        void balance(Node n) {
            for (; n != null; n = n.parent) {
                int d = h(n.left) - h(n.right);
                if (d == -2) { if (h(n.right.left) > h(n.right.right)) turn(n.right, false); turn(n, true); return; }
                if (d == 2) { if (h(n.left.right) > h(n.left.left)) turn(n.left, true); turn(n, false); return; }
                n.height = Math.max(h(n.left), h(n.right)) + 1;
            }
        }
    }
    static final String[] WORDS = "enable max min feed video player cache size timeout retry count url host list item config type name version group experiment preload buffer bitrate quality live comment share search user profile time interval threshold strategy android default switch style color text icon width height scene model network speed level".split(" ");
    static final Random R = new Random(7);
    static String key() {
        StringBuilder b = new StringBuilder(WORDS[R.nextInt(WORDS.length)]);
        for (int k = R.nextInt(3) + 1; k > 0; k--) b.append('_').append(WORDS[R.nextInt(WORDS.length)]);
        return b.toString();
    }
    /** One settings object as text, some levels deep */
    static void write(StringBuilder b, int depth) {
        int k = R.nextInt(depth == 0 ? 8 : 12);
        if (k >= 8) {
            boolean list = k == 11;
            b.append(list ? '[' : '{');
            // the entries of a list look alike
            String[] keys = new String[R.nextInt(6) + 2];
            for (int i = 0; i < keys.length; i++) keys[i] = key();
            for (int i = 0, n = R.nextInt(8) + 1; i < n; i++) {
                if (i > 0) b.append(',');
                if (!list) { b.append('"').append(key()).append("\":"); write(b, depth - 1); continue; }
                b.append('{');
                for (int j = 0; j < keys.length; j++) { b.append(j > 0 ? ",\"" : "\"").append(keys[j]).append("\":"); write(b, 0); }
                b.append('}');
            }
            b.append(list ? ']' : '}');
        } else if (k < 2) b.append(R.nextBoolean());
        else if (k < 5) b.append(R.nextInt(k == 2 ? 2 : k == 3 ? 100 : 100000));
        else if (k == 5) b.append(R.nextInt(1000) / 100.0);
        else if (k == 6) b.append('"').append(key()).append('"');
        else b.append("\"https://p").append(R.nextInt(20)).append(".example.com/obj/").append(Long.toHexString(R.nextLong())).append("/").append(key()).append(".json\"");
    }
    static Object read(android.util.JsonReader r) throws Exception {
        switch (r.peek()) {
            case BEGIN_OBJECT: { Tree t = new Tree(); r.beginObject(); while (r.hasNext()) { String k = r.nextName(); t.put(new String(k.toCharArray()), read(r)); } r.endObject(); return t; }
            case BEGIN_ARRAY: { List<Object> l = new ArrayList<>(); r.beginArray(); while (r.hasNext()) l.add(read(r)); r.endArray(); return l; }
            case BOOLEAN: return r.nextBoolean();
            case NUMBER: return r.nextDouble();
            default: return r.nextString();
        }
    }
    static final Tree ALL = new Tree();
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        TextView t = new TextView(this);
        setContentView(t);
        try {
            Runtime m = Runtime.getRuntime();
            int n = 0;
            for (; n < 40000 && (n % 100 != 0 || m.totalMemory() - m.freeMemory() < 25 << 20); n++) {
                StringBuilder s = new StringBuilder("{\"" + key() + "\":");
                write(s, 4);
                ALL.put(key() + "_" + n, read(new android.util.JsonReader(new StringReader(s.append('}').toString()))));
            }
            t.setText(n + " settings, " + (m.totalMemory() - m.freeMemory() >> 10) + " KiB");
            android.util.Log.i("tree", t.getText().toString());
        } catch (Exception e) { throw new RuntimeException(e); }
    }
}
