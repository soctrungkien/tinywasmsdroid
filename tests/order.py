#!/usr/bin/env python3
"""In which order languages have their words. Android's databases ask ICU for that (COLLATE LOCALIZED and UNICODE), so ours (core/src/collate.rs) has to say what that one says.

  python3 tests/order.py [how many for each language] [seed] > /tmp/order.txt
  TINYDROID_ORDER=/tmp/order.txt TINYDROID_SYS=image cargo test -p tinydroid-core collate -- --nocapture

This one makes up words and asks the ICU of this computer (libicui18n, no matter which version). The unit test then asks our own. A line is a language, two words, and how
they compare (-1, 0, 1): without accents and capitals, and with them."""
import ctypes as C, ctypes.util, random, sys, unicodedata

lib = C.CDLL(ctypes.util.find_library('icui18n') or sys.exit('there is no libicui18n on this computer'))
V = next(v for v in range(99, 48, -1) if hasattr(lib, f'ucol_open_{v}'))
open_, strength, compare, close = (getattr(lib, f'ucol_{n}_{V}') for n in ('open', 'setStrength', 'strcoll', 'close'))
P, I = C.c_void_p, C.c_int32
open_.restype = P; open_.argtypes = (C.c_char_p, P); strength.restype = close.restype = None; strength.argtypes = (P, I); close.argtypes = (P,); compare.argtypes = (P, C.c_char_p, I, C.c_char_p, I)

# letters of a script: from here to there
SCRIPTS = dict(cyrl=(0x400, 0x52f), grek=(0x370, 0x3ff), armn=(0x531, 0x587), hebr=(0x5b0, 0x5f2), arab=(0x620, 0x6d3), deva=(0x900, 0x97f), beng=(0x980, 0x9fe), guru=(0xa01, 0xa75), gujr=(0xa81, 0xaff),
               orya=(0xb01, 0xb71), taml=(0xb82, 0xbd7), telu=(0xc01, 0xc63), knda=(0xc81, 0xcf2), mlym=(0xd00, 0xd7f), sinh=(0xd82, 0xdf3), thai=(0xe01, 0xe4e), laoo=(0xe81, 0xedf), tibt=(0xf40, 0xfbc), mymr=(0x1000, 0x109d),
               geor=(0x10d0, 0x10ff), ethi=(0x1200, 0x135a), cher=(0x13a0, 0x13f5), khmr=(0x1780, 0x17d3), hang=(0xac00, 0xd7a3), kana=(0x3041, 0x30ff), bopo=(0x3105, 0x312f), hani=(0x4e00, 0x9fef))
# letters that came after the version of Android
NEW = {0xc3c, 0xc5d, 0xcdd, 0xcf3, 0xece}
# languages with what they write in: a script, or letters, some of which stand for one together
SAYS = '''af n ŉ ê ë|am ethi|ar arab|as beng|az ç ə ğ ı i ö ş ü x q w|be cyrl|bg cyrl|bn beng|bs č ć d dž đ l lj n nj š ž|ca l ll l·l ç à|chr cher|cs c č ch h ř š ž ď ť ň á ě ů|cy c ch d dd f ff n ng l ll p ph r rh t th
da æ ø å aa ä ö ü þ|de ä ö ü ß ss ae|dsb č ć ě ł ń ŕ š ś ž ź|ee d dz ɖ ɛ ƒ gb ɣ kp ny ŋ ɔ ts ʋ|el grek|en é ë|eo ĉ ĝ ĥ ĵ ŝ ŭ|es ñ ch ll á|et õ ä ö ü š ž z w v|fa arab|fi å ä ö w v ü š đ|fil n ng ñ|fo á ð ø æ å ö ý
fr é è ê ë à ç ô œ æ|fr_CA é è ê ë à ç ô œ æ|ga á é|gl ñ ll|gu gujr|ha ɓ ɗ ƙ ts sh ʼy|haw ʻ ā a e i o u h k l m n p w|he hebr|hi deva|hr č ć d dž đ l lj n nj š ž|hsb č ć ě ch h ł ń ó ř š ž
hu c cs ccs d dz dzs ddz g gy ggy l ly lly n ny s sz ssz t ty z zs zzs á é ö ő ü ű|hy armn|id é|ig c ch g gb gh gw i ị k kp kw n nw ṅ ny o ọ s sh u ụ|is á ð é í ó ú ý þ æ ö å|it à è|ja kana hani|ka geor|kk cyrl|kl æ ø å q s ŋ|km khmr
kn knda|ko hang hani|kok deva|ky cyrl|ln ɛ ɔ gb mb|lo laoo|lt ą č ę ė i į y š ų ū ž|lv č ģ i y ķ ļ ņ r ŗ š ž|mk cyrl|ml mlym|mr deva|ms é|mt ċ ġ g għ ħ h ie ż|my mymr|nb æ ø å aa ä ö ü|ne deva|nl ij ĳ é|or orya|pa guru|pl ą ć ę ł ń ó ś ź ż
ps arab|pt ã ç é|ro ă â î ș ț ş ţ|ru cyrl|se á č đ ŋ š ŧ ž ø æ å|si sinh|sk ä č ch h ľ ô š ž|sl č ć đ š ž|smn č đ ŋ š ž ä á â|sq c ç d dh e ë g gj l ll n nj r rr s sh t th x xh z zh|sr cyrl|sr_Latn č ć d dž đ l lj n nj š ž|sv å ä ö ü é w v æ ø|sw ch
ta taml|te telu|th thai|tk ç ä ž ň ö ş ü ý|to a ā e ē f h ʻ i k l m n ng o p s t u v|tr c ç g ğ h ı i İ j o ö s ş u ü|ug arab|uk cyrl|ur arab|uz o oʻ g gʻ s sh c ch|vi a ă â d đ e ê o ô ơ u ư á à ả ã ạ ấ ế ố ộ ớ ứ
wo a à ë n ñ ŋ o ó|yo e ẹ g gb o ọ s ṣ|zh hani|zh_TW hani bopo|zu c'''.replace('\n', '|')
LATIN = 'a b c d e f g h i j k l m n o p q r s t u v w x y z á à â ä ã å ā ą æ ç ć č đ é è ë ę ğ í î ı ł ñ ń ó ö ø œ ř ś š ß ú ü ū ý ź ž þ'.split()
OTHER = list('0123456789 -_.,\'"()&$€*') + ['α', 'ж', 'א', 'ب', 'ก', 'あ', '中', '가', '\u0301', '\u0308']

many, seed = (list(map(int, sys.argv[1:])) + [200, 1][len(sys.argv) - 1:])[:2]
r = random.Random(seed)
for line in SAYS.split('|'):
    lang, *own = line.split()
    own = [x for w in own for x in ([chr(c) for c in range(SCRIPTS[w][0], SCRIPTS[w][1] + 1) if unicodedata.category(chr(c))[0] in 'LM' and c not in NEW] if w in SCRIPTS else [w])]
    e = C.c_int(0); c = open_(lang.encode(), C.byref(e))
    def one():
        x = r.random(); w = r.choice(own if x < .65 else LATIN if x < .93 else OTHER); x = r.random()
        return w.upper() if x < .15 else w.title() if x < .25 else w
    def like(w):
        w, i, x = w[:], r.randrange(len(w)), r.random()
        if x < .5: w[i] = one()
        elif x < .7: w[i] = w[i].swapcase()
        elif x < .85: w[i] = unicodedata.normalize('NFD', w[i])[0]
        else: w.insert(i, one())
        return w
    for _ in range(many):
        a = [one() for _ in range(r.randint(1, 5))]; b = like(a) if r.random() < .7 else [a[0]] + [one() for _ in range(r.randint(0, 3))]
        a, b = ''.join(a), ''.join(b); x, y = a.encode('utf-16-le'), b.encode('utf-16-le'); o = []
        for s in (0, 2): strength(c, s); o.append(compare(c, x, len(x) // 2, y, len(y) // 2))
        print(lang, a, b, *o, sep='\t')
    close(c)
