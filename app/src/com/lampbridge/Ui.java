package com.lampbridge;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Colours and building blocks shared by the two screens. */
final class Ui {
    static final int BACKGROUND = 0xff0f1218, CARD = 0xff1a1f2b, RAISED = 0xff262d3c,
            ACCENT = 0xffffb454, TEXT = 0xffeef0f4, MUTED = 0xff8e98ad, ON_ACCENT = 0xff1c1305,
            GOOD = 0xff5bd58b;

    private final Activity activity;

    Ui(Activity activity) {
        this.activity = activity;
    }

    int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    /** Sets up a scrolling page and returns the column to fill. */
    LinearLayout page() {
        activity.getWindow().setStatusBarColor(BACKGROUND);
        activity.getWindow().setNavigationBarColor(BACKGROUND);
        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(16), dp(20), dp(28));
        ScrollView scroll = new ScrollView(activity);
        scroll.setBackgroundColor(BACKGROUND);
        scroll.addView(column);
        activity.setContentView(scroll);
        return column;
    }

    TextView text(String content, float size, int color) {
        TextView view = new TextView(activity);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    TextView heading(String content, float size) {
        TextView view = text(content, size, TEXT);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    GradientDrawable rounded(int color, float radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    /** A rounded background that ripples when touched. */
    RippleDrawable pressable(int color, float radius) {
        return new RippleDrawable(ColorStateList.valueOf(0x40ffffff), rounded(color, radius), null);
    }

    TextView button(String label, boolean primary, View.OnClickListener action) {
        TextView view = heading(label, 15);
        view.setGravity(Gravity.CENTER);
        view.setTextColor(primary ? ON_ACCENT : TEXT);
        view.setBackground(pressable(primary ? ACCENT : RAISED, 16));
        view.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);
            action.onClick(v);
        });
        view.setFocusable(true);
        view.setMinHeight(dp(50));
        view.setPadding(dp(8), dp(12), dp(8), dp(12));
        return view;
    }

    LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(rounded(CARD, 22));
        parent.addView(card, margins(ViewGroup.LayoutParams.WRAP_CONTENT, 14));
        return card;
    }

    LinearLayout.LayoutParams margins(int height, int top) {
        LinearLayout.LayoutParams params =
                new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height);
        params.topMargin = dp(top);
        return params;
    }
}
