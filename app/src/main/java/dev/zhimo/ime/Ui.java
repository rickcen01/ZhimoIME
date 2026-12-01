package dev.zhimo.ime;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.WindowInsets;
import android.widget.*;

final class Ui {
    static final int BG = Color.rgb(244, 246, 242), INK = Color.rgb(27, 47, 42);
    static final int MUTED = Color.rgb(104, 122, 112), GREEN = Color.rgb(22, 107, 90);
    static final int PALE = Color.rgb(228, 239, 221), LINE = Color.rgb(221, 228, 219);
    static int color(Context context, int value) {
        if (!dark(context)) return value;
        if (value == BG) return 0xff141d19;
        if (value == INK) return 0xffe6eee9;
        if (value == MUTED) return 0xffafbeb6;
        if (value == GREEN) return 0xffa3d3ab;
        if (value == PALE) return 0xff2a4035;
        if (value == LINE) return 0xff3c4d43;
        return value;
    }
    static int dp(Context c, float n) { return Math.round(c.getResources().getDisplayMetrics().density * n); }
    static GradientDrawable shape(int color, float radius, Context context) {
        GradientDrawable drawable = new GradientDrawable(); drawable.setColor(color);
        drawable.setCornerRadius(dp(context, radius)); return drawable;
    }
    static TextView text(Context c, String label, int size, int color, boolean bold) {
        TextView view = new TextView(c); view.setText(label); view.setTextSize(size); view.setTextColor(color(c, color));
        view.setFontFeatureSettings("kern"); view.setLineSpacing(dp(c, 3), 1f);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }
    static Button button(Context c, String label, boolean primary) {
        Button view = new Button(c); view.setText(label); view.setAllCaps(false); view.setTextSize(15);
        view.setTextColor(primary ? Color.WHITE : color(c, GREEN)); view.setMinHeight(dp(c, 48));
        view.setPadding(dp(c, 12), dp(c, 5), dp(c, 12), dp(c, 5));
        view.setBackground(shape(primary ? GREEN : color(c, PALE), 14, c)); return view;
    }
    static LinearLayout column(Context c) {
        LinearLayout layout = new LinearLayout(c); layout.setOrientation(LinearLayout.VERTICAL); return layout;
    }
    static void gap(LinearLayout layout, int dp) {
        View view = new View(layout.getContext()); layout.addView(view, new LinearLayout.LayoutParams(1, dp(layout.getContext(), dp)));
    }
    static LinearLayout card(LinearLayout parent) {
        Context c = parent.getContext(); LinearLayout card = column(c);
        card.setPadding(dp(c, 20), dp(c, 20), dp(c, 20), dp(c, 20));
        card.setBackground(shape(dark(c) ? 0xff202c25 : Color.WHITE, 18, c));
        parent.addView(card, new LinearLayout.LayoutParams(-1, -2)); return card;
    }
    static LinearLayout page(Activity activity) {
        if (android.os.Build.VERSION.SDK_INT >= 30) activity.getWindow().setDecorFitsSystemWindows(false);
        ScrollView scroll = new ScrollView(activity); scroll.setFillViewport(true); scroll.setBackgroundColor(color(activity, BG));
        LinearLayout body = column(activity);
        body.setPadding(dp(activity, 22), dp(activity, 24), dp(activity, 22), dp(activity, 28));
        FrameLayout viewport = new FrameLayout(activity); viewport.setBackgroundColor(color(activity, BG));
        scroll.addView(body); viewport.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        activity.setContentView(viewport);
        viewport.setOnApplyWindowInsetsListener((view, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                // Android 15 enforces edge-to-edge: adjustResize alone no longer
                // keeps the focused editor above the IME in this scroll container.
                // Inset the parent so ScrollView's viewport actually becomes smaller;
                // padding ScrollView itself leaves its focus-scroll height unchanged.
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
                if (insets.isVisible(WindowInsets.Type.ime())) scroll.post(() -> {
                    View focused = activity.getCurrentFocus();
                    if (focused instanceof EditText) focused.requestRectangleOnScreen(
                            new android.graphics.Rect(0, 0, focused.getWidth(), focused.getHeight()), true);
                });
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        viewport.requestApplyInsets(); return body;
    }
    static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }
}
