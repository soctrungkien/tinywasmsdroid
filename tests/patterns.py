#!/usr/bin/env python3
"""Regular expressions as ICU has them. Android's java.util.regex is ICU's, so ours (core/src/regex.rs) has to say what that one says.

  python3 tests/patterns.py [how many] [seed] > /tmp/patterns.txt
  TINYDROID_PATTERNS=/tmp/patterns.txt TINYDROID_SYS=image cargo test -p tinydroid-core patterns -- --nocapture

This one makes up patterns and texts and asks the ICU of this computer (libicui18n, no matter which version), the way java.util.regex
does. The unit test then asks our own. A line is a question with its answer: flags, region, whether ^ and $ hold at its edges, whether
one sees beyond them, pattern, text (both as UTF-16 in hex digits), and what was found."""
import ctypes as C, ctypes.util, random, re, sys

lib = C.CDLL(ctypes.util.find_library('icui18n') or sys.exit('there is no libicui18n on this computer'))
V = next(v for v in range(99, 48, -1) if hasattr(lib, f'uregex_open_{v}'))
class Wrong(Exception): pass
def fun(name, ret, *args):
    f = getattr(lib, f'uregex_{name}_{V}'); f.restype = ret; f.argtypes = args + (C.c_void_p,)
    def call(*x):
        e = C.c_int(0); r = f(*x, C.byref(e))
        if e.value > 0: raise Wrong(e.value)
        return r
    return call
P, I, B = C.c_void_p, C.c_int32, C.c_int8
compile_, close = fun('open', P, P, I, C.c_uint32, P), getattr(lib, f'uregex_close_{V}')
close.restype = None; close.argtypes = (P,)
set_text, region, clear, anchored = fun('setText', None, P, P, I), fun('setRegion', None, P, I, I), fun('useTransparentBounds', None, P, B), fun('useAnchoringBounds', None, P, B)
find, looking, matches, limit = fun('findNext', B, P), fun('lookingAt', B, P, I), fun('matches', B, P, I), fun('setTimeLimit', None, P, I)
hit, need, start, end, groups = fun('hitEnd', B, P), fun('requireEnd', B, P), fun('start', I, P, I), fun('end', I, P, I), fun('groupCount', I, P)
units = lambda s: s.encode('utf-16-le', 'surrogatepass')
hexed = lambda s: units(s).hex() or '-'

def ask(pat, text, flags=0, a=0, z=None, at=True, see=False, finds=20):
    """What ICU answers, E if it refuses the pattern, None if it takes too long"""
    p, t = units(pat), units(text); keep = C.create_string_buffer(p, len(p) + 2), C.create_string_buffer(t, len(t) + 2)
    # 512: a backslash in front of a letter that means nothing is a mistake, as Android wants it
    try: r = compile_(keep[0], len(p) // 2, flags | 512, None)
    except Wrong: return 'E'
    try:
        limit(r, 200); set_text(r, keep[1], len(t) // 2); region(r, a, len(t) // 2 if z is None else z); anchored(r, at); clear(r, see)
        def said(ok): return (','.join(f'{start(r, k)}-{end(r, k)}' for k in range(groups(r) + 1)) if ok else 'no') + ('h' if hit(r) else '') + ('r' if need(r) else '')
        o = []
        for _ in range(finds):
            o.append(said(find(r)))
            if o[-1].startswith('no'): break
        return ' '.join(o + ['L', said(looking(r, -1)), 'M', said(matches(r, -1))])
    except Wrong: return None
    finally: close(r)

R = random.Random(int(sys.argv[2]) if len(sys.argv) > 2 else 1)
LETTERS = ['a'] * 6 + ['b'] * 5 + ['c'] * 3 + list('AB12_ -') + ['é', 'É', 'ſ', 'K', 'ı', 'я', '😀', '\n', '\n', '\r', '\r\n', '\u0085', '\u2028', '\f', '\u0301', '\u200d', '\u00a0', '字']
def quote(c): return ''.join(x if x.isalnum() or x in ' _' or ord(x) > 127 else {'\n': '\\n', '\r': '\\r', '\f': '\\f'}.get(x, '\\' + x) for x in c)
KINDS = ['\\d', '\\D', '\\w', '\\W', '\\s', '\\S', '\\h', '\\H', '\\v', '\\V', '\\p{L}', '\\p{Lu}', '\\P{Ll}', '\\p{IsAlphabetic}', '\\p{Punct}', '\\p{M}']
def item(depth):
    k = R.random()
    if k < .45: return quote(R.choice(LETTERS))
    if k < .7: a, b = sorted([R.choice('abcdAB12'), R.choice('abcdAB12')]); return f'{a}-{b}'
    if k < .85: return R.choice(KINDS)
    if k < .9: return R.choice(['-', '&', '[:alpha:]', '[:^digit:]'])
    return group_of(depth + 1) if depth < 2 else 'a'
def group_of(depth=0):
    s = ''.join(item(depth) for _ in range(R.randint(1, 3)))
    if R.random() < .15: s += R.choice(['&&', '--', '-', '&']) + (group_of(depth + 1) if R.random() < .7 else item(depth))
    return '[' + ('^' if R.random() < .3 else '') + s + ']'
def atom(depth, short):
    k = R.random()
    if k < .5: return quote(R.choice(LETTERS))
    if k < .58: return '.'
    if k < .66: return group_of()
    if k < .72: return R.choice(KINDS)
    if k < .75: return R.choice(['\\R', '\\R' if short else '\\X'])
    if k < .81: return R.choice(['^', '$', '\\b', '\\B', '\\A', '\\z', '\\Z', '\\G'])
    if k < .84: return 'a' if short else R.choice(['\\1', '\\1', '\\2'])
    if depth > 1: return 'a'
    g = R.choice(['', '', '', '?:', '?:', '?>', '?=', '?!', '?<=', '?<!', '?i:', '?s:', '?m:', '?d:', '?-i:'])
    return f'({g}{either(depth + 1, short or g[:2] == "?<")})'
def times(a, short):
    """`short`: it has to have an end, as ICU asks of what looks behind"""
    if R.random() > .35 or a in ('^', '$') or re.fullmatch(r'\\[bBAzZG]', a) or a.startswith(('(?=', '(?!', '(?<')): return a
    n, m = R.randint(0, 2), R.randint(0, 2)
    return a + R.choice(['?', f'{{{n}}}', f'{{{n},{n + m}}}'] + ([] if short else ['*', '+', '*', '+', f'{{{n},}}'])) + R.choice(['', '', '', '?', '+'])
def row(depth, short): return ''.join(times(atom(depth, short), short) for _ in range(R.choice([1, 2, 2, 3])))
def either(depth, short=False): return '|'.join(row(depth, short) for _ in range(R.choice([1, 1, 1, 2])))
def pattern():
    while True:
        p = either(0); n = len(re.findall(r'(?<!\\)\((?!\?)', p))
        if n >= max([int(k) for k in re.findall(r'\\([12])', p)] or [0]): return p
def text(n=14): return ''.join(R.choice(LETTERS) for _ in range(R.randint(0, n)))

def question(pat, t, flags=0, whole=False):
    n = len(units(t)) // 2; a, z = 0, n
    # a region does not begin or end within a character
    ends = [i for i in range(n + 1) if not (0 < i < n and units(t)[i * 2 + 1] & 0xfc == 0xdc)]
    if not whole and R.random() < .5: a, z = sorted([R.choice(ends), R.choice(ends)])
    at, see = R.random() < .6, R.random() < .4
    r = ask(pat, t, flags, a, z, at, see)
    if r: print(flags, a, z, int(at), int(see), hexed(pat), hexed(t), r, sep='\t')

# what apps ask in earnest
MINE = [r'[\w.+-]+@[\w-]+\.[\w.-]+', r'(?i)\b(?:https?|ftp)://[-A-Z0-9+&@#/%?=~_|!:,.;]*[-A-Z0-9+&@#/%=~_|]', r'^\s*(#{1,6})\s+(.*?)\s*#*$', r'(\*\*|__)(?=\S)(.+?[*_]*)(?<=\S)\1', r'<([a-z][a-z0-9]*)\b[^>]*>(.*?)</\1>',
    r'(\d{4})-(\d\d)-(\d\d)(?:[T ](\d\d):(\d\d)(?::(\d\d)(?:\.(\d+))?)?)?', r'(?<![\w])#(\w+)', r'"((?:[^"\\]|\\.)*)"', r'(?m)^(?:[ \t]*\n)+', r'[^a-zA-Z0-9._-]', r'(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])', r'(?s)/\*.*?\*/|//[^\n]*', r'\P{M}\p{M}*+', r'^(?=.*\d)(?=.*[a-z]).{4,}$',
    r'(?i)(\d+)\s*(k|m|g)?b', r'\$\{([^}]*)\}', r'(?:^|,)(?:"([^"]*(?:""[^"]*)*)"|([^",]*))', r'\\u([0-9a-fA-F]{4})', r'(\+|-)?(\d+(?:[.,]\d+)?)(?:e(\+|-)?(\d+))?', r'(.)\1+', r'\s{2,}|\n', r'[\p{Punct}\p{S}]+', r'(?x) \d+ (?: \s* , \s* \d+ )* # numbers']
SAID = ['Send ke budi.santoso@example.com, atau https://example.org/a?b=1&c=%20#x.', '## Title  ##\n\n \ncontent **thick** dan __juga__ 2024-05-17T08:30:59.123Z', '<b class="x">a</b><i>b</B></i> "a\\"b" /* x\r\n */ // y', '#one a#two camelCaseXMLText ${name} 12 KB, 3,5e-7 aabbb', 'e\u0301a\u0308 «kutip» $5+3 \\u00e9 1, 22 ,333  "x ""y""",z']
for p in MINE:
    for t in SAID: question(p, t)
for _ in range(int(sys.argv[1]) if len(sys.argv) > 1 else 20000):
    question(pattern(), text(), R.choice([0, 0, 0, 2, 8, 32, 40, 1, 9, 2 | 8]))
# what is known of characters: those that ICU 66 has, as far as this ICU knows it
FEW = [chr(c) for c in list(range(0, 0x3400)) + list(range(0x4dc0, 0x4e10)) + list(range(0xa000, 0xac10)) + list(range(0xf900, 0x10000)) + list(range(0x10000, 0x20000, 3)) + [0x20000, 0xe0001, 0xe0100, 0xf0000, 0x10ffff]]
ages = ask(r'\p{Age=13.0}', ''.join(FEW), finds=1 << 20)
if ages != 'E':
    known = units(''.join(FEW)); FEW = re.findall('(?s).', b''.join(known[int(a) * 2:int(z) * 2] for a, z in re.findall(r'(\d+)-(\d+)', ages.split(' L ')[0])).decode('utf-16-le', 'surrogatepass'))
NAMES = '''L Lu Ll Lt Lm Lo LC M Mn Me Mc N Nd Nl No P Pd Ps Pe Pc Po Pi Pf S Sm Sc Sk So Z Zs Zl Zp C Cc Cf Co Cn Cs Letter Uppercase_Letter Punct Digit Alpha Alnum Upper Lower Space Blank Cntrl Graph Print XDigit ASCII Any Assigned
    Alphabetic Bidi_Control Bidi_Mirrored Dash Default_Ignorable_Code_Point Deprecated Diacritic Extender Grapheme_Base Grapheme_Extend Grapheme_Link Hex_Digit ASCII_Hex_Digit Hyphen ID_Continue ID_Start Ideographic IDS_Binary_Operator Join_Control Logical_Order_Exception Lowercase
    Math Noncharacter_Code_Point Quotation_Mark Radical Terminal_Punctuation Unified_Ideograph Uppercase White_Space XID_Continue XID_Start STerm Variation_Selector Pattern_Syntax Pattern_White_Space Cased Case_Ignorable Emoji Emoji_Presentation Emoji_Modifier Emoji_Modifier_Base Emoji_Component Regional_Indicator Extended_Pictographic
    IsLatin IsHan IsCyrillic IsGreek IsArabic IsHebrew IsThai IsHiragana IsKatakana IsHangul IsDevanagari IsBengali IsTamil IsTelugu IsGeorgian IsArmenian IsEthiopic IsKhmer IsMyanmar IsMongolian IsTibetan IsSinhala IsCommon IsInherited script=Cherokee sc=Copt Script=Runic IsLinear_B IsAdlam
    InBasicLatin InLatin-1Supplement InLatinExtended-A InGreek InCyrillic InHebrew InArabic InThai InCombiningDiacriticalMarks InGeneralPunctuation InCurrencySymbols InLetterlikeSymbols InArrows InMathematicalOperators InBoxDrawing InDingbats InMiscellaneousSymbols InHiragana InKatakana InCJKUnifiedIdeographs InPrivateUseArea InHalfwidthandFullwidthForms InSpecials InEmoticons InMiscellaneousSymbolsAndPictographs blk=Tags
    gc=Lu General_Category=Decimal_Number bc=R bc=AL ccc=230 ccc=9 ea=W ea=Na dt=Nb lb=ID WB=ALetter SB=Lower GCB=Control
    javaDefined javaDigit javaIdentifierIgnorable javaISOControl javaJavaIdentifierPart javaJavaIdentifierStart javaLetter javaLetterOrDigit javaLowerCase javaMirrored javaSpaceChar javaSupplementaryCodePoint javaTitleCase javaUnicodeIdentifierPart javaUnicodeIdentifierStart javaUpperCase javaValidCodePoint javaWhitespace word all IsTitleCase IsAssigned'''.split()
for n in ['\\p{%s}' % n for n in NAMES] + ['\\w', '\\s', '\\h', '\\v', '\\d', '(?i)[a-z]', '(?i)[^a-z]', '(?i)\\p{Lu}', '.', '\\b']:
    r = ask(n if n == '\\b' else f'(?:{n})+', ''.join(FEW), finds=1 << 20)
    if r and r != 'E': print(0, 0, len(units(''.join(FEW))) // 2, 1, 0, hexed(n if n == '\\b' else f'(?:{n})+'), '=', r.split(' L ')[0], sep='\t')
print('=', hexed(''.join(FEW)), sep='\t')
