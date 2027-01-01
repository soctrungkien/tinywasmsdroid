#!/usr/bin/env python3
"""make.py <version> <folder>: classes for tests/together, a program that computes a number. Another version has the same names, but its methods, fields and classes come in
another order, some are missing or new, and the numbers in them are others: whoever uses what was learned about the one for the other computes something else, or falls."""
import os, random, sys
v, out = int(sys.argv[1]), sys.argv[2]; r = random.Random(v * 7919); N = 160 + v * 11
os.makedirs(out, exist_ok=True)
for i in range(N):
    kinds = ["int", "long", "String", "int[]", "Base", "double"]; fields = [(f"f{k}", kinds[k % 6]) for k in range(r.randrange(6, 12))]; r.shuffle(fields)
    name = lambda t, n=0: [f for f, k in fields if k == t][n]
    a, b, c = r.randrange(3, 999) | 1, r.randrange(1, 99), r.randrange(1, 14); o = r.randrange(N)
    m = [
        f"  public int work(int x) {{ {name('int')} += x * {a}; {name('long')} ^= (long) {name('int')} << {c}; return {name('int')} ^ (int) ({name('long')} >>> {b % 30}); }}",
        f"  public int fill(Base d) {{ {name('Base')} = d; {name('int[]')}[{b % 16}] += d.work({b}); return {name('int[]')}[{b % 16}] - {name('int[]')}[{a % 16}]; }}",
        f"  public int text(int x) {{ {name('String')} = \"v{v}k{i}-\" + (x & 63); return {name('String')}.hashCode() + ({name('Base')} == null ? {b} : {name('Base')}.work(x)); }}",
        f"  static int still(int x) {{ count += x ^ {a}; return count * {a} + {b}; }}",
        f"  public double split(int x) {{ {name('double')} = {name('double')} / 2 + x % {a}; return {name('double')}; }}",
        f"  public int past(int x) {{ try {{ return {name('int[]')}[(x & 15) + ((x & 255) == {b} ? 16 : 0)]; }} catch (ArrayIndexOutOfBoundsException e) {{ return -{a}; }} }}",
        f"  public int chain(int x) {{ int s = K{o}.still(x); for (int j = 0; j < {c}; j++) s = s * 31 + work(j ^ s); return s; }}",
    ] + [f"  int more{k}(int x) {{ return x * {r.randrange(1, 9999)} + {name('int')}; }}" for k in range(r.randrange(5))]
    r.shuffle(m)
    open(f"{out}/K{i}.java", "w").write(f"package id.tinydroid.together;\nclass K{i} implements Base {{\n  static int count = {b};\n" + "".join(f"  {t} {f}{' = new int[16]' if t == 'int[]' else ''};\n" for f, t in fields) + "\n".join(m) + "\n}\n")
order = list(range(N)); r.shuffle(order)
open(f"{out}/Base.java", "w").write("package id.tinydroid.together;\ninterface Base { int work(int x); int fill(Base d); int text(int x); double split(int x); int past(int x); int chain(int x); }\n")
open(f"{out}/Sums.java", "w").write(f"""package id.tinydroid.together;
/** What comes out is the same everywhere: `main` says it for an ordinary Java machine. */
public class Sums {{
  static final int VERSION = {v};
  final Base[] d = new Base[{N}];
""" + "".join(f"  void make{k}() {{ {' '.join(f'd[{i}] = new K{i}();' for i in order[k * 40:k * 40 + 40])} }}\n" for k in range((N + 39) // 40)) + f"""  Sums() {{ {' '.join(f'make{k}();' for k in range((N + 39) // 40))} }}
  long round(int n) {{
    long s = n;
    for (int j = 0; j < 40; j++) for (int i = 0; i < d.length; i++) {{
      Base a = d[i], b = d[(int) ((i * 31L + j * 7 + n) % d.length)]; int x = i * 131 + j * 17 + n;
      s = s * 31 + a.work(x); s = s * 31 + a.past(x); if (a != b) s = s * 31 + a.fill(b); s = s * 31 + a.chain(x & 7); s = s * 31 + (long) a.split(x); if ((j & 3) == 0) s = s * 31 + a.text(x & 1);
    }}
    return s;
  }}
  public static void main(String[] a) {{ Sums h = new Sums(); for (int i = 0; i < Integer.parseInt(a[0]); i++) System.out.println("version " + VERSION + " round " + i + ": " + h.round(i)); }}
}}
""")
