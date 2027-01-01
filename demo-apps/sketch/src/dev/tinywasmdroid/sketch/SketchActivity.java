package dev.tinywasmdroid.sketch;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.ArrayList;

/**
 * A small drawing app that exercises touch input, custom drawing and simple widgets.
 * It is written for this project and has no third-party dependencies.
 */
public class SketchActivity extends Activity {
    static final int[] COLORS = {
            0xFF1F2937, 0xFFEF4444, 0xFFF59E0B, 0xFF10B981,
            0xFF0EA5E9, 0xFF4F46E5, 0xFFA855F7, 0xFFEC4899
    };
    static final int[] COLOR_LABELS = {
            R.string.charcoal, R.string.coral, R.string.amber, R.string.emerald,
            R.string.sky, R.string.indigo, R.string.violet, R.string.pink
    };
    String colorName(int i) { return getString(COLOR_LABELS[i]); }

    private static final int INK = 0xFF0F172A;
    private static final int MUTED = 0xFF64748B;
    private static final int PAPER = 0xFFFFFDF8;
    private static final int PANEL = 0xFF101827;

    private float density;
    private SketchView sketch;
    private Swatch[] swatches;
    private TextView activeColor;

    private int dp(int value) {
        return Math.round(value * density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        density = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(PANEL);
        getWindow().setNavigationBarColor(PANEL);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(PAPER);

        // Header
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

        // Palette
        LinearLayout palette = new LinearLayout(this);
        palette.setOrientation(LinearLayout.HORIZONTAL);
        palette.setGravity(Gravity.CENTER_VERTICAL);
        palette.setBackgroundColor(Color.WHITE);
        palette.setPadding(dp(10), dp(8), dp(10), dp(4));

        swatches = new Swatch[COLORS.length];
        for (int i = 0; i < COLORS.length; i++) {
            final int index = i;
            Swatch swatch = new Swatch(this, COLORS[i], colorName(i), density);
            swatch.setSelected(i == 0);
            swatch.setLayoutParams(new LinearLayout.LayoutParams(0, dp(40), 1f));
            swatch.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    chooseColor(index);
                }
            });
            swatches[i] = swatch;
            palette.addView(swatch);
        }
        root.addView(palette);

        activeColor = new TextView(this);
        activeColor.setText(R.string.charcoal);
        activeColor.setTextColor(MUTED);
        activeColor.setTextSize(12);
        activeColor.setGravity(Gravity.CENTER);
        activeColor.setBackgroundColor(Color.WHITE);
        activeColor.setPadding(0, dp(2), 0, dp(8));
        root.addView(activeColor);

        // Drawing surface
        sketch = new SketchView(this, density);
        sketch.setBrush(COLORS[0], dp(6));
        LinearLayout.LayoutParams sketchLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(sketch, sketchLp);

        // Footer controls
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBackgroundColor(Color.WHITE);
        footer.setPadding(dp(16), dp(8), dp(12), dp(10));

        TextView brushLabel = new TextView(this);
        brushLabel.setText(R.string.brush);
        brushLabel.setTextColor(MUTED);
        brushLabel.setTextSize(12);
        footer.addView(brushLabel);

        final TextView sizeLabel = new TextView(this);
        sizeLabel.setText("6");
        sizeLabel.setTextColor(INK);
        sizeLabel.setTextSize(13);
        sizeLabel.setTypeface(Typeface.DEFAULT_BOLD);
        sizeLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams sizeLp = new LinearLayout.LayoutParams(dp(28), dp(36));
        sizeLp.leftMargin = dp(6);
        sizeLp.rightMargin = dp(4);

        SeekBar seek = new SeekBar(this);
        seek.setMax(22);
        seek.setProgress(6);
        seek.setProgressTintList(ColorStateList.valueOf(0xFF0F172A));
        seek.setThumbTintList(ColorStateList.valueOf(0xFF0F172A));
        LinearLayout.LayoutParams seekLp = new LinearLayout.LayoutParams(0, dp(36), 1f);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int width = Math.max(2, progress);
                sizeLabel.setText(String.valueOf(width));
                sketch.setBrush(sketch.color, dp(width));
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });

        TextView undo = makeAction(getString(R.string.undo), false);
        undo.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sketch.undo(); }
        });
        LinearLayout.LayoutParams undoLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        undoLp.leftMargin = dp(8);

        TextView clear = makeAction(getString(R.string.clear), true);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sketch.clear(); }
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        clearLp.leftMargin = dp(6);

        footer.addView(seek, seekLp);
        footer.addView(sizeLabel, sizeLp);
        footer.addView(undo, undoLp);
        footer.addView(clear, clearLp);
        root.addView(footer);

        setContentView(root);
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
        bg.setColor(primary ? 0xFF0F172A : 0xFFF1F5F9);
        button.setBackground(bg);
        button.setClickable(true);
        button.setFocusable(true);
        return button;
    }

    private void chooseColor(int index) {
        for (int i = 0; i < swatches.length; i++) swatches[i].setSelected(i == index);
        sketch.setBrush(COLORS[index], sketch.widthPx);
        activeColor.setText(colorName(index));
    }

    /** A round color chip that draws its own selected ring. */
    static class Swatch extends View {
        private final int color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;

        Swatch(Context context, int color, String name, float density) {
            super(context);
            this.color = color;
            this.density = density;
            setContentDescription(name);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float radius = Math.min(getWidth(), getHeight()) / 2f;
            if (isSelected()) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(2.2f * density);
                paint.setColor(0xFF0F172A);
                canvas.drawCircle(cx, cy, radius - 2f * density, paint);
            }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            float inset = isSelected() ? 7f : 4.5f;
            canvas.drawCircle(cx, cy, radius - inset * density, paint);
        }
    }

    /** The drawing surface: keeps every finished stroke so undo is cheap. */
    static class SketchView extends View {
        static class Stroke {
            final Path path = new Path();
            final int color;
            final float width;
            Stroke(int color, float width) {
                this.color = color;
                this.width = width;
            }
        }

        private final float density;
        private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dots = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final ArrayList<Stroke> strokes = new ArrayList<Stroke>();
        private Stroke current;
        private float dotSpacing;
        int color = COLORS[0];
        float widthPx;

        SketchView(Context context, float density) {
            super(context);
            this.density = density;
            brush.setStyle(Paint.Style.STROKE);
            brush.setStrokeCap(Paint.Cap.ROUND);
            brush.setStrokeJoin(Paint.Join.ROUND);
            dots.setColor(0xFFEDE6D8);
            dots.setStyle(Paint.Style.FILL);
            dotSpacing = 22f * density;
            setBackgroundColor(PAPER);
        }

        void setBrush(int color, float widthPx) {
            this.color = color;
            this.widthPx = Math.max(2f * density, widthPx);
            invalidate();
        }

        void clear() {
            strokes.clear();
            current = null;
            invalidate();
        }

        void undo() {
            current = null;
            if (!strokes.isEmpty()) strokes.remove(strokes.size() - 1);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            // A faint dot grid gives the surface a paper-like feel.
            float w = getWidth();
            float h = getHeight();
            for (float y = dotSpacing; y < h; y += dotSpacing) {
                for (float x = dotSpacing; x < w; x += dotSpacing) {
                    canvas.drawCircle(x, y, 1.1f * density, dots);
                }
            }
            for (int i = 0; i < strokes.size(); i++) drawStroke(canvas, strokes.get(i));
            if (current != null) drawStroke(canvas, current);
        }

        private void drawStroke(Canvas canvas, Stroke stroke) {
            brush.setColor(stroke.color);
            brush.setStrokeWidth(stroke.width);
            canvas.drawPath(stroke.path, brush);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX();
            float y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    current = new Stroke(color, widthPx);
                    current.path.moveTo(x, y);
                    current.path.lineTo(x + 0.1f, y + 0.1f);
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (current != null) {
                        current.path.lineTo(x, y);
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (current != null) {
                        if (event.getActionMasked() == MotionEvent.ACTION_UP) current.path.lineTo(x, y);
                        strokes.add(current);
                        current = null;
                        invalidate();
                    }
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }
}
