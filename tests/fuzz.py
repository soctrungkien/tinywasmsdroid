#!/usr/bin/env python3
"""fuzz.py OUT FIRST MANY [METHODS]: random Java programs, OUT/a<seed>/Main.java and OUT/Main.java, which calls them all. Whatever runs them has to
print the same, whether it interprets or translates.

Loops always end, but everything else may happen: exceptions out of any expression, objects of several classes behind one variable, classes
that come late and override what was never overridden before, numbers that overflow, NaN. Each method is called a few times, and what it
leaves in its variables becomes one line."""
import os, random, sys

R = random.Random(0)
def one(): return R.random()
def pick(*a): return R.choice(a)

INT = ['0', '1', '2', '3', '5', '7', '8', '13', '31', '32', '63', '64', '100', '127', '128', '255', '256', '1000', '32767', '32768', '65535', '(-1)', '(-2)', '(-7)', '(-128)', '(-32768)', '0x7fffffff', '0x80000000', '0x55555555', '123456789']
LONG = ['0L', '1L', '(-1L)', '7L', '31L', '100L', '4294967296L', '(-4294967296L)', '0x7fffffffffffffffL', '0x8000000000000000L', '0x123456789abcdefL', '2147483648L', '(-2147483649L)']
FLT = ['0f', '1f', '(-1f)', '0.5f', '2f', '3.25f', '1e10f', '(-1e-10f)', '1e38f', '(0f/0f)', '(1f/0f)', '16777216f']
DBL = ['0.0', '1.0', '(-1.0)', '0.5', '2.0', '3.25', '1e100', '(-1e-100)', '1e308', '(0.0/0.0)', '(-1.0/0.0)', '4294967296.0', '1e18']
PRIM = ['int', 'long', 'float', 'double']
ARR = ['int', 'long', 'float', 'double', 'byte', 'short', 'char', 'boolean']

class M:
    """One method"""
    def __init__(self, n):
        self.n = n; self.o = []; self.ind = 2; self.loops = 0; self.labels = []; self.k = 0
        self.v = {t: [f'{t[0]}{i}' for i in range(pick(2, 3, 4, 6))] for t in PRIM}
        self.arr = {t: f'a{t[:2]}' for t in ARR}
        self.fixed = []  # counters of loops
        self.objs = ['p0', 'p1', 'p2']
        self.lib = one() < 0.4  # does it ask the library for much?
    def put(self, s): self.o.append('    ' * self.ind + s)
    # ---- expressions ----
    # what the library does, a part of it in a few instructions of this machine
    def s(self, d=0):
        if d > 2 or one() < 0.35: return pick('s0', 's1', 's1', '"glass"', '((String) null)' if one() < 0.1 else 's0')
        return pick(f"s0.substring({self.i(d+1)} & 3)", f"(s1 + {self.i(d+1)})", f"new String(ach, {self.i(d+1)} & 7, {self.i(d+1)} & 3)", f"String.valueOf({self.l(d+1)})", f"s1.concat({self.s(d+1)})", f"new String({self.s(d+1)})",
            f"new StringBuilder().append({self.i(d+1)}).append('k').append({self.b(d+1)}).append({self.s(d+1)}).toString()", f"s1.replace('k', (char) {self.i(d+1)})", f"({self.b(d+1)} ? {self.s(d+1)} : {self.s(d+1)})", f"sb.append({self.i(d+1)}).toString()", "new String(new char[] { 'a', ach[1] })")
    def li(self, d):
        k = R.randrange(25)
        if k == 24: return f"(Thread.interrupted() ? 3 : {self.i(d+1)})"  # calls without arguments, here and below
        if k < 3: return f"new {pick(*ARR, 'Object', 'P', 'String')}[{pick(self.i(d+1) + ' & 31', self.i(d+1) + ' & 3', str(R.randrange(20)), self.i(d+1) + ' % 9')}].length"
        if k < 9: return pick(f"{self.s(d)}.length()", f"{self.s(d)}.hashCode()", f"({self.s(d)}.equals({self.s(d)}) ? 1 : {self.i(d+1)})", f"{self.s(d)}.indexOf({pick(chr(39) + 'k' + chr(39), self.i(d+1), self.s(d+1))})", f"{self.s(d)}.compareTo({self.s(d)})", f"({self.s(d)}.startsWith({self.s(d)}) ? 2 : 3)", f"{self.s(d)}.charAt({self.ix(d)})")
        if k == 9: return f"Math.abs({self.i(d+1)})"
        if k == 10: return f"Math.round({self.f(d+1)})"
        if k == 11: return f"Float.floatToIntBits({self.f(d+1)})"
        if k == 12: return f"(((Object) {self.p(d)}).getClass() {pick('==', '!=')} {pick('((Object) ' + self.p(d) + ').getClass()', 'Q.class')} ? 1 : 2)"
        if k == 13: return f"{self.p(d)}.getClass().getName().length()"
        if k < 17: return pick(f"ai.getAndAdd({self.i(d+1)})", "ai.incrementAndGet()", f"(ai.compareAndSet({pick('ai.get()', self.i(d+1))}, {self.i(d+1)}) ? 3 : 4)", "ai.get()")
        if k == 17: return f"((int) li.get({self.i(d+1)} & 7))"  # less than 0 is another exception in Android than in the JDK
        if k == 18: return f"((int) hm.get({self.i(d+1)} & 7))"
        if k == 19: return f"(System.identityHashCode({self.p(d)}) == System.identityHashCode({R.choice(self.objs)}) ? 5 : 6)"
        if k == 20: return pick(f"Integer.valueOf({self.i(d+1)}).hashCode()", f"Long.valueOf({self.l(d+1)}).hashCode()", f"Double.valueOf({self.d(d+1)}).hashCode()", f"(Integer.valueOf({self.i(d+1)}).equals((int) {self.i(d+1)}) ? 1 : 0)", f"Integer.parseInt(\"\" + {self.i(d+1)})")
        if k == 21: return f"(ar.compareAndSet({R.choice(self.objs)}, {R.choice(self.objs)}) ? 7 : 8)"
        if k == 22: return "li.size()"
        return f"(int) Math.{pick('floor', 'ceil', 'rint', 'abs')}({self.d(d+1)})"
    def lib_st(self):
        k = R.randrange(14); t = pick(*ARR)
        if k < 3: self.put(f"s1 = cut({self.s()});")
        elif k == 3: self.put(f"System.arraycopy({self.arr[t]}, {self.ix(1)}, {pick(self.arr[t], 'new ' + t + '[8]')}, {self.ix(1)}, {pick(self.i(1) + ' & 7', '3', self.i(2))});")
        elif k == 4: self.put(f"System.arraycopy({pick('aob', 'qs', 'ain')}, {self.ix(1)}, {pick('aob', 'qs')}, {self.ix(1)}, {self.i(1)} & 3);")
        elif k == 5: self.put(f"{self.arr[t]} = Arrays.copyOf({self.arr[t]}, {pick(8, 9, 12)});")
        elif k == 6: t = R.choice(PRIM); self.put(f"Arrays.fill({self.arr[t]}, {self.of(t, 1)});")
        elif k == 7: self.put(f"if (li.size() < 40) li.add((int) {self.i(1)});")
        elif k == 8: self.put(pick(f"li.set({self.i(1)} & 7, (int) {self.i(1)});", f"li.remove({self.i(1)} & 3);", "Collections.sort(li);"))
        elif k == 9: self.put(f"hm.put({self.i(1)} & 7, (int) {self.i(1)});")
        elif k == 10: self.put(f"for (Integer e : li) {R.choice(self.v['int'])} += e;")
        elif k == 11: self.put(f"sb.append({pick(self.i(1), self.l(1), self.s(1), self.b(1), '(char) ' + self.i(1))}); if (sb.length() > 60) sb.setLength({R.randrange(50)});")
        elif k == 12: self.put(f"{R.choice(self.objs)} = ar.getAndSet({R.choice(self.objs)});")
        else: self.put(f"aob = {pick('aob.clone()', 'Arrays.copyOf(aob, 9)')};")
    def i(self, d=0):
        if self.lib and d < 4 and one() < 0.2: return self.li(d)
        if d > 3 or one() < 0.25: return pick(R.choice(INT), R.choice(self.v['int']), R.choice(self.v['int'] + self.fixed), R.choice(self.v['int'] + self.fixed))
        k = R.randrange(38)
        if k < 7: return f"({self.i(d+1)} {pick('+', '-', '*', '&', '|', '^')} {self.i(d+1)})"
        if k == 37: return self.cast(d)
        if k < 9: return self.shift(self.i, d, 31)
        if k == 26: return f"{pick('rec', 'rek')}({self.i(d+1)} & 7, {self.i(d+1)})"
        if k == 27: return f"{pick('l1', 'l2', 'l3')}({self.i(d+1)})"
        if k == 28: return f"{self.p(d)}.{pick('deep(' + self.i(d+1) + ')', 'syn(' + self.i(d+1) + ')', 'chk(' + self.i(d+1) + ')', 'via(' + self.i(d+1) + ')')}"
        if k == 29: return f"{pick('ssyn', 'nest')}({self.i(d+1)}, {R.choice(self.objs)})"
        if k == 30: return f"aob[{self.ix(d)}].{pick('i', 'j', 'getI()', 'side()')}"
        if k == 31: return f"mat[{self.ix(d)}][{self.ix(d)}]"
        if k == 32: return f"late{self.n}({self.i(d+1)}, {self.f(d+1)}).{pick('getI()', 'i', 'calc(' + self.i(d+1) + ')', 'side()', 'twice()', 'via(2)')}"
        if k == 33: return pick(f"(s0 + {self.i(d+1)}).length()", f"String.valueOf({self.i(d+1)}).hashCode()", f"(s0.equals({R.choice(self.objs)}) ? 1 : 2)", f"s0.indexOf('k', {self.i(d+1)})")
        if k == 34: return f"I{self.n}.{pick('v', 'get(' + self.i(d+1) + ')')}"
        if k == 35: return f"many({self.i(d+1)}, {self.l(d+1)}, {self.f(d+1)}, {self.d(d+1)}, {self.i(d+1)}, {self.l(d+1)})"
        if k == 36: return f"Integer.{pick('bitCount', 'numberOfLeadingZeros', 'numberOfTrailingZeros', 'reverse', 'signum')}({self.i(d+1)})"
        if k == 9: return f"({self.i(d+1)} {pick('/', '%')} {pick(R.choice(INT), self.i(d+1))})"
        if k == 10: return f"({pick('-', '~')}{self.i(d+1)})"
        if k == 11: return f"((int) {pick(self.l, self.f, self.d)(d+1)})"
        if k == 12: return f"((int) ({pick('byte', 'short', 'char')}) {self.i(d+1)})"
        if k == 13: return f"({self.b(d+1)} ? {self.i(d+1)} : {self.i(d+1)})"
        if k in (14, 15): return f"{self.arr['int']}[{self.ix(d)}]"
        if k == 16: t = pick('byte', 'short', 'char'); return f"{self.arr[t]}[{self.ix(d)}]"
        if k == 17: return f"{self.p(d)}.{pick('i', 'j', 'by', 'sh', 'ch')}"
        if k == 18: return f"{self.p(d)}.{pick('getI()', 'getJ()', 'calc(' + self.i(d+1) + ')', 'fin(' + self.i(d+1) + ')', 'twice()')}"
        if k == 19: return f"{pick('small', 'mix')}({self.i(d+1)}, {self.i(d+1)})"
        if k == 20: return f"Math.{pick('min', 'max')}({self.i(d+1)}, {self.i(d+1)})"
        if k == 21: return f"s0.{pick('length()', 'charAt(' + self.i(d+1) + ' & 7)')}"
        if k == 22: return f"{self.arr[pick(*ARR)]}.length"
        if k == 23: return pick('S.si', 'S.sb')
        if k == 24: return f"((Shape) {self.p(d)}).{pick('side()', 'tag(' + self.i(d+1) + ')')}"
        return f"(({pick(self.l, self.d)(d+1)} {pick('<', '>', '<=', '>=', '==', '!=')} {pick(self.l, self.d, self.f)(d+1)}) ? 1 : {self.i(d+1)})"
    # an object that may be anything, taken for what it is, or for something else: classes with others below them, final ones, arrays
    KIND = [('String', '.length()'), ('Integer', '.hashCode()'), ('U', '.side()'), ('T', '.getI()'), ('int[]', '.length'), ('U[]', '.length'), ('P[]', '.length'), ('Object[]', '.length'), ('String[]', '.length'), ('Shape', '.side()'), ('int[][]', '.length')]
    def cast(self, d): k = R.randrange(len(self.KIND)); return f"(({self.KIND[k][0]}) any({k if one() < 0.8 else self.i(d+1)})){self.KIND[k][1]}"
    # Google's d8 is wrong about shifts by constants: x >>> 64 is 0 to it, and x << 20 << 20 becomes x << 40. So constants are cut,
    # and what d8 knows is either small or has something behind it that it cannot see through
    def shift(self, x, d, m):
        x, o, k = x(d+1), pick('<<', '>>', '>>>'), one()
        if k < 0.4: return f"({x} {o} ({R.choice(self.v['int'] + self.fixed)} ^ S.no))"
        return f"({x} {o} ({self.i(d+1)} & 3))" if k < 0.7 else f"(({x} {o} ({self.i(d+1)} & {m})) ^ S.no)"
    def ix(self, d): return self.i(d+2) if one() < 0.04 else f"{self.i(d+1)} & 7" if one() < 0.7 else str(R.randrange(8))
    def l(self, d=0):
        if self.lib and d < 4 and one() < 0.15: return pick(f"Math.abs({self.l(d+1)})", f"al.addAndGet({self.l(d+1)})", f"Double.doubleToLongBits({self.d(d+1)})", f"Math.round({self.d(d+1)})", f"(al.compareAndSet({pick('al.get()', self.l(d+1))}, {self.l(d+1)}) ? 1L : 2L)", f"Long.bitCount({self.l(d+1)})", f"(System.nanoTime() == 0 ? 1L : {self.l(d+1)})")
        if d > 3 or one() < 0.25: return pick(R.choice(LONG), R.choice(self.v['long']), R.choice(self.v['long']))
        k = R.randrange(17)
        if k < 6: return f"({self.l(d+1)} {pick('+', '-', '*', '&', '|', '^')} {self.l(d+1)})"
        if k == 6: return self.shift(self.l, d, 63)
        if k == 7: return f"({self.l(d+1)} {pick('/', '%')} {pick(R.choice(LONG), self.l(d+1))})"
        if k == 8: return f"({pick('-', '~')}{self.l(d+1)})"
        if k == 9: return f"((long) {pick(self.i, self.i, self.f, self.d)(d+1)})"
        if k == 10: return f"({self.b(d+1)} ? {self.l(d+1)} : {self.l(d+1)})"
        if k == 11: return f"{self.arr['long']}[{self.ix(d)}]"
        if k == 12: return f"{self.p(d)}.{pick('l', 'getL()')}"
        if k == 13: return f"wide({self.l(d+1)}, {self.i(d+1)}, {self.l(d+1)})"
        if k == 14: return "S.sl"
        if k == 15: return f"Math.{pick('min', 'max')}({self.l(d+1)}, {self.l(d+1)})"
        return pick(f"{self.p(d)}.addL({self.l(d+1)})", f"{self.p(d)}.synL({self.l(d+1)}, {self.d(d+1)})", f"I{self.n}.w")
    def f(self, d=0):
        if self.lib and d < 4 and one() < 0.15: return pick(f"Float.intBitsToFloat({self.i(d+1)})", f"Math.{pick('max', 'min')}({self.f(d+1)}, {self.f(d+1)})", f"(float) Math.sqrt({self.f(d+1)})", f"Math.abs({self.f(d+1)})", f"Math.signum({self.f(d+1)})")
        if d > 3 or one() < 0.25: return pick(R.choice(FLT), R.choice(self.v['float']), R.choice(self.v['float']))
        k = R.randrange(13)
        if k < 6: return f"({self.f(d+1)} {pick('+', '-', '*', '/')} {self.f(d+1)})"
        if k == 6: return f"((float) {pick(self.i, self.l, self.d)(d+1)})"
        if k == 7: return f"({self.b(d+1)} ? {self.f(d+1)} : {self.f(d+1)})"
        if k == 8: return f"{self.arr['float']}[{self.ix(d)}]"
        if k == 9: return f"{self.p(d)}.{pick('f', 'getF()', 'len()')}"
        if k == 10: return f"(-{self.f(d+1)})"
        if k == 11: return f"lerp({self.f(d+1)}, {self.f(d+1)}, {self.f(d+1)})"
        return pick("S.sf", f"({self.f(d+1)} % {self.f(d+1)})", f"Math.abs({self.f(d+1)})")
    def d(self, d=0):
        if self.lib and d < 4 and one() < 0.2: return pick(f"Math.{pick('floor', 'ceil', 'rint', 'sqrt', 'abs')}({self.d(d+1)})", f"Double.longBitsToDouble({self.l(d+1)})", f"Math.{pick('max', 'min')}({self.d(d+1)}, {self.d(d+1)})", f"(Math.random() < 1 ? {self.d(d+1)} : 0.25)")
        if d > 3 or one() < 0.25: return pick(R.choice(DBL), R.choice(self.v['double']), R.choice(self.v['double']))
        k = R.randrange(12)
        if k < 6: return f"({self.d(d+1)} {pick('+', '-', '*', '/')} {self.d(d+1)})"
        if k == 6: return f"((double) {pick(self.i, self.l, self.f)(d+1)})"
        if k == 7: return f"({self.b(d+1)} ? {self.d(d+1)} : {self.d(d+1)})"
        if k == 8: return f"{self.arr['double']}[{self.ix(d)}]"
        if k == 9: return f"{self.p(d)}.{pick('d', 'getD()')}"
        if k == 10: return f"(-{self.d(d+1)})"
        return pick("S.sd", f"({self.d(d+1)} % {self.d(d+1)})", f"Math.sqrt({self.d(d+1)})")
    def b(self, d=0):
        k = R.randrange(12)
        if k < 5: return f"({self.i(d+1)} {pick('<', '>', '<=', '>=', '==', '!=')} {pick('0', self.i(d+1))})"
        if k == 5: return f"({self.l(d+1)} {pick('<', '>', '<=', '>=', '==', '!=')} {self.l(d+1)})"
        if k == 6: return f"({self.f(d+1)} {pick('<', '>', '<=', '>=', '==', '!=')} {self.f(d+1)})"
        if k == 7: return f"({self.d(d+1)} {pick('<', '>', '<=', '>=', '==', '!=')} {self.d(d+1)})"
        if k == 8 and d < 3: return f"({self.b(d+1)} {pick('&&', '||', '^')} {self.b(d+1)})"
        if k == 9: return pick(f"({R.choice(self.objs)} instanceof {pick('P', 'Q', 'T', 'U', 'Shape')})", f"(any({self.i(d+1)}) instanceof {pick(R.choice(self.KIND)[0], 'Number', 'CharSequence', 'Comparable', 'P', 'Q[]')})")
        if k == 10: return f"({R.choice(self.objs)} {pick('==', '!=')} {pick('null', R.choice(self.objs))})"
        return f"{self.arr['boolean']}[{self.ix(d)}]"
    def p(self, d=0):
        k = R.randrange(24)
        if k == 0: return f"(({pick('Q', 'Q', 'U', 'T')}) {R.choice(self.objs)})"
        if k < 3: return f"{R.choice(self.objs)}.next"
        if k == 3 and d < 3: return f"({self.b(d+2)} ? {R.choice(self.objs)} : {R.choice(self.objs)})"
        if k == 4: return f"{R.choice(self.objs)}.self()"
        if k == 5: return f"aob[{self.ix(d + 1)}]"
        if k == 6 and d < 3: return f"late{self.n}({self.i(d+2)}, {self.f(d+2)})"
        return R.choice(self.objs)
    def new(self, d=1): return f"new {pick('P', 'Q', 'T', 'U')}({self.i(d)}, {self.f(d)})"
    def of(self, t, d=0): return {'int': self.i, 'long': self.l, 'float': self.f, 'double': self.d}[t](d)
    # ---- statements ----
    def st(self, d):
        if self.lib and one() < 0.3: return self.lib_st()
        k = R.randrange(43)
        if k == 34: t = pick('int', 'long', 'float', 'double'); self.put(f"{self.arr[t]}[{self.ix(0)}] {pick('+=', '-=', '*=')} {self.of(t, 1)};")
        elif k == 35: f, t = pick(('i', 'int'), ('j', 'int'), ('l', 'long'), ('f', 'float'), ('d', 'double')); self.put(f"{self.p()}.{f} {pick('+=', '-=', '*=')} {self.of(t, 1)};")
        elif k == 36: self.put(f"aob[{self.ix(0)}] = {pick(R.choice(self.objs), self.new(), 'null' if one() < 0.3 else self.new())};")
        elif k == 37 and one() < 0.4: self.put(f"((Object[]) {pick('aob', 'qs')})[{self.ix(0)}] = {pick(R.choice(self.objs), 's0' if one() < 0.3 else self.new(), self.new())};")
        elif k == 38: self.put(f"mat[{self.ix(0)}]{pick(f'[{self.ix(0)}] = ' + self.i(1), f'[{self.ix(0)}] += ' + self.i(1), f' = new int[{pick(8, 8, 3)}]', f' = mat[{self.ix(0)}]')};")
        elif k == 39 and d < 4: self.put(f"synchronized ({pick(R.choice(self.objs), 's0', 'Main.class')}) {{"); self.block(d + 1); self.put("}")
        elif k == 40 and d < 3:
            self.put("try {"); self.block(d + 1); self.put("} finally {"); self.block(d + 2); self.put("}")
        elif k == 41 and one() < 0.3: self.put(f"if ({self.b()}) throw new {pick('IllegalStateException', 'ArithmeticException', 'NullPointerException')}();")
        elif k == 42: self.put(f"{R.choice(self.objs)} = late{self.n}({self.i(1)}, {self.f(1)});")
        elif k < 9: t = R.choice(PRIM); self.put(f"{R.choice(self.v[t])} = {self.of(t)};")
        elif k < 12: t = R.choice(PRIM); self.put(f"{R.choice(self.v[t])} {pick('+=', '-=', '*=')} {self.of(t, 1)};")
        elif k == 12: self.put(f"{R.choice(self.v['int'])}{pick('++', '--')};")
        elif k < 15:
            t = R.choice(ARR); e = {'byte': '(byte) ' + self.i(1), 'short': '(short) ' + self.i(1), 'char': '(char) ' + self.i(1), 'boolean': self.b(1)}.get(t) or self.of(t, 1)
            self.put(f"{self.arr[t]}[{self.ix(0)}] = {e};")
        elif k < 17:
            f, e = pick(('i', self.i(1)), ('l', self.l(1)), ('f', self.f(1)), ('d', self.d(1)), ('by', '(byte) ' + self.i(1)), ('ch', '(char) ' + self.i(1)), ('sh', '(short) ' + self.i(1)))
            self.put(f"{self.p()}.{f} = {e};")
        elif k == 17: self.put(f"{self.p()}.{pick('setI(' + self.i(1) + ')', 'setL(' + self.l(1) + ')', 'setF(' + self.f(1) + ')', 'add(' + self.p() + ')', 'swap()', 'both(' + self.i(1) + ', ' + self.f(1) + ')')};")
        elif k == 18: self.put(f"{R.choice(self.objs)} = {pick(self.new(), self.new(), R.choice(self.objs), 'null' if one() < 0.2 else self.new())};")
        elif k == 19: self.put(f"{self.p()}.next = {pick(R.choice(self.objs), self.new())};")
        elif k == 20: self.put(f"S.{pick('si = ' + self.i(1), 'sl = ' + self.l(1), 'sf = ' + self.f(1), 'sd = ' + self.d(1), 'sb = (byte) ' + self.i(1))};")
        elif k < 25 and d < 4:
            self.put(f"if ({self.b()}) {{"); self.block(d + 1)
            if one() < 0.5: self.put("} else {"); self.block(d + 1)
            self.put("}")
        elif k < 29 and self.loops < 3 and d < 4:
            self.loops += 1; self.k += 1; c = f"k{self.k}"; n = pick(3, 5, 8, 12) if self.loops == 1 else pick(2, 3, 5)
            form = R.randrange(4)
            if form == 0: self.put(f"L{c}: for (int {c} = 0; {c} < {n}; {c}++) {{")
            elif form == 1: self.put(f"L{c}: for (int {c} = {n}; {c} > 0; {c}--) {{")
            elif form == 2: self.put(f"L{c}: for (int {c} = 0; {c} < {n} && {self.b(2)}; {c} += {pick(1, 2)}) {{")
            else: self.put(f"int {c} = 0; L{c}: do {{ {c}++;")
            self.fixed.append(c); self.labels.append('L' + c); self.block(d + 1)
            if form < 3: self.fixed.pop()
            self.labels.pop(); self.put("}" if form < 3 else f"}} while ({c} < {n});")
            if form == 3: self.fixed.pop()
            self.loops -= 1
        elif k == 29 and self.labels: self.put(f"if ({self.b()}) {pick('break', 'continue')} {R.choice(self.labels)};")
        elif k == 30 and d < 4:
            self.put(f"switch ((int) ({self.i(1)}){pick('', ' & 3', ' & 7', ' % 5')}) {{")
            cs = R.sample([0, 1, 2, 3, 4, 5, 6, 7, 100, 1000, -1, -100000], pick(2, 3, 4, 6)) if one() < 0.5 else range(pick(3, 5))
            for c in cs: self.put(f"case {c}:"); self.block(d + 2); one() < 0.8 and self.put("    break;")
            if one() < 0.6: self.put("default:"); self.block(d + 2)
            self.put("}")
        elif k == 31 and d < 3:
            self.put("try {"); self.block(d + 1); self.put(f"}} catch ({pick('RuntimeException', 'NullPointerException', 'ArithmeticException', 'ArrayIndexOutOfBoundsException', 'ClassCastException')} e) {{ {R.choice(self.v['int'])} ^= e.getClass().getName().length(); }}")
        elif k == 32: t = pick('int', 'float', 'long'); self.put(f"{self.arr[t]} = new {t}[{pick('8', '8', '9', '12')}];")
        elif k == 33 and one() < 0.3: self.put(f"if ({self.b()}) return h({', '.join(self.v['int'][:2])});")
        else: self.put(f"{R.choice(self.v['int'])} += {self.i(1)};")
    def block(self, d):
        self.ind += 1
        for _ in range(pick(1, 1, 2, 3)): self.st(d)
        self.ind -= 1
    def make(self):
        self.put("P p0 = new P(x, y), p1 = new Q(z, 0.5f), p2 = new T(x ^ z, y * 2); p0.next = p1; p1.next = p2; p2.next = p0; String s0 = \"fuzz-\\u00e9\\u4e2d!\";")
        for t in ARR: self.put(f"{t}[] {self.arr[t]} = new {t}[8];")
        if self.lib: self.put("String s1 = \"kak\"; StringBuilder sb = new StringBuilder(\"b\"); AtomicInteger ai = new AtomicInteger(x); AtomicLong al = new AtomicLong(z); AtomicReference<P> ar = new AtomicReference<>(p1); ArrayList<Integer> li = new ArrayList<>(Arrays.asList(5, 1, x, z)); HashMap<Integer, Integer> hm = new HashMap<>(); hm.put(1, z);")
        self.put("P[] aob = { p0, p1, p2, null, new U(z, 2f), new T(3, x), p0, p1 }; Q[] qs = new Q[8]; int[][] mat = new int[8][8]; mat[5] = null;")
        self.put("for (int q = 0; q < 8; q++) { ain[q] = x * q; alo[q] = (long) z << q; afl[q] = y / (q + 1); ado[q] = y * q; aby[q] = (byte) (x + q); ash[q] = (short) (z * q); ach[q] = (char) (x ^ q); abo[q] = (q & x) != 0; }")
        if one() < 0.2: self.v['int'] += [f"i{k}" for k in range(len(self.v['int']), 24)]; self.v['double'] += [f"d{k}" for k in range(len(self.v['double']), 9)]
        for t in PRIM:
            for n, v in enumerate(self.v[t]): self.put(f"{t} {v} = {'(' + t + ') ' if t != 'double' else ''}({pick('x', 'z', 'x + z')} + {n});")
        self.put("try {"); self.ind += 1
        for _ in range(pick(4, 7, 10, 14)): self.st(0)
        self.ind -= 1; self.put("} catch (RuntimeException e) { i0 += 77 + e.getClass().getName().length(); }")
        self.put("long g = 17;")
        for t in PRIM:
            for v in self.v[t]: self.put(f"g = g * 31 + {dict(int=v, long=v, float='Float.floatToIntBits(' + v + ')', double='Double.doubleToLongBits(' + v + ')')[t]};")
        self.put("for (int q = 0; q < 8; q++) g = g * 31 + ain[q] + alo[q] * 3 + Float.floatToIntBits(afl[q]) + Double.doubleToLongBits(ado[q]) + aby[q] + ash[q] + ach[q] + (abo[q] ? 1 : 0);")
        self.put("for (P o : aob) g = g * 7 + (o == null ? 1 : o.i); for (int[] o : mat) g = g * 5 + (o == null ? 1 : o[0] + o.length);")
        self.put("P w = p0; for (int q = 0; q < 6 && w != null; q++) { g = g * 31 + w.sum(); w = w.next; }")
        if self.lib: self.put("g = g * 31 + (s1 == null ? 0 : s1.hashCode()) + ai.get() * 3 + al.get() + (ar.get() == null ? 5 : ar.get().i); g = g * 7 + li.hashCode() + hm.hashCode() * 3 + sb.toString().hashCode();")
        self.put("return g ^ S.sum();")
        return f"    static long m{self.n}(int x, float y, int z) {{\n" + '\n'.join(self.o) + "\n    }\n"

def small():
    m = M(0); m.v = {'int': ['a', 'b'], 'long': ['7L'], 'float': ['1.5f'], 'double': ['2.5']}; return f"({pick('a', 'b')} {pick('+', '-', '*', '^', '&')} {pick('b', '3', '-5')}) {pick('+', '^', '|', '>>', '<<')} {pick('a', '2', '1')}"
# a class that nobody has seen before the fourth call of its method, and what has something to do when it is used for the first time
def late(n):
    o = [x for x in ('int getI() { return i * 7; }', 'int calc(int x) { return x - i; }', 'public int side() { return 3; }', 'public int tag(int x) { return x ^ 9; }', 'float len() { return 2f; }', 'P self() { return this; }', 'int chk(int x) { return x; }', 'long getL() { return -l; }', 'int hid2(int x) { return x * 11; }') if one() < 0.4]
    s = pick('P', 'P', 'T', 'Q')
    return f"class V{n} extends {s} {{ V{n}(int i, float f) {{ super(i, f); }} {' '.join(o)} }}\nclass I{n} {{ static int v = 5; static long w = 7; static {{ v = S.si++; w = v * 3L; {pick('', '', 'S.sb = 1;')} }} static int get(int x) {{ return v ^ x; }} }}\n"
def program(seed, count):
    R.seed(seed)
    ms = [M(n).make() for n in range(count)]
    return f"""// made by tests/fuzz.py: seed {seed}, {count} methods
package a{seed};
import java.util.*;
import java.util.concurrent.atomic.*;
interface Shape {{ int side(); int tag(int x); }}
class S {{ static int no; static int si = 3; static long sl = 5; static float sf = 1.5f; static double sd = -2.5; static byte sb = 9; static long sum() {{ return si * 3 + sl * 5 + Float.floatToIntBits(sf) + Double.doubleToLongBits(sd) + sb; }} }}
class P implements Shape {{
    int i, j; long l; float f; double d; byte by; short sh; char ch; P next;
    P(int i, float f) {{ this.i = i; this.f = f; j = i ^ 5; l = i * 3L; d = f * 0.5; by = (byte) i; sh = (short) i; ch = (char) i; }}
    int getI() {{ return i; }} private int hid() {{ return j; }} int getJ() {{ return hid(); }} long getL() {{ return l; }} float getF() {{ return f; }} double getD() {{ return d; }}
    void setI(int v) {{ i = v; }} void setL(long v) {{ l = v; }} void setF(float v) {{ f = v; }}
    int calc(int x) {{ return i + x; }} final int fin(int x) {{ return x > 3 ? i - x : j * x; }} int twice() {{ return getI() + getI(); }}
    float len() {{ return f * f + j; }} void add(P o) {{ i += o.i; f += o.f; }} void swap() {{ int t = i; i = j; j = t; }} void both(int a, float b) {{ i = a; f = b; }}
    long addL(long x) {{ l += x; return l; }} P self() {{ return this; }}
    int deep(int x) {{ return next.next.i / x; }} synchronized int syn(int x) {{ i += x; return j / x; }} synchronized long synL(long x, double y) {{ l ^= x; return (long) (y * 2) + l; }}
    int chk(int x) {{ if (x == 5) throw new IllegalStateException(); return next.i; }} int hid2(int x) {{ return x + 1; }} int via(int x) {{ return hid2(x) + calc(x) + next.getI(); }}
    public int side() {{ return i & 15; }} public int tag(int x) {{ return x + 1; }}
    long sum() {{ return i + j * 3L + l * 5 + Float.floatToIntBits(f) + Double.doubleToLongBits(d) + by + sh + ch; }}
}}
class Q extends P {{ int more = 4; Q(int i, float f) {{ super(i + 1, f); more = i; }} int calc(int x) {{ return more ^ x; }} float len() {{ return f - more; }} public int side() {{ return more & 7; }} }}
class T extends P {{ T(int i, float f) {{ super(i, -f); }} int getI() {{ return i + 1; }} public int tag(int x) {{ return j - x; }} void add(P o) {{ j += o.j; }} P self() {{ return next; }} }}
final class U extends P {{ U(int i, float f) {{ super(i - 2, f); }} public int side() {{ return i ^ 6; }} int calc(int x) {{ return x * 2 - j; }} }}
{''.join(late(n) for n in range(count))}public class Main {{
    static int now;
    static String cut(String s) {{ return s != null && s.length() > 40 ? s.substring(s.length() - 30) : s; }}
    static int small(int a, int b) {{ return {small()}; }}
    static int mix(int a, int b) {{ if (a > b) return a - b; int c = a * 3; return c + b; }}
    static long wide(long a, int b, long c) {{ return a * b + c; }}
    static float lerp(float a, float b, float t) {{ return a + (b - a) * t; }}
    static long h(int a, int b) {{ return a * 1000003L + b; }}
    static int rec(int n, int a) {{ return n <= 0 ? a : rec(n - 1, a * 3 + n); }}
    static int rek(int n, int a) {{ if (n <= 0) return S.si / a; int k = rek(n - 1, a - 1); return k ^ n; }}
    static int l3(int x) {{ return x * 5 - S.sb; }} static int l2(int x) {{ return l3(x + 1) ^ x; }} static int l1(int x) {{ int y = l2(x) + 1; return y + l3(y); }}
    static synchronized int ssyn(int x, P p) {{ S.si ^= x; return p.i; }}
    static int nest(int x, P p) {{ int r = 0; for (int k = 0; k < 3; k++) r += p.getI() + mix(k, x); return r + p.next.j; }}
    static Object any(int k) {{ switch (k & 15) {{ case 0: return "glass"; case 1: return 5; case 2: return new U(k, 1f); case 3: return new T(k, 2f); case 4: return new int[k & 31]; case 5: return new U[3]; case 6: return new P[k & 7]; case 7: return new Object[2]; case 8: return new String[4]; case 9: return new Q(k, 0f); case 10: return new int[2][]; case 11: return new Q[1]; case 12: return 1.5; case 13: return new P(k, 3f); case 14: return new int[2][2][]; }} return null; }}
    static int many(int a, long b, float c, double d, int e, long f) {{ return a + (int) b * 3 + (int) c + (int) d + e * 7 + (int) (f >>> 33); }}
""" + '\n'.join(f"    static P late{n}(int i, float f) {{ return now >= 3 && (i & 1) == 0 ? new V{n}(i, f) : new P(i, f); }}\n{m}" for n, m in enumerate(ms)) + f"""
    static void run(int n) {{
        long g = 0; int[] xs = {{ 0, 1, -7, 12345, 0x7fffffff, 3 }}; float[] ys = {{ 0f, 1.5f, -3f, 1e9f, 0f / 0f, 7f }};
        for (int r = 0; r < 6; r++) {{ now = r; S.si = 3; S.sl = 5; S.sf = 1.5f; S.sd = -2.5; S.sb = 9; String s; try {{ g = one(n, xs[r], ys[r], xs[(r * 5 + 1) % 6]); s = "" + g; }} catch (Throwable e) {{ s = e.getClass().getName(); }} System.out.println("FUZZ {seed}." + n + "." + r + " " + s); }}
    }}
    static long one(int n, int x, float y, int z) {{ switch (n) {{ {' '.join(f'case {n}: return m{n}(x, y, z);' for n in range(count))} }} return 0; }}
    public static void main() {{ for (int q = 0; q < {count}; q++) run(q); }}
}}
"""
out, first, many = sys.argv[1], int(sys.argv[2]), int(sys.argv[3]); count = int(sys.argv[4]) if len(sys.argv) > 4 else 40
for seed in range(first, first + many):
    os.makedirs(f"{out}/a{seed}", exist_ok=True)
    with open(f"{out}/a{seed}/Main.java", "w") as f: f.write(program(seed, count))
with open(f"{out}/Main.java", "w") as f:
    f.write("public class Main {\n    static int main() { " + ' '.join(f"a{n}.Main.main();" for n in range(first, first + many)) + " return 0; }\n    public static void main(String[] a) { main(); }\n}\n")
