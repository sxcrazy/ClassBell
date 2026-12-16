package cn.xiaomeng.bell;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

abstract class Screen extends Activity {
    static final int PAPER = 0xfff3f6f2, INK = 0xff163732, PINE = 0xff114a43, FOREST = 0xff096d5c,
            MINT = 0xffd7eee4, LIGHT = 0xffc7ede0, GOLD = 0xffffda94, WHITE = 0xffffffff,
            SUB = 0xff566e69, FAINT = 0xffe6eee9, WARM = 0xfffff0d4, BROWN = 0xff854c0e;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("M月d日  E", Locale.CHINA);
    int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }

    GradientDrawable rounded(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(radius));
        bg.setColor(color);
        return bg;
    }

    <T extends View> T tap(T v, int color, int radius, Runnable action) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2600a082),
                rounded(color, radius), rounded(WHITE, radius)));
        v.setOnClickListener(ignored -> action.run());
        v.setFocusable(true);
        return v;
    }

    TextView label(String title, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    TextView button(String title, int bg, int fg, Runnable action) {
        TextView t = tap(label(title, 14, fg, true), bg, 15, action);
        t.setPadding(dp(12),dp(8),dp(12),dp(8));
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(44));
        t.setMinWidth(dp(44));
        return t;
    }

    LinearLayout box(boolean horizontal) {
        LinearLayout parent = new LinearLayout(this);
        parent.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (horizontal) parent.setGravity(Gravity.CENTER_VERTICAL);
        return parent;
    }

    <T extends View> T add(LinearLayout parent, T child, int marginTop) {
        int width = parent.getOrientation() == LinearLayout.VERTICAL ? MATCH : WRAP;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, WRAP);
        p.topMargin = dp(marginTop);
        parent.addView(child,p);
        return child;
    }

    <T extends View> T flex(LinearLayout parent, T child) {
        parent.addView(child, new LinearLayout.LayoutParams(0, WRAP, 1));
        return child;
    }

    LinearLayout pad(LinearLayout v, int x, int y) {
        v.setPadding(dp(x),dp(y),dp(x),dp(y));
        return v;
    }

    AlertDialog.Builder panel(String title, LinearLayout body) {
        ScrollView scroll = new ScrollView(this);
        scroll.addView(pad(body,22,12));
        return new AlertDialog.Builder(this).setTitle(title).setView(scroll);
    }

    void toast(String text) { Toast.makeText(this,text,Toast.LENGTH_SHORT).show(); }

    static String dayName(LocalDate d) {
        LocalDate today = LocalDate.now(Schedule.ZONE);
        String p = d.equals(today) ? "今天  " : d.equals(today.plusDays(1)) ? "明天  " : "";
        return p + d.format(DAY);
    }
}
