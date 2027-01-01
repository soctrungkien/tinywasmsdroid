// needs: libandroid.so
// ---- the fonts of the device, as toolkits that draw their text themselves ask for them ----
typedef unsigned short u16; typedef unsigned u32;
void *ASystemFontIterator_open(void), *ASystemFontIterator_next(void *), *AFontMatcher_create(void), *AFontMatcher_match(void *, const char *, const u16 *, u32, u32 *);
void ASystemFontIterator_close(void *), AFont_close(void *), AFontMatcher_destroy(void *), AFontMatcher_setStyle(void *, u16, _Bool);
const char *AFont_getFontFilePath(void *); u16 AFont_getWeight(void *); int access(const char *, int);
static int ends(const char *s, const char *e) { const char *p = s; while (*p) p++; const char *q = e; while (*q) q++; while (q > e && p > s) if (*--p != *--q) return 0; return q == e; }
/// 0, or the number of what is wrong; `asian`: this computer has a font for Chinese
int Java_id_tinydroid_suite_Surfaces_letters(void *env, void *cls, unsigned char asian) {
    void *i = ASystemFontIterator_open(), *f; int n = 0, bold = 0; if (!i) return 1;
    while ((f = ASystemFontIterator_next(i))) { n++; if (access(AFont_getFontFilePath(f), 0)) return 2; bold |= ends(AFont_getFontFilePath(f), "/Roboto-Bold.ttf") && AFont_getWeight(f) == 700; AFont_close(f); }
    ASystemFontIterator_close(i); if (n < 15 || !bold) return 3;
    void *m = AFontMatcher_create(); u32 k = 0; const u16 t[] = { 'a', 'b', 0x7b80, 0x4f53, 'c' };
    AFontMatcher_setStyle(m, 700, 0); f = AFontMatcher_match(m, "sans-serif", t, 5, &k); if (!f || !ends(AFont_getFontFilePath(f), "/Roboto-Bold.ttf")) return 4; AFont_close(f); if (asian && k != 2) return 5;
    f = AFontMatcher_match(m, "sans-serif", t + 2, 3, &k); if (!f || asian && (k != 2 || !ends(AFont_getFontFilePath(f), "/NotoSansCJK-Regular.ttc"))) return 6; AFont_close(f);
    AFontMatcher_destroy(m); return 0;
}
