package app.latchkey.applock;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/** A 3 by 3 grid of dots to draw a pattern on. */
final class PatternView extends View {
    interface OnDrawn { void drawn(String pattern); }

    private final PatternPath path = new PatternPath();
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final OnDrawn listener;
    private float fingerX, fingerY;
    private boolean drawing;

    PatternView(Context c, OnDrawn l) {
        super(c);
        listener = l;
        line.setColor(c.getColor(R.color.key_yellow));
        line.setStrokeWidth(Ui.dp(c, 6));
        line.setStrokeCap(Paint.Cap.ROUND);
        setContentDescription("Pattern grid, 3 by 3 dots");
    }

    void clear() {
        path.clear();
        drawing = false;
        invalidate();
    }

    private float cell() { return getWidth() / 3f; }
    private float x(int d) { return (d % 3 + .5f) * cell(); }
    private float y(int d) { return (d / 3 + .5f) * cell(); }

    @Override protected void onDraw(Canvas canvas) {
        for (int i = 1; i < path.size(); i++) {
            canvas.drawLine(x(path.at(i - 1)), y(path.at(i - 1)), x(path.at(i)), y(path.at(i)), line);
        }
        if (drawing && path.size() > 0) {
            int last = path.at(path.size() - 1);
            canvas.drawLine(x(last), y(last), fingerX, fingerY, line);
        }
        for (int i = 0; i < 9; i++) {
            boolean on = path.has(i);
            dot.setColor(on ? getContext().getColor(R.color.key_yellow) : 0xFF8A8D96);
            canvas.drawCircle(x(i), y(i), Ui.dp(getContext(), on ? 13 : 8), dot);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled()) return false;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                clear();
                drawing = true;
                touch(e.getX(), e.getY());
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < e.getHistorySize(); i++) touch(e.getHistoricalX(i), e.getHistoricalY(i));
                touch(e.getX(), e.getY());
                break;
            case MotionEvent.ACTION_UP:
                drawing = false;
                if (path.size() > 0) listener.drawn(path.toString());
                break;
            case MotionEvent.ACTION_CANCEL:
                clear();
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private void touch(float px, float py) {
        fingerX = px;
        fingerY = py;
        float reach = cell() * .33f;
        for (int i = 0; i < 9; i++) {
            float dx = px - x(i), dy = py - y(i);
            if (dx * dx + dy * dy < reach * reach && !path.has(i)) {
                path.add(i);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            }
        }
    }
}
