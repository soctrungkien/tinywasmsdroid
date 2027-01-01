package tinydroid;

import android.app.*;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

import static tinydroid.Sys.tr;

/** Keys for games, in the settings: the apps in which keys do something else, and whether that counts. What they do one says in the app itself, where one sees it (KeyEditor). */
public final class KeyPage extends Activity {
    static final String PAGE = "tinydroid.KeyPage";
    private LinearLayout page;
    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView text(String s, float sp, int color) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(color); t.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START); return t; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Browse.clear(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(-1);
        TextView title = text(tr("Keys for games"), 20, -1);
        title.setGravity(Gravity.CENTER_VERTICAL); title.setBackgroundColor(Browse.DEEP); title.setPaddingRelative(dp(20), dp(24), dp(20), 0);
        root.addView(title, new LinearLayout.LayoutParams(-1, dp(80)));
        page = new LinearLayout(this); page.setOrientation(LinearLayout.VERTICAL); page.setPadding(0, 0, 0, dp(24));
        // (with a keyboard it may have the focus itself, and would get dark)
        ScrollView s = new ScrollView(this); s.setDefaultFocusHighlightEnabled(false); s.addView(page);
        root.addView(s, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        fill();
    }
    /** Apps that somebody can open, by their names: those with keys, or the others */
    private static List<Apps.App> apps(boolean with) {
        List<String> k = Keymap.apps();
        List<Apps.App> l = new ArrayList<>();
        for (Apps.App a : Apps.list()) if (!a.home && !a.main.isEmpty() && k.contains(a.pkg) == with) l.add(a);
        l.sort((x, y) -> x.label.compareToIgnoreCase(y.label));
        return l;
    }
    private void fill() {
        page.removeAllViews();
        TextView t = text(tr("In a game that is made for fingers, a key can touch a place, swipe, move a stick or be another key. Ctrl+Shift+F9 in the game shows what the keys do there, and lets you change it."), 14, Browse.SOFT);
        t.setPadding(dp(20), dp(16), dp(20), dp(8));
        page.addView(t);
        for (Apps.App a : apps(true)) row(a);
        TextView n = text(tr("Set up keys for another app"), 16, Browse.BLUE);
        n.setPadding(dp(20), dp(16), dp(20), dp(16)); n.setBackground(ripple());
        n.setOnClickListener(v -> choose(tr("Set up keys for another app"), apps(false), this::edit));
        page.addView(n);
    }
    /** (It may be that of the app in front.) */
    private void changed() { Sys.host("keys"); fill(); }
    private static Drawable ripple() { return new RippleDrawable(ColorStateList.valueOf(0x1f1f57c3), null, new ColorDrawable(-1)); }
    private void row(Apps.App a) {
        Keymap m = new Keymap(a.pkg);
        LinearLayout r = new LinearLayout(this), n = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL); r.setPaddingRelative(dp(20), dp(10), dp(12), dp(10)); r.setBackground(ripple());
        ImageView i = new ImageView(this); i.setImageBitmap(a.icon());
        r.addView(i, new LinearLayout.LayoutParams(dp(40), dp(40)));
        int k = 0;
        for (Keymap.Entry e : m.all) k += e.pressed().length;
        n.setOrientation(LinearLayout.VERTICAL); n.setPaddingRelative(dp(16), 0, dp(8), 0);
        n.addView(text(a.label, 16, Browse.INK)); n.addView(text(m.on ? tr("{0} {0|key|keys}", k) : tr("Off"), 13, Browse.SOFT));
        r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        CheckBox on = new CheckBox(this); on.setChecked(m.on); on.setButtonTintList(ColorStateList.valueOf(Browse.BLUE)); on.setContentDescription(a.label);
        on.setOnCheckedChangeListener((v, x) -> { m.on = x; m.write(); changed(); });
        r.addView(on);
        r.setContentDescription(a.label);
        r.setOnClickListener(v -> {
            PopupMenu p = new PopupMenu(this, n);
            p.getMenu().add(tr("Edit")).setOnMenuItemClickListener(x -> { edit(a); return true; });
            p.getMenu().add(tr("Copy to another app")).setOnMenuItemClickListener(x -> { List<Apps.App> l = apps(true); l.removeIf(o -> o.pkg.equals(a.pkg)); l.addAll(apps(false)); choose(tr("Copy to another app"), l, o -> copy(m, o)); return true; });
            p.getMenu().add(tr("Delete")).setOnMenuItemClickListener(x -> { ask(tr("Delete the keys of {0}?", a.label), tr("Delete"), () -> { Keymap.delete(a.pkg); changed(); }); return true; });
            p.show();
        });
        page.addView(r);
    }
    /** The app opens, and with it the layer in which its keys are set up. */
    private void edit(Apps.App a) { Prefs.keys(a.pkg); startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(a.pkg, a.main)); }
    private void copy(Keymap m, Apps.App to) {
        Keymap t = new Keymap(to.pkg);
        Runnable r = () -> { t.on = true; t.all.clear(); t.all.addAll(m.all); t.write(); changed(); };
        if (t.all.isEmpty()) r.run(); else ask(tr("{0} has keys already. Replace them?", to.label), tr("Replace"), r);
    }
    private void choose(String title, List<Apps.App> l, Consumer<Apps.App> then) {
        String[] n = new String[l.size()];
        for (int i = 0; i < n.length; i++) n[i] = l.get(i).label;
        new AlertDialog.Builder(this).setTitle(title).setItems(n, (d, i) -> then.accept(l.get(i))).setNegativeButton(tr("Cancel"), null).show();
    }
    private void ask(String s, String yes, Runnable r) { new AlertDialog.Builder(this).setMessage(s).setPositiveButton(yes, (d, i) -> r.run()).setNegativeButton(tr("Cancel"), null).show(); }
}
