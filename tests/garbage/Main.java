import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

/** Keeps so many MB alive, changes them all the time and makes garbage. What it prints does not depend on the collector. */
class Garbage {
    static class Node { Node left, right, up; Object what; int key; long more; Node(int k) { key = k; } }
    static class Row { String name; List<Object> parts = new ArrayList<>(); Map<String, Object> more; int[] few = new int[6]; Row next; }
    final Row[] rows;
    final HashMap<Integer, String> names = new HashMap<>();
    final LinkedList<Node> chain = new LinkedList<>();
    final Object[] big;
    final Node[] trees;
    long seed = 88172645463325252L, sum;
    int made;
    int rnd(int n) { seed ^= seed << 13; seed ^= seed >>> 7; seed ^= seed << 17; return (int) ((seed >>> 33) % n); }
    /** About 1 MB for each of `mb`: two thirds of it are rows with their lists, maps and strings, the rest trees, names, a chain and arrays of 44 KB. */
    Garbage(int mb) {
        rows = new Row[mb * 500]; trees = new Node[mb * 22]; big = new Object[mb];
        for (int i = 0; i < rows.length; i++) rows[i] = row(i);
        for (int i = 0; i < trees.length; i++) trees[i] = tree(6, null);
        for (int i = 0; i < mb * 450; i++) names.put(i, "name " + i);
        for (int i = 0; i < mb * 450; i++) chain.add(new Node(i));
        for (int i = 0; i < big.length; i++) big[i] = block(i);
    }
    Object block(int i) { if ((i & 1) == 0) return new int[11000]; Object[] o = new Object[11000]; for (int k = 0; k < o.length; k += 5) o[k] = rows[rnd(rows.length)]; return o; }
    Row row(int i) {
        Row r = new Row(); made++;
        r.name = "row " + i + " of " + made;
        for (int k = 0; k < 6; k++) r.parts.add(k % 3 == 0 ? (Object) Integer.valueOf(1000 + made + k) : k % 3 == 1 ? r.name + k : new Node(k));
        if ((i & 3) == 0) { r.more = new HashMap<>(); for (int k = 0; k < 5; k++) r.more.put("key" + k, r.parts.get(k)); }
        r.next = rows[rnd(rows.length)]; if (r.next != null) r.next.next = null; // short chains, or nothing would ever die
        return r;
    }
    Node tree(int deep, Node up) { Node n = new Node(deep); n.up = up; if (deep > 0) { n.left = tree(deep - 1, n); n.right = tree(deep - 1, n); } n.what = up; return n; }
    /** One picture's worth of it */
    void step(int k) {
        for (int i = 0; i < 40; i++) { int x = rnd(rows.length); rows[x] = row(x); }
        // old objects get to know old ones: nothing new is made
        for (int i = 0; i < 60; i++) { Row a = rows[rnd(rows.length)], b = rows[rnd(rows.length)]; Object o = a.parts.get(1); a.parts.set(1, b.parts.get(1)); b.parts.set(1, o); }
        for (int i = 0; i < 30; i++) { int a = rnd(rows.length), b = rnd(rows.length); Row o = rows[a]; rows[a] = rows[b]; rows[b] = o; }
        int t = rnd(trees.length); Node n = trees[t], l = n.left; n.left = n.right; n.right = l;
        if (k % 4 == 0) trees[t] = tree(6, null);
        for (int i = 0; i < 20; i++) { names.put(rnd(names.size()), "name " + k + "/" + i); chain.addLast(chain.removeFirst()); }
        if (k % 50 == 0) big[rnd(big.length)] = block(k / 50);
        // what lives for a moment
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 150; i++) { s.append(i).append(' ').append(rows[rnd(rows.length)].name); if (s.length() > 400) { sum += s.toString().hashCode(); s.setLength(0); } }
        ArrayList<Integer> v = new ArrayList<>(); for (int i = 0; i < 200; i++) v.add(rnd(100000)); sum += v.hashCode();
        Object[] z = v.toArray(); Arrays.sort(z); sum += (Integer) z[7];
    }
    long look() {
        long h = sum;
        for (Row r : rows) { h = h * 31 + r.name.hashCode() + r.few.length; for (Object o : r.parts) h = h * 31 + (o instanceof Node ? ((Node) o).key : o.hashCode()); if (r.more != null) h += r.more.size() + r.more.get("key1").hashCode(); if (r.next != null) h += r.next.name.hashCode(); }
        for (Node n : trees) h = h * 31 + count(n, null);
        for (Node n : chain) h = h * 31 + n.key;
        for (int i = 0; i < names.size(); i++) h = h * 31 + names.get(i).hashCode();
        for (Object b : big) if (b instanceof Object[]) { for (Object o : (Object[]) b) if (o != null) h = h * 31 + ((Row) o).name.hashCode(); } else h += ((int[]) b).length;
        return h;
    }
    int count(Node n, Node up) { if (n == null) return 0; if (n.up != up) throw new IllegalStateException("a tree is broken"); return 1 + count(n.left, n) + count(n.right, n); }
    /** all: as fast as it goes. Otherwise a picture every 16 ms, as in an app: then what counts is how late they are. */
    static int go(int mb, int steps, boolean all) {
        long a = System.nanoTime();
        Garbage s = new Garbage(mb);
        long b = System.nanoTime(), at = b, late = 0, worst = 0; int over = 0;
        for (int k = 0; k < steps; k++) {
            if (!all) {
                at += 16_000_000L;
                for (long w; (w = at - System.nanoTime()) > 0; ) try { Thread.sleep(w / 1000000, (int) (w % 1000000)); } catch (InterruptedException e) { return 1; }
            }
            s.step(k);
            if (!all) { long l = System.nanoTime() - at; late += l; worst = Math.max(worst, l); if (l > 8_000_000L) over++; }
        }
        long c = System.nanoTime();
        System.out.println("GARBAGE " + mb + (all ? "" : " beat") + " made " + (b - a) / 1000000 + " ms, changed " + (c - b) / 1000000 + " ms" + (all ? "" : ", a picture " + late / steps / 1000 + " us, worst " + worst / 1000 + " us, over 8 ms " + over) + ", sum " + Long.toHexString(s.look()));
        return 0;
    }
}
/** The main thread has a picture every 16 ms while somebody else fills the heap as fast as he can: how late are they, and how long does he take? */
class T30 { static int main() throws Exception {
    Garbage s = new Garbage(30); Garbage[] o = new Garbage[1]; int k = 0; long at = System.nanoTime(), worst = 0, late = 0; int over = 0;
    for (; k < 60; k++) { at += 16_000_000L; till(at); s.step(k); }
    long a = System.nanoTime(); Thread t = new Thread(() -> o[0] = new Garbage(400), "grows"); t.start(); at = System.nanoTime(); int n = 0; long made = 0;
    while (n < 240) { at += 16_000_000L; till(at); s.step(k++); n++; long now = System.nanoTime(), l = now - at; late += l; worst = Math.max(worst, l); if (l > 8_000_000L) over++; if (l > 16_000_000L) at = now; if (made == 0 && o[0] != null) made = now - a; }
    t.join(); System.out.println("GARBAGE 30 + 400 made " + made / 1000000 + " ms, changed " + worst / 1000000 + " ms at worst, a picture " + late / n / 1000 + " us, over 8 ms " + over + " of " + n + ", sum " + Long.toHexString(o[0].look()));
    return 0;
} static void till(long at) { for (long w; (w = at - System.nanoTime()) > 0; ) try { Thread.sleep(w / 1000000, (int) (w % 1000000)); } catch (InterruptedException e) { return; } } }
class S5 { static int main() { return Garbage.go(5, 12000, true); } }
class S15 { static int main() { return Garbage.go(15, 12000, true); } }
class S30 { static int main() { return Garbage.go(30, 12000, true); } }
class B30 { static int main() { return Garbage.go(30, 900, false); } }
/** One text of 20 MB made out of the other, as apps do that read their whole state at once: "heap: ... at most" is to be about two of them, not all twelve or half of them */
class P20 { static int main() {
    long a = System.nanoTime(), sum = 0; char[] last = new char[10 << 20];
    for (int k = 0; k < 24; k++) { char[] n = new char[10 << 20]; System.arraycopy(last, 0, n, 1, n.length - 1); n[0] = (char) ('a' + k); last = n; for (int i = 0; i < 2000; i++) sum += ("text " + i).hashCode(); }
    for (int i = 0; i < 24; i++) sum = sum * 31 + last[i];
    System.out.println("GARBAGE 20 made 0 ms, changed " + (System.nanoTime() - a) / 1000000 + " ms, sum " + Long.toHexString(sum));
    return 0;
} }
/** What is packed and what is in there only because of a Reference in there is found, too, when the app asks for it. Prints how many are left: with TINYDROID_STEPS none may be. */
class Forgets {
    static class Big { Object[] a = new Object[20]; Big next; }
    static int main() throws Exception {
        java.lang.ref.WeakReference<?>[] w = new java.lang.ref.WeakReference<?>[20000]; Big first = null, all = null; long sum = 0; int left = 0;
        for (int i = 0; i < w.length; i++) { Big b = new Big(); b.a[i % 20] = "of " + i; if (i % 2 == 0) { b.next = all; all = b; } else { b.next = first; first = b; } w[i] = new java.lang.ref.WeakReference<Big>(b); }
        // long enough for all of it to be packed
        for (int k = 0; k < 100; k++) { for (int i = 0; i < 2000; i++) sum += ("" + i).hashCode(); Thread.sleep(5); }
        first = null;
        for (int k = 0; k < 200; k++) { System.gc(); for (int i = 0; i < 2000; i++) sum += ("" + i).hashCode(); Thread.sleep(2); left = 0; for (int i = 1; i < w.length; i += 2) if (w[i].get() != null) left++; if (left == 0) break; }
        int n = 0, lost = 0; for (Big b = all; b != null; b = b.next) for (Object o : b.a) if (o != null) { n++; if (!o.toString().equals("of " + (w.length - 2 * n))) lost++; }
        for (int i = 0; i < w.length; i += 2) if (w[i].get() == null) lost++;
        System.out.println("GARBAGE: " + left + " are left of what nobody has, " + n + " of the others are there, " + lost + " wrong, sum " + Long.toHexString(n + lost));
        return left == 0 && lost == 0 ? 0 : 1;
    }
}
