package com.fserrano.mandotv;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Base común para las pantallas de herramientas (mismo estilo oscuro que el mando). */
abstract class ToolActivity extends Activity {

    static final int BG = 0xFF101114;
    static final int PANEL = 0xFF1A1C22;
    static final int BTN = 0xFF2A2D35;
    static final int TXT = 0xFFECECEC;
    static final int SUB = 0xFF9A9DA6;
    static final int RED = 0xFFE53935;
    static final int BLUE = 0xFF3D7BFD;
    static final int GREEN = 0xFF2E9E5B;

    protected final Handler handler = new Handler(Looper.getMainLooper());
    protected float dp;
    protected LinearLayout content;
    protected TextView titleView, subtitleView;
    private Toast lastToast;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout page = vbox();
        page.setBackgroundColor(BG);
        page.setPadding(px(16), px(18), px(16), 0);

        LinearLayout header = hbox();
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = label("◀", 20, TXT, true);
        back.setPadding(px(4), px(6), px(14), px(6));
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back);
        titleView = label("", 21, TXT, true);
        titleView.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        page.addView(header);

        subtitleView = label("", 13, SUB, false);
        subtitleView.setGravity(Gravity.START);
        subtitleView.setPadding(px(4), px(6), px(4), px(10));
        page.addView(subtitleView);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        content = vbox();
        content.setPadding(0, 0, 0, px(28));
        sv.addView(content, new ViewGroup.LayoutParams(-1, -2));
        page.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(page);
    }

    protected void setTitles(String title, String subtitle) {
        titleView.setText(title);
        subtitleView.setText(subtitle == null ? "" : subtitle);
        subtitleView.setVisibility(subtitle == null || subtitle.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---------- utilidades ----------

    int px(float v) { return Math.round(v * dp); }

    LinearLayout vbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    LinearLayout hbox() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    TextView label(String text, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    RippleDrawable bg(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(radius);
        return new RippleDrawable(ColorStateList.valueOf(0x55FFFFFF), g, mask);
    }

    /** Botón ancho con texto. */
    TextView button(String text, int color, View.OnClickListener l) {
        TextView b = label(text, 15, TXT, true);
        b.setBackground(bg(color, px(16)));
        b.setPadding(px(14), px(12), px(14), px(12));
        b.setClickable(true);
        b.setHapticFeedbackEnabled(false);
        b.setSoundEffectsEnabled(false);
        b.setOnClickListener(l);
        return b;
    }

    /** Fila de lista: título grande + detalle pequeño. */
    LinearLayout listRow(String title, String detail, View.OnClickListener l) {
        LinearLayout r = vbox();
        r.setBackground(bg(PANEL, px(14)));
        r.setPadding(px(14), px(11), px(14), px(11));
        TextView t = label(title, 16, TXT, true);
        t.setGravity(Gravity.START);
        r.addView(t);
        if (detail != null && !detail.isEmpty()) {
            TextView d = label(detail, 13, SUB, false);
            d.setGravity(Gravity.START);
            d.setPadding(0, px(2), 0, 0);
            r.addView(d);
        }
        if (l != null) { r.setClickable(true); r.setOnClickListener(l); }
        r.setHapticFeedbackEnabled(false);
        r.setSoundEffectsEnabled(false);
        return r;
    }

    void addSpaced(LinearLayout parent, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, px(4), 0, px(4));
        parent.addView(v, lp);
    }

    EditText field(String hint, Runnable onChange) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(TXT);
        e.setHintTextColor(SUB);
        e.setSingleLine(true);
        if (onChange != null) {
            e.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) { onChange.run(); }
            });
        }
        return e;
    }

    void toast(String msg) {
        if (lastToast != null) lastToast.cancel();
        lastToast = Toast.makeText(this, msg, Toast.LENGTH_SHORT);
        lastToast.show();
    }

    void ui(Runnable r) { handler.post(r); }
}
