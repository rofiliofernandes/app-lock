package app.latchkey.applock;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The dark full-screen lock page: waits for a fingerprint, or takes a PIN, password or pattern. */
final class LockPad extends ScrollView {
    private static final int MIN = 4, MAX_PIN = 8, MAX_PASSWORD = 32;

    interface OnSecret { void entered(String secret); }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ImageView icon;
    private final TextView title, message, link;
    private final LinearLayout pinArea, dots, passwordArea;
    private final EditText password;
    private final PatternView pattern;
    private final StringBuilder pin = new StringBuilder();
    private Kind kind = Kind.PIN;
    private OnSecret onSecret;
    private boolean busy;

    LockPad(Context c) {
        super(c);
        setBackgroundColor(c.getColor(R.color.ink));
        setFillViewport(true);
        LinearLayout col = Ui.column(c);
        col.setGravity(Gravity.CENTER);
        col.setFocusableInTouchMode(true);
        int pad = Ui.dp(c, 24);
        col.setPadding(pad, pad, pad, pad);

        icon = new ImageView(c);
        col.addView(icon, new LinearLayout.LayoutParams(Ui.dp(c, 64), Ui.dp(c, 64)));
        title = Ui.text(c, "", 22, android.R.color.white, true);
        title.setGravity(Gravity.CENTER);
        col.addView(title, Ui.below(c, Ui.WRAP, Ui.WRAP, 16));
        message = Ui.text(c, "", 15, android.R.color.white, false);
        message.setAlpha(.75f);
        message.setGravity(Gravity.CENTER);
        message.setMinLines(2);
        message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        col.addView(message, Ui.below(c, Ui.WRAP, Ui.WRAP, 6));

        pinArea = Ui.column(c);
        pinArea.setGravity(Gravity.CENTER_HORIZONTAL);
        dots = Ui.row(c);
        dots.setGravity(Gravity.CENTER);
        for (int i = 0; i < MAX_PIN; i++) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(c, 12), Ui.dp(c, 12));
            p.setMargins(Ui.dp(c, 5), 0, Ui.dp(c, 5), 0);
            dots.addView(new View(c), p);
        }
        pinArea.addView(dots, Ui.below(c, Ui.WRAP, Ui.dp(c, 16), 0));
        LinearLayout keys = Ui.column(c);
        String[][] rows = {{"1", "2", "3"}, {"4", "5", "6"}, {"7", "8", "9"}, {"\u232B", "0", "\u2713"}};
        for (String[] r : rows) {
            LinearLayout row = Ui.row(c);
            for (String k : r) {
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Ui.dp(c, 70), Ui.dp(c, 70));
                p.setMargins(Ui.dp(c, 12), Ui.dp(c, 4), Ui.dp(c, 12), Ui.dp(c, 4));
                row.addView(key(k), p);
            }
            keys.addView(row);
        }
        pinArea.addView(keys, Ui.below(c, Ui.WRAP, Ui.WRAP, 20));
        col.addView(pinArea, Ui.below(c, Ui.WRAP, Ui.WRAP, 8));

        passwordArea = Ui.column(c);
        password = new EditText(c);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI
                | EditorInfo.IME_FLAG_NO_FULLSCREEN | 0x1000000); // IME_FLAG_NO_PERSONALIZED_LEARNING
        setImportantForAutofill(8); // NO_EXCLUDE_DESCENDANTS: never offer to save the password
        password.setFilters(new InputFilter[] {new InputFilter.LengthFilter(MAX_PASSWORD)});
        password.setTextColor(c.getColor(android.R.color.white));
        password.setTextSize(18);
        password.setContentDescription("Password");
        password.setPadding(Ui.dp(c, 16), 0, Ui.dp(c, 16), 0);
        password.setBackground(Ui.tile(c, R.color.ink_raised, 26));
        password.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                if (e == null || e.getAction() == KeyEvent.ACTION_DOWN) submit(password.getText().toString());
                return true;
            }
        });
        passwordArea.addView(password, new LinearLayout.LayoutParams(Ui.dp(c, 280), Ui.dp(c, 52)));
        passwordArea.addView(Ui.button(c, "Enter", new OnClickListener() {
            @Override public void onClick(View v) { submit(password.getText().toString()); }
        }), Ui.below(c, Ui.dp(c, 280), Ui.dp(c, 52), 12));
        col.addView(passwordArea, Ui.below(c, Ui.WRAP, Ui.WRAP, 8));

        pattern = new PatternView(c, new PatternView.OnDrawn() {
            @Override public void drawn(String p) { submit(p); }
        });
        col.addView(pattern, Ui.below(c, Ui.dp(c, 288), Ui.dp(c, 288), 8));

        link = Ui.text(c, "Use fingerprint", 16, R.color.highlight, true);
        link.setGravity(Gravity.CENTER);
        link.setMinHeight(Ui.dp(c, 48));
        link.setPadding(pad, 0, pad, 0);
        col.addView(link, Ui.below(c, Ui.WRAP, Ui.WRAP, 8));
        addView(col, new LayoutParams(Ui.MATCH, Ui.WRAP));
        onFingerprint(null);
        clear();
    }

    /** Nothing to type: the fingerprint prompt is in charge. */
    void waitForFingerprint(Drawable image, String heading, String note) {
        head(image, heading, note);
        onSecret = null;
        area(null);
    }

    void show(Kind k, Drawable image, String heading, String note, OnSecret listener) {
        head(image, heading, note);
        kind = k;
        onSecret = listener;
        area(k);
        setBusy(false);
    }

    private void head(Drawable image, String heading, String note) {
        main.removeCallbacksAndMessages(null);
        if (image == null) {
            icon.setImageResource(R.drawable.ic_keyhole);
            icon.setColorFilter(getContext().getColor(R.color.highlight));
        } else {
            icon.clearColorFilter();
            icon.setImageDrawable(image);
        }
        title.setText(heading);
        message.setText(note);
        clear();
    }

    void say(String note) { message.setText(note); }

    private void area(Kind k) {
        pinArea.setVisibility(k == Kind.PIN ? VISIBLE : GONE);
        passwordArea.setVisibility(k == Kind.PASSWORD ? VISIBLE : GONE);
        pattern.setVisibility(k == Kind.PATTERN ? VISIBLE : GONE);
        final InputMethodManager im = getContext().getSystemService(InputMethodManager.class);
        if (k == Kind.PASSWORD) {
            password.requestFocus();
            password.postDelayed(new Runnable() {
                @Override public void run() { if (password.isShown()) im.showSoftInput(password, 0); }
            }, 200);
        } else {
            password.clearFocus();
            im.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    void onFingerprint(final Runnable action) {
        link.setVisibility(action == null ? INVISIBLE : VISIBLE);
        link.setOnClickListener(action == null ? null : new OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
    }

    /** Asks for the saved secret, enforcing wait times, and runs success once it is right. */
    void verify(Drawable image, String heading, final String note, final Prefs prefs, final Runnable success) {
        show(prefs.kind(), image, heading, note, new OnSecret() {
            @Override public void entered(final String secret) {
                if (prefs.waitMs() > 0) { // wrong tries on another lock screen count here too
                    clear();
                    countDown(prefs, note);
                    return;
                }
                setBusy(true);
                new Thread() {
                    @Override public void run() {
                        final boolean ok = PinHash.matches(secret, prefs.pinHash());
                        if (ok) prefs.clearFailures(); else prefs.recordFailure();
                        main.post(new Runnable() {
                            @Override public void run() {
                                clear();
                                setBusy(false);
                                if (ok) {
                                    success.run();
                                } else {
                                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                                    message.setText("Wrong " + kind.word + ". Try again.");
                                    countDown(prefs, note);
                                }
                            }
                        });
                    }
                }.start();
            }
        });
        countDown(prefs, note);
    }

    private void countDown(final Prefs prefs, final String note) {
        main.removeCallbacksAndMessages(null);
        long wait = prefs.waitMs();
        if (wait <= 0) return;
        setBusy(true);
        long s = (wait + 999) / 1000;
        message.setText("Too many wrong tries.\nTry again in " + (s < 60 ? s + " s" : s / 60 + " min " + s % 60 + " s"));
        main.postDelayed(new Runnable() {
            @Override public void run() {
                if (prefs.waitMs() > 0) {
                    countDown(prefs, note);
                } else {
                    setBusy(false);
                    message.setText(note);
                }
            }
        }, 500);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        main.removeCallbacksAndMessages(null);
    }

    private View key(final String k) {
        Context c = getContext();
        boolean ok = k.equals("\u2713"), del = k.equals("\u232B");
        TextView t = Ui.text(c, k, 24, ok ? R.color.ink : android.R.color.white, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.pressable(c, ok ? R.color.highlight : R.color.ink_raised, 35));
        if (ok) t.setContentDescription("Enter");
        if (del) t.setContentDescription("Delete");
        t.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                if (busy) return;
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                press(k);
            }
        });
        return t;
    }

    private void press(String k) {
        if (k.equals("\u232B")) {
            if (pin.length() > 0) pin.setLength(pin.length() - 1);
        } else if (k.equals("\u2713")) {
            submit(pin.toString());
            return;
        } else if (pin.length() < MAX_PIN) {
            pin.append(k);
        }
        drawDots();
    }

    private void submit(String secret) {
        if (busy || onSecret == null) return;
        if (secret.length() < MIN) {
            message.setText(kind.rule);
            pattern.clear();
            return;
        }
        onSecret.entered(secret);
    }

    private void clear() {
        pin.setLength(0);
        password.setText("");
        pattern.clear();
        drawDots();
    }

    private void setBusy(boolean b) {
        busy = b;
        pattern.setEnabled(!b);
        float a = b ? .4f : 1f;
        pinArea.setAlpha(a);
        passwordArea.setAlpha(a);
        pattern.setAlpha(a);
    }

    private void drawDots() {
        for (int i = 0; i < MAX_PIN; i++) {
            View d = dots.getChildAt(i);
            boolean on = i < pin.length();
            d.setBackground(Ui.tile(getContext(), on ? R.color.highlight : R.color.ink_raised, 6));
            d.setVisibility(on || i < MIN ? VISIBLE : GONE);
        }
        dots.setContentDescription(pin.length() + " digits entered");
    }
}
