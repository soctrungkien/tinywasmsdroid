package id.tinydroid.suite;

/** Loops long enough to be translated to machine code. What comes out was counted by the interpreter. */
public class Loops {
    int f; long g; Loops next; static int cnt; byte b; char ch; short sh; boolean z;
    interface Shape { int area(int k); }
    static class Square implements Shape { int s; Square(int s) { this.s = s; } public int area(int k) { return s * s + k; } }
    static class Circle implements Shape { int r; Circle(int r) { this.r = r; } public int area(int k) { return 3 * r * r - k; } }
    static class Polygon implements Shape { int a, t; Polygon(int a, int t) { this.a = a; this.t = t; } public int area(int k) { return a * t / 2 ^ k; } }
    int getF() { return f; } void setF(int v) { f = v; }
    static int fib(int n) { return n < 2 ? n : fib(n - 1) + fib(n - 2); }
    static int loops(int n) { int s = 0; for (int i = 0; i < n; i++) { s += i * 7; s ^= s >>> 3; if ((i & 15) == 0) s -= 11; } return s; }
    static long longs(int n) { long s = 1; for (int i = 1; i < n; i++) { s = s * 6364136223846793005L + i; s ^= s >>> 7; s += s % (i + 3) - s / 1000; } return s; }
    static int sieve(int n) { boolean[] a = new boolean[n]; int c = 0; for (int i = 2; i < n; i++) { if (!a[i]) { c++; for (int j = i + i; j < n; j += i) a[j] = true; } } return c; }
    static int fields(int n) { Loops a = new Loops(), b = new Loops(); a.next = b; b.next = a; for (int i = 0; i < n; i++) { a.f += i; a.next.f ^= a.f; a.next.g += a.f; a.b += 3; a.ch += 5; a.sh -= 7; a.z = !a.z; cnt++; a = a.next; } return a.f ^ b.f ^ (int) a.g ^ (int) b.g ^ a.b ^ a.ch ^ a.sh ^ (a.z ? 1 : 0) ^ cnt; }
    static int virt(int n) { Shape[] v = { new Square(3), new Circle(4), new Polygon(5, 6), new Square(8) }; int s = 0; for (int i = 0; i < n; i++) s += v[i & 3].area(i); return s; }
    static int mono(int n) { Shape v = new Square(3); int s = 0; for (int i = 0; i < n; i++) s += v.area(i); return s; }
    static int acc(int n) { Loops a = new Loops(); for (int i = 0; i < n; i++) a.setF(a.getF() + i); return a.getF(); }
    static int strs(int n) { int h = 0; String s = "halo dunia yang lebar"; for (int i = 0; i < n; i++) { for (int k = 0; k < s.length(); k++) h = h * 31 + s.charAt(k); } return h; }
    static int build(int n) { int h = 0; for (int i = 0; i < n; i++) { StringBuilder b = new StringBuilder(); b.append("a").append(i).append(':').append(i * 2); h = h * 31 + b.toString().hashCode(); } return h; }
    static double dbl(int n) { double s = 0; float f = 1; for (int i = 1; i < n; i++) { s += 1.0 / i * (i % 3 - 1); f = f * 1.0001f + (float) s; if (f > 1e6f) f = -f / 3; s += (int) f * 1e-9 + (long) (s * 1000) * 1e-12; } return s + f; }
    static int exc(int n) { int h = 0; int[] a = new int[8]; for (int i = 0; i < n; i++) { try { h += a[i & 15]; a[i & 7] += i; Object o = (i & 31) == 0 ? null : "x"; h += o.hashCode(); if ((i & 63) == 5) throw new IllegalStateException("e" + i); h += 100 / (i & 3); } catch (ArrayIndexOutOfBoundsException e) { h += 3; } catch (NullPointerException e) { h ^= 77; } catch (ArithmeticException e) { h += 9; } catch (IllegalStateException e) { h += e.getMessage().length(); } finally { h = h * 3 + 1; } } return h; }
    static int sw(int n) { int h = 0; for (int i = 0; i < n; i++) { switch (i & 7) { case 0: h += 1; break; case 1: h ^= 5; break; case 2: h *= 3; break; case 3: h -= i; break; case 5: h += 77; break; default: h++; } switch (h & 0xfff) { case 1: h += 3; break; case 100: h += 5; break; case 1000: h -= 5; break; case 2000: h ^= 9; break; case 3000: h += 8; break; case 4000: h -= 8; break; } } return h; }
    static synchronized int syn(int x) { return x + 1; }
    static int sync(int n) { int s = 0; Object o = new Object(); for (int i = 0; i < n; i++) { s = syn(s); synchronized (o) { s ^= i; } } return s; }
    static int types(int n) { Object[] v = { "s", 5, 7L, new int[3], new Square(2), null }; int h = 0; Object[] w = new Object[4]; for (int i = 0; i < n; i++) { Object o = v[i % 6]; if (o instanceof String) h++; if (o instanceof Number) h += 3; if (o instanceof Shape) h += ((Shape) o).area(i); if (o instanceof int[]) h += ((int[]) o).length; w[i & 3] = o; } return h + (w[1] == null ? 1 : 2); }
    /** Lists that are wanted among many that are not */
    static int garbage(int n) { Loops head = null; int s = 0; for (int i = 0; i < n; i++) { Loops c = new Loops(); c.f = i; if (i % 100 == 0) { c.next = head; head = c; } else { c.next = new Loops(); c.next.f = -i; s += c.next.f; } if (i % 20000 == 19999) { for (Loops x = head; x != null; x = x.next) s = s * 31 + x.f; head = null; } } return s; }
    /** Elements of many classes, and some that must not be there: how many of these */
    static int put(Object[][] to, Object[] v, int n) { int wrong = 0; for (int i = 0; i < n; i++) { Object[] a = to[i % to.length]; Object o = v[i / to.length % v.length]; try { a[i & 3] = o; if (a[i & 3] != o) return -1; } catch (ArrayStoreException e) { wrong++; } } return wrong; }
    /** Bit k of element i: is object i one of class k? */
    static int[] kinds(Class<?>[] c, Object[] v, int n) { int[] h = new int[v.length]; for (int r = 0; r < n; r++) for (int i = 0; i < v.length; i++) { int b = 0; for (int k = 0; k < c.length; k++) if (c[k].isInstance(v[i])) b |= 1 << k; if (r > 0 && b != h[i]) return null; h[i] = b; } return h; }
    static int deep(int n) { return n == 0 ? 0 : 1 + deep(n - 1); }
    static int bottomless(int n) { return bottomless(n + 1) + 1; }
    static void run(Suite s) {
        s.test("hot numbers", () -> {
            Suite.eq(fib(27), 196418); Suite.eq(loops(3000000), -1945528627); Suite.eq(longs(500000), 2242247671584845974L); Suite.eq(sieve(400000), 33860);
            Suite.eq(Double.doubleToRawLongBits(dbl(500000)), -4241902432818298880L); Suite.eq(sw(800000), -631805614); Suite.eq(strs(30000), -936249856);
        });
        s.test("hot objects", () -> {
            cnt = 0; Suite.eq(fields(500000), -1568660992); Suite.eq(virt(600000), -176313216); Suite.eq(mono(600000), -383526432); Suite.eq(acc(1000000), 1783293664);
            Suite.eq(build(30000), 1585968764); Suite.eq(sync(200000), 200000); Suite.eq(types(500000), -640419813); Suite.eq(garbage(400000), -2031439168);
        });
        s.test("hot elements and classes", () -> {
            Object[] v = { "s", 5, 7L, new StringBuilder(), new Square(1), new Circle(2), new int[1], new String[1], null };
            // nine objects for each: these many must not be there
            Suite.eq(put(new Object[][] { new Number[4], new Object[4], new CharSequence[4], new Shape[4], new Object[4][] }, v, 5 * 9 * 4000), (6 + 0 + 6 + 6 + 7) * 4000);
            int[] k = kinds(new Class<?>[] { Object.class, String.class, Number.class, CharSequence.class, Shape.class, Square.class, int.class, int[].class, Object[].class, String[].class, Cloneable.class, void.class }, v, 6000);
            Suite.eq(java.util.Arrays.toString(k), "[11, 5, 5, 9, 49, 17, 1153, 1793, 0]");
        });
        s.test("hot exceptions", () -> {
            Suite.eq(exc(30000), 1316842410);
            for (int i = 0; i < 40; i++) Suite.eq(deep(1500), 1500);
            for (int i = 0; i < 3; i++) try { bottomless(0); Suite.eq(1, 2); } catch (StackOverflowError e) { Suite.eq(e.getStackTrace().length > 100, true); }
        });
    }
}
