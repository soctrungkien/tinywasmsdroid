package id.tinydroid.suite;

import android.icu.text.ListFormatter;
import android.icu.text.PluralRules;
import android.icu.text.RelativeDateTimeFormatter;
import java.text.*;
import java.util.*;

/** Languages of every kind: what ICU says about them. */
class World {
    static void eq(Object a, Object b) { Suite.eq(a, b); }
    static final String[] TAGS = { "de-DE", "fr-FR", "pl-PL", "ru-RU", "tr-TR", "ar-EG", "iw-IL", "fa-IR", "hi-IN", "bn-BD", "ta-IN", "th-TH", "ja-JP", "zh-CN", "zh-TW", "ko-KR", "vi-VN" };
    /** A day, a day with a time, numbers, money, how many, a list, how long ago, first day of the week, which way */
    static String say(String tag) {
        Locale l = Locale.forLanguageTag(tag); Date t = new Date(1583245504000L); TimeZone z = TimeZone.getTimeZone("Europe/Berlin"); StringBuilder o = new StringBuilder(); DateFormat f = DateFormat.getDateInstance(DateFormat.FULL, l); f.setTimeZone(z); o.append(f.format(t));
        f = new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(l, "yMMMEdhm"), l); f.setTimeZone(z); o.append('|').append(f.format(t)).append('|').append(NumberFormat.getInstance(l).format(-1234567.891)).append('|').append(NumberFormat.getCurrencyInstance(l).format(1234.5)).append('|').append(NumberFormat.getPercentInstance(l).format(.25));
        for (int i : new int[] { 0, 1, 2, 5, 21 }) o.append(i == 0 ? '|' : ' ').append(PluralRules.forLocale(l).select(i));
        return o.append('|').append(ListFormatter.getInstance(l).format("A", "B", "C")).append('|').append(RelativeDateTimeFormatter.getInstance(l).format(5, RelativeDateTimeFormatter.Direction.LAST, RelativeDateTimeFormatter.RelativeUnit.MINUTES)).append('|').append(Calendar.getInstance(l).getFirstDayOfWeek()).append(' ').append(android.text.TextUtils.getLayoutDirectionFromLocale(l)).toString();
    }
    static String sort(String tag, String s) { String[] w = s.split(" "); Arrays.sort(w, Collator.getInstance(Locale.forLanguageTag(tag))); return String.join(" ", w); }
    static String cut(BreakIterator b, String s) { StringBuilder o = new StringBuilder(); b.setText(s); int a = b.first(); for (int e = b.next(); e != BreakIterator.DONE; a = e, e = b.next()) o.append(a == 0 ? "" : "|").append(s, a, e); return o.toString(); }
    static final String[] WANT = {
        "Dienstag, 3. März 2020|Di., 3. März 2020, 3:25 PM|-1.234.567,891|1.234,50\u00a0€|25\u00a0%|other one other other other|A, B und C|vor 5 Minuten|2 0",
        "mardi 3 mars 2020|mar. 3 mars 2020 à 3:25 PM|-1\u202f234\u202f567,891|1\u202f234,50\u00a0€|25\u00a0%|one one other other other|A, B et C|il y a 5 minutes|2 0",
        "wtorek, 3 marca 2020|wt., 3 mar 2020, 3:25 PM|-1\u00a0234\u00a0567,891|1\u00a0234,50\u00a0zł|25%|many one few many many|A, B i C|5 minut temu|2 0",
        "вторник, 3 марта 2020 г.|вт, 3 мар. 2020 г., 3:25 PM|-1\u00a0234\u00a0567,891|1\u00a0234,50\u00a0₽|25\u00a0%|many one few many one|A, B и C|5 минут назад|2 0",
        "3 Mart 2020 Salı|3 Mar 2020 Sal ÖS 3:25|-1.234.567,891|₺1.234,50|%25|other one other other other|A, B ve C|5 dakika önce|2 0",
        "الثلاثاء، ٣ مارس ٢٠٢٠|الثلاثاء، ٣ مارس ٢٠٢٠ ٣:٢٥ م|-١٬٢٣٤٬٥٦٧٫٨٩١|١٬٢٣٤٫٥٠\u00a0ج.م.\u200f|٢٥٪|zero one two few many|A وB وC|قبل ٥ دقائق|7 1",
        "יום שלישי, 3 במרץ 2020|יום ג׳, 3 במרץ 2020, 3:25 אחה״צ|-1,234,567.891|\u200f1,234.50\u00a0₪|25%|other one two other other|A, B וC|לפני 5 דקות|1 1",
        "سه\u200cشنبه ۳ مارس ۲۰۲۰|سه\u200cشنبه ۳ مارس ۲۰۲۰،\u200f ۳:۲۵ بعدازظهر|−۱٬۲۳۴٬۵۶۷٫۸۹۱|\u200eریال۱٬۲۳۴|۲۵٪|one one other other other|A،\u200f B، و C|۵ دقیقه پیش|7 1",
        "मंगलवार, 3 मार्च 2020|मंगल, 3 मार्च 2020, 3:25 pm|-12,34,567.891|₹1,234.50|25%|one one other other other|A, B, और C|5 मिनट पहले|1 0",
        "মঙ্গলবার, ৩ মার্চ, ২০২০|মঙ্গল, ৩ মার্চ, ২০২০ ৩:২৫ PM|-১২,৩৪,৫৬৭.৮৯১|১,২৩৪.৫০৳|২৫%|one one other other other|A, B এবং C|৫ মিনিট আগে|1 0",
        "செவ்வாய், 3 மார்ச், 2020|செவ்., 3 மார்., 2020, பிற்பகல் 3:25|-12,34,567.891|₹\u00a01,234.50|25%|other one other other other|A, B மற்றும் C|5 நிமிடங்களுக்கு முன்|1 0",
        "วันอังคารที่ 3 มีนาคม ค.ศ. 2020|อ. 3 มี.ค. 2020 3:25 หลังเที่ยง|-1,234,567.891|฿1,234.50|25%|other other other other other|A B และC|5 นาทีที่ผ่านมา|1 0",
        "2020年3月3日火曜日|2020年3月3日(火) 午後3:25|-1,234,567.891|￥1,234|25%|other other other other other|A、B、C|5 分前|1 0",
        "2020年3月3日星期二|2020年3月3日周二 下午3:25|-1,234,567.891|¥1,234.50|25%|other other other other other|A、B和C|5分钟前|1 0",
        "2020年3月3日 星期二|2020年3月3日 週二 下午3:25|-1,234,567.891|$1,234.50|25%|other other other other other|A、B和C|5 分鐘前|1 0",
        "2020년 3월 3일 화요일|2020년 3월 3일 (화) 오후 3:25|-1,234,567.891|₩1,234|25%|other other other other other|A, B 및 C|5분 전|1 0",
        "Thứ Ba, 3 tháng 3, 2020|3:25 CH, Th 3, 3 thg 3, 2020|-1.234.567,891|1.234\u00a0₫|25%|other other other other other|A, B và C|5 phút trước|2 0",
    };
    /** On an image that lacks the data of all languages but English and Indonesian (tests/suite.sh), others get English, and a run of letters without spaces is one word */
    static void few(Suite s) {
        s.test("few languages", () -> {
            eq(Locale.getDefault().toLanguageTag(), "en-DE"); eq(say("de-DE"), "Tuesday, March 3, 2020|Tue, Mar 3, 2020, 3:25 PM|-1,234,567.891|€1,234.50|25%|other one other other other|A, B, and C|5 minutes ago|2 0");
            eq(new SimpleDateFormat("EEEE, d MMMM", new Locale("in", "ID")).format(new Date(120, 2, 3)), "Selasa, 3 Maret"); eq(cut(BreakIterator.getWordInstance(new Locale("th")), "สวัสดีชาวโลก 東京へ, a"), "สวัสดีชาวโลก| |東京へ|,| |a");
        });
    }
    static void all(Suite s) {
        s.test("dates and numbers of 17 languages", () -> { for (int i = 0; i < TAGS.length; i++) eq(say(TAGS[i]), WANT[i]); });
        s.test("languages: order, names, capitals", () -> {
            eq(sort("sv", "zon ö ä å a b"), "a b zon å ä ö"); eq(sort("de", "zon ö ä å a b"), "a å ä b ö zon"); eq(sort("tr", "I i ı İ h j"), "h ı I i İ j"); eq(sort("cs", "ch c h d i"), "c d h ch i"); eq(sort("ja", "カ 中 あ 一 か"), "あ カ か 一 中"); eq(sort("zh", "中 一 文 人"), "人 文 一 中"); eq(sort("ko", "하 가 나"), "가 나 하"); eq(sort("ru", "я ё е ж"), "е ё ж я");
            Locale ja = Locale.JAPAN, tw = Locale.TAIWAN; eq(ja.getDisplayName(ja), "日本語 (日本)"); eq(Locale.US.getDisplayName(tw), "英文 (美國)"); eq(Locale.US.getDisplayName(Locale.CHINA), "英语 (美国)"); eq(new Locale("ar", "EG").getDisplayName(Locale.FRANCE), "arabe (Égypte)"); eq(Currency.getInstance("EUR").getDisplayName(Locale.GERMANY), "Euro"); eq(Currency.getInstance("JPY").getSymbol(ja), "￥");
            eq("istanbul".toUpperCase(new Locale("tr")), "İSTANBUL"); eq("ISI".toLowerCase(new Locale("az")), "ısı"); eq("Ì".toLowerCase(new Locale("lt")), "i\u0307\u0300"); eq("μαΐου ρόιδο".toUpperCase(new Locale("el")), "ΜΑΪΟΥ ΡΟΪΔΟ");
            TimeZone z = TimeZone.getTimeZone("Asia/Tokyo"); eq(z.getDisplayName(false, TimeZone.LONG, ja), "日本標準時"); eq(z.getDisplayName(false, TimeZone.LONG, Locale.FRANCE), "heure normale du Japon"); eq(TimeZone.getTimeZone("Europe/Paris").getDisplayName(true, TimeZone.SHORT, Locale.GERMANY), "MESZ"); eq(TimeZone.getTimeZone("PRC").getDisplayName(false, TimeZone.LONG, Locale.US), "China Standard Time");
            Set<String> all = new HashSet<>(); for (Locale l : Locale.getAvailableLocales()) all.add(l.toLanguageTag()); eq(all.size() > 700 && all.contains("sw-KE") && all.contains("he-IL") && all.contains("zh-Hant-TW"), true);
        });
        s.test("languages: Android's words for an app that chooses its own", () -> {
            // others than those of the device first, then the ones that every device has
            for (String[] x : new String[][] { { "de", "Abbrechen", "Kopieren" }, { "fr", "Annuler", "Copier" }, { "zh-TW", "取消", "複製" }, { "id", "Batal", "Salin" }, { "en", "Cancel", "Copy" } }) {
                android.content.res.Configuration c = new android.content.res.Configuration(); c.setLocale(Locale.forLanguageTag(x[0])); android.content.Context d = s.createConfigurationContext(c);
                eq(d.getString(android.R.string.cancel) + " " + d.getString(android.R.string.copy), x[1] + " " + x[2]);
            }
        });
        s.test("languages: words without spaces", () -> {
            eq(cut(BreakIterator.getWordInstance(new Locale("th")), "สวัสดีชาวโลก"), "สวัสดี|ชาว|โลก"); eq(cut(BreakIterator.getWordInstance(Locale.JAPAN), "東京へ行きます"), "東京|へ|行き|ます"); eq(cut(BreakIterator.getWordInstance(new Locale("km")), "សួស្តីពិភពលោក"), "សួស្តី|ពិភពលោក");
            eq(cut(BreakIterator.getLineInstance(new Locale("th")), "ยินดีต้อนรับ โลก"), "ยินดี|ต้อนรับ |โลก"); eq(cut(BreakIterator.getCharacterInstance(new Locale("hi")), "नमस्ते"), "न|म|स्ते");
        });
    }
}
