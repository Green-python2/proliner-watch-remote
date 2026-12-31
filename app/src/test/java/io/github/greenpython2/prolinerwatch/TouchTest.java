package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowChoreographer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Настоящие события касания через настоящие View: экран 400x400, под кнопками ещё 800. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TouchTest {
    private final List<String> sent = new ArrayList<>();
    private TwoFingerScroll root;

    @Before public void setUp() {
        // Кадр длится 16 мс, иначе цикл анимации не продвигает время
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        // Кадры анимации идут только в присоединённом к окну View
        Activity c = Robolectric.buildActivity(Activity.class).setup().get();
        root = new TwoFingerScroll(c, null);
        LinearLayout column = new LinearLayout(c);
        column.setOrientation(LinearLayout.VERTICAL);
        FrameLayout page = new FrameLayout(c);
        for (int i = 0; i < 4; i++) {
            int key = i;
            KeyView k = new KeyView(c, null);
            k.setup(i, i != 1, new KeyView.Listener() {
                @Override public void onPressStart() {}
                @Override public void onAction(HoldTracker.Action a) {
                    sent.add((key + 1) + " " + a);
                }
            });
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(200, 200);
            p.leftMargin = i % 2 * 200;
            p.topMargin = i / 2 * 200;
            page.addView(k, p);
        }
        column.addView(page, new LinearLayout.LayoutParams(-1, 100));
        column.addView(new View(c), new LinearLayout.LayoutParams(-1, 800));
        root.addView(column);
        root.setFirstPage(page);
        c.setContentView(root, new ViewGroup.LayoutParams(400, 400));
        pass(50);
        root.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 400, 400);
    }

    private void touch(int action, float... xy) {
        int n = xy.length / 2;
        MotionEvent.PointerProperties[] ids = new MotionEvent.PointerProperties[n];
        MotionEvent.PointerCoords[] at = new MotionEvent.PointerCoords[n];
        for (int i = 0; i < n; i++) {
            ids[i] = new MotionEvent.PointerProperties();
            ids[i].id = i;
            at[i] = new MotionEvent.PointerCoords();
            at[i].x = xy[2 * i];
            at[i].y = xy[2 * i + 1];
        }
        long now = SystemClock.uptimeMillis();
        MotionEvent e = MotionEvent.obtain(now, now, action, n, ids, at, 0, 0, 1, 1, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        root.dispatchTouchEvent(e);
        e.recycle();
    }

    private static final int SECOND_DOWN = MotionEvent.ACTION_POINTER_DOWN | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
    private static final int SECOND_UP = MotionEvent.ACTION_POINTER_UP | 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;

    /** Короткие промежутки идут кадрами по 16 мс: один большой скачок часов выглядел бы как зависание. */
    private static void pass(long ms) {
        long step = ms <= 2000 ? 16 : ms;
        for (long left = ms; left > 0; left -= step) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(step, left)));
        }
    }

    @Test public void eachQuarterSendsItsShortPressOnRelease() {
        float[][] points = {{100, 100}, {300, 100}, {100, 300}, {300, 300}};
        for (float[] p : points) {
            int before = sent.size();
            touch(MotionEvent.ACTION_DOWN, p);
            pass(100);
            assertEquals(before, sent.size());
            touch(MotionEvent.ACTION_UP, p);
        }
        assertEquals(Arrays.asList("1 SHORT", "2 SHORT", "3 SHORT", "4 SHORT"), sent);
    }

    @Test public void holdSendsOnceWithoutShort() {
        touch(MotionEvent.ACTION_DOWN, 300, 300);
        pass(400);
        assertEquals(Collections.emptyList(), sent);
        pass(200); // порог 500 мс: команда уходит, пока палец ещё на кнопке
        assertEquals(Collections.singletonList("4 HOLD"), sent);
        pass(2000);
        touch(MotionEvent.ACTION_UP, 300, 300);
        assertEquals(Collections.singletonList("4 HOLD"), sent);
    }

    @Test public void keyTwoHeldIsShortOnRelease() {
        touch(MotionEvent.ACTION_DOWN, 300, 100);
        pass(2000);
        assertEquals(Collections.emptyList(), sent);
        touch(MotionEvent.ACTION_UP, 300, 100);
        assertEquals(Collections.singletonList("2 SHORT"), sent);
    }

    @Test public void twoFingersInDifferentQuartersSendNothing() {
        touch(MotionEvent.ACTION_DOWN, 100, 100);
        pass(300);
        touch(SECOND_DOWN, 100, 100, 300, 300);
        pass(2000);
        touch(SECOND_UP, 100, 100, 300, 300);
        pass(2000);
        touch(MotionEvent.ACTION_UP, 100, 100);
        assertEquals(Collections.emptyList(), sent);
    }

    @Test public void twoFingersInOneQuarterSendNothing() {
        touch(MotionEvent.ACTION_DOWN, 250, 250);
        touch(SECOND_DOWN, 250, 250, 350, 350);
        pass(2000);
        touch(SECOND_UP, 250, 250, 350, 350);
        touch(MotionEvent.ACTION_UP, 250, 250);
        assertEquals(Collections.emptyList(), sent);
    }

    @Test public void twoFingerDragOpensConnectionAndSendsNothing() {
        touch(MotionEvent.ACTION_DOWN, 100, 350);
        touch(SECOND_DOWN, 100, 350, 300, 350);
        touch(MotionEvent.ACTION_MOVE, 100, 100, 300, 100);
        assertEquals(250, root.getScrollY());
        touch(SECOND_UP, 100, 100, 300, 100);
        touch(MotionEvent.ACTION_UP, 100, 100);
        assertEquals(Collections.emptyList(), sent);
        // и обратно
        root.scrollTo(0, 400);
        touch(MotionEvent.ACTION_DOWN, 100, 50);
        touch(SECOND_DOWN, 100, 50, 300, 50);
        touch(MotionEvent.ACTION_MOVE, 100, 350, 300, 350);
        assertTrue(root.isAtTop());
    }

    @Test public void oneFingerNeverScrolls() {
        touch(MotionEvent.ACTION_DOWN, 100, 350);
        touch(MotionEvent.ACTION_MOVE, 100, 210);
        touch(MotionEvent.ACTION_MOVE, 100, 20);
        touch(MotionEvent.ACTION_UP, 100, 20);
        assertEquals(0, root.getScrollY());
        assertEquals("палец ушёл с кнопки", Collections.emptyList(), sent);
        root.scrollTo(0, 400);
        touch(MotionEvent.ACTION_DOWN, 100, 350);
        touch(MotionEvent.ACTION_MOVE, 100, 50);
        touch(MotionEvent.ACTION_UP, 100, 50);
        assertEquals(400, root.getScrollY());
    }
}
