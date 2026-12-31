package io.github.greenpython2.prolinerwatch;

import android.content.Context;
import android.util.AttributeSet;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.OverScroller;

/**
 * Прокрутка только двумя пальцами. Второй палец забирает касание у кнопок: они получают
 * ACTION_CANCEL и ничего не отправляют, пока не подняты все пальцы. Безель не прокручивает.
 */
public class TwoFingerScroll extends FrameLayout {
    private final OverScroller scroller = new OverScroller(getContext());
    private View firstPage; // занимает ровно весь экран
    private boolean dragging;
    private float lastY;

    public TwoFingerScroll(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    void setFirstPage(View page) {
        firstPage = page;
        requestLayout();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int height = MeasureSpec.getSize(heightSpec);
        if (firstPage != null) firstPage.getLayoutParams().height = height;
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
        for (int i = 0; i < getChildCount(); i++) {
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(getMeasuredWidth(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        }
    }

    private int maxScroll() {
        return getChildCount() == 0 ? 0 : Math.max(0, getChildAt(0).getHeight() - getHeight());
    }

    boolean isAtTop() {
        return getScrollY() < getHeight() / 2;
    }

    void scrollToTop() {
        settle(0);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) dragging = false;
        if (e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN) startDrag(e);
        return dragging;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_POINTER_DOWN:
                startDrag(e);
                break;
            case MotionEvent.ACTION_MOVE:
                if (dragging && e.getPointerCount() >= 2) {
                    float y = averageY(e, -1);
                    int target = Math.round(getScrollY() + lastY - y);
                    scrollTo(0, Math.max(0, Math.min(maxScroll(), target)));
                    lastY = y;
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                lastY = averageY(e, e.getActionIndex());
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) snap();
                dragging = false;
                break;
            default:
                break;
        }
        return true;
    }

    private void startDrag(MotionEvent e) {
        scroller.forceFinished(true);
        dragging = true;
        lastY = averageY(e, -1);
    }

    private static float averageY(MotionEvent e, int skip) {
        float sum = 0;
        int count = 0;
        for (int i = 0; i < e.getPointerCount(); i++) {
            if (i == skip) continue;
            sum += e.getY(i);
            count++;
        }
        return count == 0 ? 0 : sum / count;
    }

    /** Не останавливаться между кнопками и экраном подключения. */
    private void snap() {
        int page = getHeight();
        if (firstPage == null || getScrollY() >= page) return;
        settle(getScrollY() > page / 2 ? Math.min(page, maxScroll()) : 0);
    }

    private void settle(int y) {
        scroller.forceFinished(true);
        scroller.startScroll(0, getScrollY(), 0, y - getScrollY(), 200);
        postInvalidateOnAnimation();
    }

    @Override
    public void computeScroll() {
        if (!scroller.computeScrollOffset()) return;
        scrollTo(0, scroller.getCurrY());
        postInvalidateOnAnimation();
    }

    /** Фокус или специальные возможности не должны сдвигать экран. */
    @Override
    public boolean requestChildRectangleOnScreen(View child, android.graphics.Rect r, boolean immediate) {
        return false;
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        return e.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER) || super.dispatchGenericMotionEvent(e);
    }
}
