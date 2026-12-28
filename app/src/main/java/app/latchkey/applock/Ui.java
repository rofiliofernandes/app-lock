package app.latchkey.applock;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Small helpers for building views in code. */
final class Ui {
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    static TextView text(Context c, String s, float sp, int colorRes, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(c.getColor(colorRes));
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT); // follows the phone's chosen font
        return t;
    }

    static Drawable tile(Context c, int colorRes, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(c.getColor(colorRes));
        g.setCornerRadius(dp(c, radiusDp));
        return g;
    }

    static Drawable pressable(Context c, int colorRes, float radiusDp) {
        return new RippleDrawable(ColorStateList.valueOf(0x40808080), tile(c, colorRes, radiusDp), null);
    }

    /** Highlighted action button. */
    static TextView button(Context c, String s, View.OnClickListener l) {
        TextView t = text(c, s, 15, R.color.ink, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(c, 48));
        t.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        t.setBackground(pressable(c, R.color.highlight, 24));
        t.setOnClickListener(l);
        return t;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    /** A switch that only shows state; its row handles the tap. */
    static Switch indicator(Context c) {
        Switch s = new Switch(c);
        s.setClickable(false);
        s.setFocusable(false);
        s.setTrackResource(R.drawable.switch_track);
        s.setThumbResource(R.drawable.switch_thumb);
        s.setSwitchMinWidth(dp(c, 46));
        s.setBackground(null);
        return s;
    }

    /** Title and detail, stacked, taking the spare width of a row. */
    static LinearLayout labels(Context c, String title, String detail) {
        LinearLayout l = column(c);
        l.addView(text(c, title, 16, R.color.text, true));
        TextView d = text(c, detail, 14, R.color.text_dim, false);
        d.setPadding(0, dp(c, 2), 0, 0);
        l.addView(d);
        l.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        return l;
    }

    static LinearLayout.LayoutParams below(Context c, int width, int height, float topDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, height);
        p.topMargin = dp(c, topDp);
        return p;
    }
}
