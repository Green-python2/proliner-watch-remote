package io.github.greenpython2.prolinerwatch;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/** Четверть экрана: одна кнопка пульта с заполнением при удержании. */
public class KeyView extends View {
    interface Listener {
        void onPressStart();
        void onAction(HoldTracker.Action action);
    }

    private static final long HOLD_MS = 500;
    /** Кадр пришёл с такой задержкой: поток стоял, отпускание пальца могло ещё не обработаться. */
    private static final long STALL_MS = 100;
    /** Палец сдвинулся дальше: это жест, а не нажатие. */
    private static final float SLIDE_DP = 24;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final float density = getResources().getDisplayMetrics().density;
    private HoldTracker tracker = new HoldTracker(HOLD_MS, false);
    private Listener listener;
    private boolean holdAvailable;
    private boolean eco;
    private boolean fromTouch;
    private float downX, downY;
    private long lastFrame;
    private String label = "";
    private String holdLabel = "";
    private boolean online, enabled = true;
    private boolean leftSide, topSide;
    private StaticLayout labelLayout, holdLayout;

    public KeyView(Context context, AttributeSet attrs) {
        super(context, attrs);
        text.setColor(0xFFFFFFFF);
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setStrokeWidth(4 * density);
        text.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
    }

    void setup(int index, boolean hasHold, Listener listener) {
        leftSide = index % 2 == 0;
        topSide = index < 2;
        tracker = new HoldTracker(HOLD_MS, hasHold);
        this.listener = listener;
        holdAvailable = hasHold;
    }

    /** Экономный вид: чёрный фон, тонкий контур, подпись без долгой функции. */
    void setEco(boolean value) {
        if (eco == value) return;
        eco = value;
        invalidate();
    }

    /** Без доступной долгой команды удержание работает как короткое нажатие при отпускании. */
    void setHoldAvailable(boolean value) {
        holdAvailable = value;
    }

    void show(String label, String holdLabel, boolean online, boolean enabled) {
        if (label.equals(this.label) && holdLabel.equals(this.holdLabel)
                && online == this.online && enabled == this.enabled) return;
        this.label = label;
        this.holdLabel = holdLabel;
        this.online = online;
        this.enabled = enabled;
        layoutText();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        layoutText();
    }

    private void layoutText() {
        int width = (int) (getWidth() * 0.66f);
        if (width <= 0) return;
        labelLayout = fit(label, width, (int) (getHeight() * 0.42f), label.length() <= 2 ? 52 : 24, 12);
        holdLayout = holdLabel.isEmpty() ? null : fit(holdLabel, width, (int) (getHeight() * 0.2f), 14, 10);
    }

    private StaticLayout fit(String s, int width, int height, int maxSp, int minSp) {
        float scale = getResources().getConfiguration().fontScale * density;
        for (int size = maxSp; ; size--) {
            TextPaint p = new TextPaint(text);
            p.setTextSize(size * scale);
            StaticLayout l = StaticLayout.Builder.obtain(s, 0, s.length(), p, width)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setEllipsize(android.text.TextUtils.TruncateAt.END)
                    .setMaxLines(3).build();
            boolean wordsFit = true;
            for (String word : s.split("\\s+")) wordsFit &= p.measureText(word) <= width;
            if (size <= minSp || (l.getHeight() <= height && wordsFit)) return l;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (eco) {
            drawEco(canvas);
            return;
        }
        float gap = 1.5f * density;
        float w = getWidth(), h = getHeight();
        boolean bright = online && enabled;
        // Граница между кнопками
        canvas.drawColor(getContext().getColor(!online ? R.color.key_offline_dark
                : enabled ? R.color.key_dark : R.color.key_disabled_dark));
        float left = leftSide ? 0 : gap, right = leftSide ? w - gap : w;
        float top = topSide ? 0 : gap, bottom = topSide ? h - gap : h;
        fill.setColor(getContext().getColor(!online ? R.color.key_offline
                : enabled ? R.color.key : R.color.key_disabled));
        canvas.drawRect(left, top, right, bottom, fill);
        if (tracker.isPressed()) {
            fill.setColor(0x40FFFFFF);
            canvas.drawRect(left, top, right, bottom, fill);
        }
        float progress = tracker.progress(SystemClock.uptimeMillis());
        if (progress > 0) {
            fill.setColor(getContext().getColor(R.color.key_dark));
            canvas.drawRect(left, bottom - (bottom - top) * progress, right, bottom, fill);
        }
        if (labelLayout == null) return;
        // Ближе к центру экрана: углы срезаны круглым краем
        float cx = w * (leftSide ? 0.57f : 0.43f);
        float cy = h * (topSide ? 0.56f : 0.44f);
        float total = labelLayout.getHeight() + (holdLayout == null ? 0 : holdLayout.getHeight());
        canvas.save();
        canvas.translate(cx - labelLayout.getWidth() / 2f, cy - total / 2f);
        drawText(canvas, labelLayout, bright);
        if (holdLayout != null) {
            canvas.translate(0, labelLayout.getHeight());
            drawText(canvas, holdLayout, bright);
        }
        canvas.restore();
    }

    private void drawEco(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        int color = getContext().getColor(!online ? R.color.key_offline
                : enabled ? R.color.key : R.color.key_disabled_dark);
        canvas.drawColor(0xFF000000);
        fill.setColor(color);
        fill.setStyle(Paint.Style.STROKE);
        fill.setStrokeWidth(1.5f * density);
        float x = leftSide ? w : 0, y = topSide ? h : 0; // центр экрана
        canvas.drawLine(x, 0, x, h, fill);
        canvas.drawLine(0, y, w, y, fill);
        canvas.drawCircle(x, y, Math.min(w, h) - density, fill);
        fill.setStyle(Paint.Style.FILL);
        if (labelLayout == null) return;
        canvas.save();
        canvas.translate(w * (leftSide ? 0.57f : 0.43f) - labelLayout.getWidth() / 2f,
                h * (topSide ? 0.56f : 0.44f) - labelLayout.getHeight() / 2f);
        TextPaint p = labelLayout.getPaint();
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        labelLayout.draw(canvas);
        canvas.restore();
    }

    /** Белый текст с тёмной обводкой: читается на голубом при ярком солнце. */
    private void drawText(Canvas canvas, StaticLayout layout, boolean bright) {
        TextPaint p = layout.getPaint();
        p.setStyle(Paint.Style.STROKE);
        p.setColor(getContext().getColor(R.color.outline));
        layout.draw(canvas);
        p.setStyle(Paint.Style.FILL);
        p.setColor(bright ? 0xFFFFFFFF : 0xFF9AA7B2);
        layout.draw(canvas);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        long now = e.getEventTime(); // время касания, а не его обработки
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                tracker.setHasHold(holdAvailable);
                tracker.down(now);
                downX = e.getX();
                downY = e.getY();
                lastFrame = now;
                if (listener != null) listener.onPressStart();
                if (tracker.isFilling()) postOnAnimation(this::frame);
                break;
            case MotionEvent.ACTION_MOVE:
                if (e.getX() < 0 || e.getY() < 0 || e.getX() > getWidth() || e.getY() > getHeight()
                        || Math.hypot(e.getX() - downX, e.getY() - downY) > SLIDE_DP * density) {
                    tracker.cancel();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (tracker.isPressed()) report(tracker.up(now));
                break;
            case MotionEvent.ACTION_POINTER_DOWN: // второй палец: это уже не нажатие
            case MotionEvent.ACTION_CANCEL:
                tracker.cancel();
                break;
            default:
                return true;
        }
        invalidate();
        return true;
    }

    private void frame() {
        if (!tracker.isFilling()) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastFrame <= STALL_MS) report(tracker.tick(now));
        lastFrame = now;
        invalidate();
        if (tracker.isFilling()) postOnAnimation(this::frame);
    }

    private void report(HoldTracker.Action action) {
        if (action == HoldTracker.Action.NONE) return;
        if (action == HoldTracker.Action.SHORT) {
            fromTouch = true;
            performClick();
            fromTouch = false;
        } else if (listener != null) {
            listener.onAction(action);
        }
    }

    /** Короткое нажатие, в том числе от служб специальных возможностей. */
    @Override
    public boolean performClick() {
        super.performClick();
        if (listener == null) return true;
        if (!fromTouch) listener.onPressStart(); // касания не было
        listener.onAction(HoldTracker.Action.SHORT);
        return true;
    }

    @Override
    protected void onDetachedFromWindow() {
        tracker.cancel();
        super.onDetachedFromWindow();
    }
}
