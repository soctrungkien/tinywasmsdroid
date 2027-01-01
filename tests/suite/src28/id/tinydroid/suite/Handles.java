package id.tinydroid.suite;

import java.lang.invoke.*;
import java.nio.*;
import java.util.*;

/** Method handles and VarHandles. The class is found by its name (Other), because it is compiled after the others. */
class Handles implements Runnable {
    interface Greets { default String hello(String n, int k) { return "hello " + n + k + end(); } String end(); }
    static class Top { String name() { return "top"; } }
    static class Bottom extends Top {
        String name() { return "bottom"; }
        static MethodHandle origin() throws Exception { return MethodHandles.lookup().findSpecial(Top.class, "name", MethodType.methodType(String.class), Bottom.class); }
    }
    static long sum(int a, long b, double c, String d) { return a + b + (long) c + d.length(); }
    static String joined(String... s) { return String.join("+", s); }
    static String fails(int n) { throw new IllegalStateException("n" + n); }
    static String caught(IllegalStateException e, int n) { return e.getMessage() + n; }
    int number = 5; long big; short small; volatile Object thing; static int fixed = 1; static String word = "a";
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    interface T { void run() throws Throwable; }
    static void wrong(Class<?> c, T t) { try { t.run(); } catch (Throwable e) { eq(e.getClass(), c); return; } throw new AssertionError("no " + c); }

    @Override public void run() { try { handles(); vars(); } catch (RuntimeException | Error e) { throw e; } catch (Throwable e) { throw new RuntimeException(e); } }

    void handles() throws Throwable {
        MethodHandles.Lookup l = MethodHandles.lookup();
        MethodHandle j = l.findStatic(Handles.class, "sum", MethodType.methodType(long.class, int.class, long.class, double.class, String.class));
        eq((long) j.invokeExact(1, 2L, 3.5, "abcd"), 10L);
        // each argument and the result as another type: wider, in a box, out of one
        eq((Object) j.invoke((short) 1, 2, 3f, (Object) "abcd"), 10L); eq((double) j.invoke((Integer) 1, (Long) 2L, (Double) 3.5, "abcd"), 10.0);
        eq(j.invokeWithArguments(1, 2L, 3.5, "abcd"), 10L); eq(j.invokeWithArguments(Arrays.asList(1, 2L, 3.0, "")), 6L);
        wrong(WrongMethodTypeException.class, () -> { Object o = j.invokeExact(1, 2L, 3.5, "abcd"); }); wrong(WrongMethodTypeException.class, () -> j.invoke(1)); wrong(ClassCastException.class, () -> j.invoke((Object) "x", 2L, 3.5, "abcd")); wrong(NullPointerException.class, () -> j.invoke((Integer) null, 2L, 3.5, "abcd"));
        MethodHandle n = l.findVirtual(Top.class, "name", MethodType.methodType(String.class));
        eq((String) n.invokeExact((Top) new Bottom()), "bottom"); eq((String) Bottom.origin().invoke(new Bottom()), "top"); eq((String) n.bindTo(new Top()).invokeExact(), "top"); wrong(NullPointerException.class, () -> { String s = (String) n.invokeExact((Top) null); });
        eq((String) l.findConstructor(String.class, MethodType.methodType(void.class, char[].class)).invokeExact("fresh".toCharArray()), "fresh");
        eq(((ArrayList<?>) l.findConstructor(ArrayList.class, MethodType.methodType(void.class, Collection.class)).invoke(List.of(1, 2))).size(), 2);
        MethodHandle g = l.findStatic(Handles.class, "joined", MethodType.methodType(String.class, String[].class));
        eq((String) g.invoke("a", "b", "c"), "a+b+c"); eq((String) g.invoke(), ""); eq((String) g.asCollector(String[].class, 2).asSpreader(Object[].class, 2).invoke(new Object[] { "x", "y" }), "x+y");
        // handles that the platform builds out of others
        MethodHandle c = l.findVirtual(String.class, "concat", MethodType.methodType(String.class, String.class));
        eq((String) MethodHandles.insertArguments(j.asType(MethodType.methodType(Object.class, int.class, long.class, double.class, String.class)), 1, 5L).invoke(1, 1.0, "z").toString(), "8");
        eq((String) MethodHandles.permuteArguments(c, MethodType.methodType(String.class, String.class, String.class), 1, 0).invokeExact("a", "b"), "ba"); eq((String) MethodHandles.dropArguments(c, 0, long.class, Object.class).invokeExact(1L, (Object) this, "a", "b"), "ab");
        MethodHandle len = l.findVirtual(String.class, "length", MethodType.methodType(int.class)); eq((int) MethodHandles.filterReturnValue(c, len).invokeExact("ab", "c"), 3);
        MethodHandle fails = l.findStatic(Handles.class, "fails", MethodType.methodType(String.class, int.class)), empty = l.findVirtual(String.class, "isEmpty", MethodType.methodType(boolean.class));
        eq((String) MethodHandles.catchException(fails, IllegalStateException.class, l.findStatic(Handles.class, "caught", MethodType.methodType(String.class, IllegalStateException.class, int.class))).invokeExact(4), "n44");
        MethodHandle w = MethodHandles.guardWithTest(empty, MethodHandles.dropArguments(MethodHandles.constant(String.class, "nothing"), 0, String.class), MethodHandles.identity(String.class)); eq((String) w.invokeExact(""), "nothing"); eq((String) w.invokeExact("content"), "content");
        try { fails.invoke(3); eq(1, 2); } catch (IllegalStateException e) { eq(e.getMessage(), "n3"); eq(e.getStackTrace()[0].getMethodName(), "fails"); }
        // fields, and elements of arrays
        MethodHandle a = l.findGetter(Handles.class, "number", int.class), b = l.findSetter(Handles.class, "number", int.class); b.invokeExact(this, 77); eq((int) a.invokeExact(this), 77); eq((long) a.invoke(this), 77L);
        l.findStaticSetter(Handles.class, "word", String.class).invokeExact("b"); eq((String) l.findStaticGetter(Handles.class, "word", String.class).invokeExact(), "b");
        long[] x = { 1, 2 }; MethodHandles.arrayElementSetter(long[].class).invokeExact(x, 1, 9L); eq((long) MethodHandles.arrayElementGetter(long[].class).invokeExact(x, 1), 9L);
        // what libraries for the network do with interfaces: the body that an interface has itself, for an object that a proxy stands for
        java.lang.reflect.Method m = Greets.class.getMethod("hello", String.class, int.class); java.lang.reflect.Constructor<MethodHandles.Lookup> k = MethodHandles.Lookup.class.getDeclaredConstructor(Class.class, int.class); k.setAccessible(true);
        Greets s = (Greets) java.lang.reflect.Proxy.newProxyInstance(Greets.class.getClassLoader(), new Class<?>[] { Greets.class }, (p, y, z) -> y.isDefault() ? k.newInstance(Greets.class, -1).unreflectSpecial(y, Greets.class).bindTo(p).invokeWithArguments(z) : "!");
        eq(s.hello("world", 3), "hello world3!"); eq(l.revealDirect(n).getName(), "name"); eq(l.revealDirect(a).reflectAs(java.lang.reflect.Field.class, l).getName(), "number"); eq(n.type().toString(), "(Top)String");
        for (int i = 0; i < 20000; i++) if ((long) j.invokeExact(i, 2L, 0.0, "") != i + 2) throw new AssertionError(i);
    }

    void vars() throws Throwable {
        MethodHandles.Lookup l = MethodHandles.lookup();
        VarHandle i = l.findVarHandle(Handles.class, "number", int.class), g = l.findVarHandle(Handles.class, "big", long.class), p = l.findVarHandle(Handles.class, "small", short.class), o = l.findVarHandle(Handles.class, "thing", Object.class), t = l.findStaticVarHandle(Handles.class, "fixed", int.class);
        i.set(this, 5); eq((int) i.getVolatile(this), 5); eq(i.compareAndSet(this, 5, 6), true); eq(i.compareAndSet(this, 5, 7), false); eq((int) i.compareAndExchange(this, 6, 8), 6); eq((int) i.getAndAdd(this, 2), 8); eq((int) i.getAndBitwiseOr(this, 5), 10); eq((int) i.getAndSet(this, 1), 15); eq(number, 1);
        g.setRelease(this, 1L << 40); eq((long) g.getAndAdd(this, 1L), 1L << 40); eq(g.weakCompareAndSetPlain(this, big, -1L), true); eq((long) g.getAcquire(this), -1L); g.setOpaque(this, 3); eq(big, 3L);
        p.set(this, (short) -1); eq((short) p.getAndAdd(this, (short) -32768), (short) -1); eq(small, (short) 32767); eq((int) (short) p.get(this), 32767);
        o.set(this, "one"); eq(o.compareAndSet(this, "one", (Object) "two"), true); eq(o.getAndSet(this, null), "two"); eq(thing, null); wrong(UnsupportedOperationException.class, () -> o.getAndAdd(this, "x")); wrong(NullPointerException.class, () -> i.set((Handles) null, 1));
        t.set(4); eq((int) t.getAndBitwiseXor(1), 4); eq(fixed, 5);
        VarHandle a = MethodHandles.arrayElementVarHandle(String[].class), n = MethodHandles.arrayElementVarHandle(long[].class); String[] s = { "a", "b" }; long[] m = new long[5000];
        a.setVolatile(s, 1, "c"); eq((String) a.getVolatile(s, 1), "c"); eq(a.compareAndSet(s, 0, "a", "z"), true); eq(s[0], "z"); n.setRelease(m, 4999, 7L); eq((long) n.getAndAdd(m, 4999, 1L), 7L); eq(m[4999], 8L); wrong(ArrayIndexOutOfBoundsException.class, () -> a.get(s, 2));
        for (ByteOrder r : new ByteOrder[] { ByteOrder.BIG_ENDIAN, ByteOrder.LITTLE_ENDIAN }) {
            byte[] b = new byte[16]; VarHandle v = MethodHandles.byteArrayViewVarHandle(int[].class, r), w = MethodHandles.byteBufferViewVarHandle(short[].class, r); v.set(b, 3, 0x01020304); eq(ByteBuffer.wrap(b).order(r).getInt(3), 0x01020304); eq((int) v.get(b, 3), 0x01020304); wrong(IndexOutOfBoundsException.class, () -> v.get(b, 13)); wrong(IllegalStateException.class, () -> v.getVolatile(b, 3));
            for (ByteBuffer q : new ByteBuffer[] { ByteBuffer.wrap(b), ByteBuffer.allocateDirect(16) }) { w.set(q, 2, (short) -2); eq((short) w.get(q, 2), (short) -2); eq(q.order(r).getShort(2), (short) -2); wrong(ReadOnlyBufferException.class, () -> w.set(q.asReadOnlyBuffer(), 2, (short) 1)); }
        }
        eq((int) MethodHandles.varHandleExactInvoker(VarHandle.AccessMode.GET, i.accessModeType(VarHandle.AccessMode.GET)).invokeExact(i, this), 1); eq((int) i.toMethodHandle(VarHandle.AccessMode.GET_VOLATILE).invoke(this), 1);
        // sixteen threads that count together
        i.set(this, 0); Thread[] h = new Thread[16]; for (int k = 0; k < 16; k++) (h[k] = new Thread(() -> { for (int x = 0; x < 2000; x++) { int y; do y = (int) i.getVolatile(this); while (!i.compareAndSet(this, y, y + 1)); } })).start(); for (Thread x : h) x.join(); eq(number, 32000);
    }
}
