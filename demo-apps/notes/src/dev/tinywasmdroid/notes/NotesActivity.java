package dev.tinywasmdroid.notes;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * A tiny notepad that stores its text in SharedPreferences, written for this project.
 * It is useful for trying out the on-screen keyboard and browser-backed storage.
 */
public class NotesActivity extends Activity {
    private static final int INK = 0xFF0F172A;
    private static final int MUTED = 0xFF64748B;
    private static final int PANEL = 0xFF101827;
    private static final int BLUE = 0xFF1D4ED8;

    private float density;
    private EditText editor;
    private TextView status;
    private SharedPreferences prefs;
    private boolean loading = false;
    private boolean dirty = false;
    private String savedText = "";

    private int dp(int value) {
        return Math.round(value * density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("pocket_notes", Context.MODE_PRIVATE);
        getWindow().setStatusBarColor(PANEL);
        getWindow().setNavigationBarColor(PANEL);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFFF1F5F9);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setBackgroundColor(PANEL);
        header.setPadding(dp(20), dp(14), dp(20), dp(13));

        TextView title = new TextView(this);
        title.setText(R.string.title);
        title.setTextColor(Color.WHITE);
        title.setTextSize(22);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        header.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText(R.string.subtitle);
        subtitle.setTextColor(0xFF9CA8BD);
        subtitle.setTextSize(13);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(2);
        header.addView(subtitle, subLp);
        root.addView(header);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(12));

        editor = new EditText(this);
        editor.setHint(R.string.hint);
        editor.setTextSize(17);
        editor.setTextColor(INK);
        editor.setHintTextColor(0xFF94A3B8);
        editor.setGravity(Gravity.TOP | Gravity.START);
        editor.setPadding(dp(18), dp(16), dp(18), dp(16));
        editor.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        editor.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        editor.setSingleLine(false);
        editor.setHorizontallyScrolling(false);
        GradientDrawable field = new GradientDrawable();
        field.setColor(Color.WHITE);
        field.setCornerRadius(dp(18));
        field.setStroke(dp(1), 0xFFE2E8F0);
        editor.setBackground(field);
        LinearLayout.LayoutParams editorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        body.addView(editor, editorLp);

        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = dp(12);

        status = new TextView(this);
        status.setTextColor(MUTED);
        status.setTextSize(12);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        footer.addView(status, new LinearLayout.LayoutParams(0, dp(40), 1f));

        TextView clear = makeAction(getString(R.string.clear), false);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (editor.getText().length() == 0) return;
                editor.setText("");
                editor.requestFocus();
            }
        });
        footer.addView(clear, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)));

        TextView save = makeAction(getString(R.string.save_note), true);
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { save(false); }
        });
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(40));
        saveLp.leftMargin = dp(8);
        footer.addView(save, saveLp);

        body.addView(footer, footerLp);
        root.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        String stored = prefs.getString("note", "");
        savedText = stored;
        loading = true;
        editor.setText(stored);
        editor.setSelection(editor.getText().length());
        loading = false;
        if (stored.length() == 0) status.setText(R.string.new_note);
        else status.setText("Saved note restored · " + stored.length() + " characters");

        editor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (loading) return;
                if (s.toString().equals(savedText)) {
                    dirty = false;
                    status.setText("Saved · " + s.length() + " characters");
                } else {
                    dirty = true;
                    status.setText("Unsaved changes · " + s.length() + " characters");
                }
            }
        });
    }

    private TextView makeAction(String label, boolean primary) {
        TextView button = new TextView(this);
        button.setText(label);
        button.setTextSize(13);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(14), 0, dp(14), 0);
        button.setTextColor(primary ? Color.WHITE : INK);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(primary ? BLUE : 0xFFFFFFFF);
        if (!primary) bg.setStroke(dp(1), 0xFFE2E8F0);
        button.setBackground(bg);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void save(boolean automatic) {
        String text = editor.getText().toString();
        boolean ok = prefs.edit().putString("note", text).commit();
        if (ok) {
            savedText = text;
            dirty = false;
            String time = String.format(Locale.US, "%02d:%02d",
                    new java.util.Date().getHours(), new java.util.Date().getMinutes());
            status.setText(getString(R.string.saved, time, text.length()));
            if (!automatic) Toast.makeText(this, R.string.note_saved, Toast.LENGTH_SHORT).show();
        } else {
            status.setText(R.string.save_failed);
            if (!automatic) Toast.makeText(this, R.string.could_not_save, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (dirty) save(true);
    }
}
