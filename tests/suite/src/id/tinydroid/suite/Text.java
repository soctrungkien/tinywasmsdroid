package id.tinydroid.suite;

import android.graphics.*;
import android.graphics.fonts.Font;
import android.icu.text.BreakIterator;
import android.text.*;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;

/** Text as a phone has it: where lines and characters end, how wide they are, what the characters are, and fonts that are none. */
class Text {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static List<Integer> cuts(BreakIterator b, String s) { List<Integer> l = new ArrayList<>(); b.setText(s); for (int i; (i = b.next()) != BreakIterator.DONE; ) l.add(i); return l; }
    static float wide(TextPaint p, String s) { return p.measureText(s); }
    static void all(Suite s) {
        s.test("words cut in the middle", () -> {
            String w = "Hyphenation of particularly extraordinary typographical constructions"; android.text.TextPaint p = new android.text.TextPaint(); p.setTextSize(20); p.setTextLocale(java.util.Locale.US);
            java.util.function.Function<Object[], String> cut = o -> {
                android.text.StaticLayout l = android.text.StaticLayout.Builder.obtain((String) o[0], 0, ((String) o[0]).length(), p, (Integer) o[1]).setBreakStrategy((Integer) o[2]).setHyphenationFrequency((Integer) o[3]).build(); StringBuilder b = new StringBuilder();
                for (int i = 0; i < l.getLineCount(); i++) { String x = ((String) o[0]).substring(l.getLineStart(i), l.getLineEnd(i)); b.append(i > 0 ? "|" : "").append(x); if (l.getLineMax(i) > (Integer) o[1]) b.append(" TOO LONG"); }
                return b.toString();
            };
            int hq = android.text.Layout.BREAK_STRATEGY_HIGH_QUALITY, simple = android.text.Layout.BREAK_STRATEGY_SIMPLE, full = android.text.Layout.HYPHENATION_FREQUENCY_FULL, none = android.text.Layout.HYPHENATION_FREQUENCY_NONE;
            float word = 0; for (String x : w.split(" ")) word = Math.max(word, p.measureText(x)); for (int width = (int) word + 1; width < 300; width += 30) for (String x : cut.apply(new Object[] { w, width, hq, none }).split("\\|")) if (!w.endsWith(x)) eq(x.endsWith(" "), true);
            String c = cut.apply(new Object[] { w, 105, hq, full }); eq(c.contains("TOO LONG"), false); android.util.Log.i("Suite", "cut: " + c); eq(java.util.Arrays.stream(c.split("\\|")).anyMatch(x -> !x.endsWith(" ") && !w.endsWith(x)), true); eq(java.util.regex.Pattern.compile("(?i)Hy\\||phen\\||par\\||tic\\||u\\||lar\\||ex\\||tra\\||or\\||di\\||nary\\||ty\\||pog\\||ra\\||phi\\||cal\\||con\\||struc\\||tions\\||of\\|").matcher(c).find(), true);
            eq(cut.apply(new Object[] { w, 105, simple, full }), cut.apply(new Object[] { w, 105, simple, none })); p.setTextLocale(new java.util.Locale("id")); eq(cut.apply(new Object[] { w, 105, hq, full }), cut.apply(new Object[] { w, 105, hq, none }));
            // where the text itself says so, in every language
            int half = (int) p.measureText("pertanggung") + 12; eq(cut.apply(new Object[] { "pertanggung\u00adjawaban", half, simple, full }), "pertanggung\u00ad|jawaban");
            // the hyphen has a width, and one sees it
            float a = p.measureText("data"); p.setEndHyphenEdit(android.graphics.Paint.END_HYPHEN_EDIT_INSERT_HYPHEN); float b = p.measureText("data"); float[] v = new float[4]; p.getTextWidths("data", v); eq(b > a + 3, true); eq(Math.abs(v[0] + v[1] + v[2] + v[3] - b) < 0.01f, true);
            android.graphics.Bitmap g = android.graphics.Bitmap.createBitmap(100, 40, android.graphics.Bitmap.Config.ARGB_8888); new android.graphics.Canvas(g).drawText("data", 0, 30, p); boolean ink = false; for (int x = (int) a + 1; x < b; x++) for (int y = 0; y < 40; y++) ink |= g.getPixel(x, y) != 0; eq(ink, true);
        });
        s.test("where text may be cut", () -> {
            BreakIterator l = BreakIterator.getLineInstance(Locale.US), c = BreakIterator.getCharacterInstance(Locale.US);
            eq(cuts(l, "The (quick) brown-fox costs $9.99/kg, don't you?"), Arrays.asList(4, 12, 18, 22, 28, 34, 38, 44, 48));
            // no line begins with a full stop or a small letter that belongs to the one before it
            eq(cuts(l, "日本語、です。"), Arrays.asList(1, 2, 4, 5, 7)); eq(cuts(l, "a\nb\r\nc"), Arrays.asList(2, 5, 6));
            // a sign on a letter, a family, two flags, one end of a line, a syllable in three parts
            eq(cuts(c, "e\u0301👨‍👩‍👧🇮🇩🇲🇾\r\n\u1112\u1161\u11abz"), Arrays.asList(2, 10, 14, 18, 20, 23, 24));
            TextPaint p = new TextPaint(); p.setTextSize(20);
            // (without a font that has both in one picture they are two)
            if (p.hasGlyph("👍🏽")) eq(p.getTextRunCursor("a👍🏽b", 0, 6, false, 1, Paint.CURSOR_AFTER), 5);
            eq(p.getOffsetForAdvance("nnnn", 0, 4, 0, 4, false, wide(p, "nn") + 1), 2);
            // "-" is followed by a new line if need be, and spaces at the end of a line take no room
            StaticLayout y = StaticLayout.Builder.obtain("naik-turun   kelas", 0, 18, p, (int) Math.ceil(wide(p, "turun")) + 1).build();
            eq(y.getLineCount(), 3); eq(y.getLineStart(1), 5); eq(y.getLineStart(2), 13); eq(y.getLineMax(1), wide(p, "turun"));
        });
        s.test("how wide text is", () -> {
            TextPaint p = new TextPaint(); p.setTextSize(23); float n = wide(p, "n"), a = wide(p, "A"), v = wide(p, "V");
            // letters are whole pixels wide, and A and V stand closer together
            eq(n, (float) Math.round(n)); eq(wide(p, "nnnn"), 4 * n); eq(wide(p, "AVAVAV") < 3 * (a + v), true); p.setFontFeatureSettings("'kern' 0"); eq(wide(p, "AVAVAV"), 3 * (a + v)); p.setFontFeatureSettings(null);
            p.setFlags(Paint.LINEAR_TEXT_FLAG | Paint.SUBPIXEL_TEXT_FLAG); eq(wide(p, "nnnn") == 4 * n, false); eq(Math.abs(wide(p, "nnnn") - 4 * n) < 2, true); p.setFlags(0);
            // what is not seen has no room, a sign on a letter neither
            eq(wide(p, "n\u200bn\u2060"), 2 * n); eq(wide(p, "e\u0301"), wide(p, "é")); float[] w = new float[3]; p.getTextWidths("ne\u0301", w); eq(w[0], n); eq(w[2], 0f);
            p.setLetterSpacing(.5f); eq(wide(p, "nn"), 2 * (n + 11.5f)); p.setLetterSpacing(0); p.setTextScaleX(2); eq(wide(p, "n") > 1.8f * n, true);
        });
        s.test("what characters are", () -> {
            eq(Character.getType(0x1e900), (int) Character.UPPERCASE_LETTER); eq(Character.toLowerCase(0x1e900), 0x1e922); eq(Character.isTitleCase('ǅ'), true);
            eq(Character.getNumericValue('Ⅻ'), 12); eq(Character.getNumericValue('½'), -2); eq(Character.digit('٣', 10), 3); eq(Character.isLetter('²'), false); eq(Character.isIdeographic('字'), true);
            eq(Character.UnicodeScript.of('я'), Character.UnicodeScript.CYRILLIC); eq(Character.UnicodeBlock.of('€'), Character.UnicodeBlock.CURRENCY_SYMBOLS); eq(Character.isMirrored('≤'), true);
            eq(Character.getName('é') + ", " + Character.getName(0x1f600) + ", " + Character.getName('한') + ", " + Character.getName(0xe000) + ", " + Character.getName(0x378), "LATIN SMALL LETTER E WITH ACUTE, GRINNING FACE, HANGUL SYLLABLE HAN, PRIVATE USE AREA E000, null"); eq("a☃b".split("\\N{SNOWMAN}").length, 2);
            eq(Character.getDirectionality('א'), Character.DIRECTIONALITY_RIGHT_TO_LEFT); eq(Character.isWhitespace('\u00a0'), false); eq(Character.isSpaceChar('\u00a0'), true); eq(Character.isJavaIdentifierStart('$'), true);
            eq("STRASSE ΣΑΣ".toLowerCase(Locale.ROOT), "strasse σας"); eq("ß ﬁ ŉ".toUpperCase(Locale.ROOT), "SS FI ʼN"); eq("I".toLowerCase(new Locale("tr")), "ı"); eq("Ａbc".equalsIgnoreCase("ａBC"), true);
            eq("a1 é٣_".replaceAll("\\w", "x"), "xx xxx"); eq("x\u2028y".split("\\R").length, 2); eq("Ünal".matches("\\p{Lu}\\p{Ll}+"), true); eq(new java.text.Bidi("abc אבג", 0).getRunCount(), 2);
        });
        s.test("letters of other scripts in ours", () -> {
            eq(android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII").transliterate("Привет, Žluťoučký, Ελλάδα, こんにちは"), "Privet, Zlutoucky, Ellada, kon'nichiha");
            eq(android.icu.text.Transliterator.getInstance("Katakana-Hiragana").transliterate("カタカナ"), "かたかな");
        });
        s.test("broken fonts", () -> {
            byte[] d; try (InputStream i = new FileInputStream("/system/fonts/Roboto-Regular.ttf")) { d = Suite.all(i); }
            Bitmap b = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888); Canvas c = new Canvas(b); Random r = new Random(4); int good = 0;
            for (int k = 0; k < 60; k++) {
                byte[] x = k < 20 ? Arrays.copyOf(d, 1 + r.nextInt(d.length)) : d.clone();
                // what tables there are, and where, or anything at all
                if (k >= 20) for (int i = 0; i < 40; i++) x[k < 40 ? r.nextInt(300) : r.nextInt(x.length)] = (byte) r.nextInt();
                ByteBuffer f = ByteBuffer.allocateDirect(x.length); f.put(x); f.flip();
                Typeface t; try { t = new Typeface.CustomFallbackBuilder(new android.graphics.fonts.FontFamily.Builder(new Font.Builder(f).build()).build()).build(); } catch (IOException | IllegalArgumentException | IllegalStateException e) { continue; }
                Paint p = new Paint(); p.setTypeface(t); p.setTextSize(30); p.measureText("Hello, AVfi é"); c.drawText("Hello", 0, 30, p); Path q = new Path(); p.getTextPath("g8", 0, 2, 0, 0, q); good++;
            }
            eq(good > 0, true);
            // numbers beyond the end are the mistake of whoever says them
            Paint p = new Paint(); char[] h = new char[4]; Runnable[] bad = { () -> c.drawText(h, 2, 9, 0, 0, p), () -> p.measureText(h, 3, 4), () -> b.getPixels(new int[3], 0, 40, 0, 0, 40, 40), () -> new java.util.zip.CRC32().update(new byte[2], 1, 5),
                () -> BitmapFactory.decodeByteArray(new byte[3], 2, 9), () -> c.drawVertices(Canvas.VertexMode.TRIANGLES, 60, new float[6], 0, null, 0, null, 0, null, 0, 0, p) };
            for (int i = 0; i < bad.length; i++) try { bad[i].run(); eq(i, "refused"); } catch (IndexOutOfBoundsException e) { }
        });
    }
}
