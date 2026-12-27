package com.ivaanjc.facturadorobrador;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Pequeño sistema visual propio: crema, verde azulado y naranja de obrador. */
final class Ui {
    final Context ctx;
    final boolean dark;
    final int bg;
    final int surface;
    final int surfaceSoft;
    final int ink;
    final int muted;
    final int border;
    final int teal = Color.rgb(43, 122, 120);
    final int tealDark = Color.rgb(23, 37, 42);
    final int orange = Color.rgb(232, 131, 58);
    final int green = Color.rgb(46, 125, 50);
    final int red = Color.rgb(198, 40, 40);

    Ui(Context ctx) {
        this.ctx = ctx;
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = mode == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? Color.rgb(16, 24, 27) : Color.rgb(255, 247, 237);
        surface = dark ? Color.rgb(27, 38, 43) : Color.WHITE;
        surfaceSoft = dark ? Color.rgb(34, 48, 54) : Color.rgb(255, 241, 224);
        ink = dark ? Color.rgb(243, 239, 232) : Color.rgb(38, 50, 56);
        muted = dark ? Color.rgb(168, 182, 186) : Color.rgb(107, 122, 128);
        border = dark ? Color.rgb(44, 58, 64) : Color.rgb(232, 221, 208);
    }

    int dp(float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    LinearLayout column() {
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    LinearLayout row() {
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    LinearLayout.LayoutParams weighted(float weight) {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
    }

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    GradientDrawable cardBackground() {
        GradientDrawable d = rounded(surface, 20);
        d.setStroke(dp(1), border);
        return d;
    }

    GradientDrawable inputBackground() {
        GradientDrawable d = rounded(dark ? surfaceSoft : Color.rgb(255, 252, 247), 14);
        d.setStroke(dp(1), border);
        return d;
    }

    GradientDrawable gradient(int start, int end, float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    LinearLayout card() {
        LinearLayout card = column();
        card.setBackground(cardBackground());
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        card.setElevation(dp(2));
        LinearLayout.LayoutParams params = matchWrap();
        params.setMargins(dp(14), dp(7), dp(14), dp(7));
        card.setLayoutParams(params);
        return card;
    }

    TextView text(String value, float sizeSp, int color, boolean bold) {
        TextView tv = new TextView(ctx);
        tv.setText(value);
        tv.setTextSize(sizeSp);
        tv.setTextColor(color);
        tv.setTypeface(Typeface.create("sans", bold ? Typeface.BOLD : Typeface.NORMAL));
        tv.setLineSpacing(0, 1.08f);
        return tv;
    }

    TextView sectionTitle(String value) {
        TextView tv = text(value, 17, ink, true);
        tv.setPadding(0, 0, 0, dp(10));
        return tv;
    }

    TextView label(String value) {
        TextView tv = text(value, 13, muted, true);
        tv.setPadding(dp(2), dp(8), 0, dp(5));
        return tv;
    }

    EditText input(String hint, int inputType) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(muted);
        et.setTextColor(ink);
        et.setTextSize(16);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setBackground(inputBackground());
        et.setPadding(dp(13), dp(11), dp(13), dp(11));
        et.setMinHeight(dp(50));
        return et;
    }

    EditText decimalInput(String hint) {
        return input(hint, InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL | InputType.TYPE_NUMBER_FLAG_SIGNED);
    }

    Button button(String value, int background, int foreground) {
        Button b = new Button(ctx);
        b.setText(value);
        b.setTextSize(15);
        b.setTextColor(foreground);
        b.setTypeface(Typeface.create("sans", Typeface.BOLD));
        b.setAllCaps(false);
        b.setBackground(rounded(background, 15));
        b.setMinHeight(dp(50));
        b.setPadding(dp(14), dp(10), dp(14), dp(10));
        b.setStateListAnimator(null);
        return b;
    }

    Button gradientButton(String value, int start, int end) {
        Button b = button(value, start, Color.WHITE);
        b.setBackground(gradient(start, end, 15));
        b.setElevation(dp(3));
        return b;
    }

    Button outlineButton(String value) {
        Button b = button(value, surface, ink);
        GradientDrawable d = rounded(surface, 15);
        d.setStroke(dp(1), border);
        b.setBackground(d);
        return b;
    }

    View spacer(int heightDp) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(heightDp)));
        return v;
    }

    void addWithTopMargin(LinearLayout parent, View child, int topDp) {
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(topDp);
        parent.addView(child, params);
    }
}
