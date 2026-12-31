package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.WindowManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowBluetoothServerSocket;
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowSystemClock;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;

/** Настоящая MainActivity с подставным соединением. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "ru-w234dp-h234dp-round-watch-340dpi", shadows = EcoTest.ClosableServerSocket.class)
public class EcoTest {
    /** Как в Android: close() прерывает ожидающий accept(). В Robolectric этого нет. */
    @Implements(BluetoothServerSocket.class)
    public static class ClosableServerSocket extends ShadowBluetoothServerSocket {
        private final CountDownLatch closed = new CountDownLatch(1);

        @Implementation
        @Override protected BluetoothSocket accept(int timeout) throws IOException {
            try {
                closed.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("closed");
        }

        @Implementation
        @Override protected void close() {
            closed.countDown();
        }
    }

    private final List<String> sent = new ArrayList<>();
    private final RemoteServer.Link link = data -> {
        sent.add(new String(data, StandardCharsets.UTF_8));
        return true;
    };
    private Application app;
    private ActivityController<MainActivity> controller;
    private MainActivity a;

    @Before public void setUp() {
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        app = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN);
        Shadows.shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private void launch(boolean known) {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("prolinerKnown", known).commit();
        open();
    }

    private void open() {
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        a = controller.get();
        pass(100);
    }

    private void launchConnected() {
        launch(true);
        a.onConnected(link);
        pass(100);
    }

    /** Короткие промежутки идут кадрами по 16 мс: один большой скачок часов выглядел бы как зависание. */
    private static void pass(long ms) {
        long step = ms <= 2000 ? 16 : ms;
        for (long left = ms; left > 0; left -= step) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Math.min(step, left)));
        }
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
        a.dispatchTouchEvent(e);
        e.recycle();
    }

    private boolean keepsScreen() {
        return (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
    }

    @Test public void ecoAfterTenSecondsKeepsScreenOn() {
        launchConnected();
        pass(9_000);
        assertFalse(a.isEco());
        pass(1_500);
        assertTrue(a.isEco());
        assertEquals(MainActivity.ECO_BRIGHTNESS, a.getWindow().getAttributes().screenBrightness, 0);
        pass(600_000);
        assertTrue(keepsScreen());
    }

    @Test public void firstTouchInEcoSendsExactlyOneShortCommand() {
        launchConnected();
        pass(11_000);
        assertTrue(a.isEco());
        touch(MotionEvent.ACTION_DOWN, 400, 400);
        assertFalse(a.isEco());
        assertEquals(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE,
                a.getWindow().getAttributes().screenBrightness, 0);
        pass(100);
        touch(MotionEvent.ACTION_UP, 400, 400);
        pass(20_000);
        assertEquals(Collections.singletonList("5 \0"), sent);
        assertTrue(a.isEco());
    }

    @Test public void holdFromEcoSendsExactlyOneHoldCommand() {
        launchConnected();
        pass(11_000);
        touch(MotionEvent.ACTION_DOWN, 400, 400);
        pass(600);
        assertEquals(Collections.singletonList("6 \0"), sent);
        pass(15_000);
        assertFalse("палец на экране: вид не гаснет", a.isEco());
        touch(MotionEvent.ACTION_UP, 400, 400);
        pass(1000);
        assertEquals(Collections.singletonList("6 \0"), sent);
    }

    @Test public void twoFingersFromEcoScrollAndSendNothing() {
        launchConnected();
        pass(11_000);
        int second = 1 << MotionEvent.ACTION_POINTER_INDEX_SHIFT;
        touch(MotionEvent.ACTION_DOWN, 100, 450);
        touch(MotionEvent.ACTION_POINTER_DOWN | second, 100, 450, 400, 450);
        touch(MotionEvent.ACTION_MOVE, 100, 100, 400, 100);
        touch(MotionEvent.ACTION_POINTER_UP | second, 100, 100, 400, 100);
        touch(MotionEvent.ACTION_UP, 100, 100);
        pass(1000);
        assertEquals(Collections.emptyList(), sent);
        assertFalse(((TwoFingerScroll) a.findViewById(R.id.pages)).isAtTop());
    }

    @Test public void withoutLinkScreenIsReleasedAfterTwoMinutes() {
        launch(true);
        pass(100_000);
        assertTrue(keepsScreen());
        pass(21_000);
        assertFalse(keepsScreen());
        a.onConnected(link);
        pass(100);
        assertTrue(keepsScreen());
        pass(300_000);
        assertTrue(keepsScreen());
        a.onDisconnected(link);
        pass(121_000);
        assertFalse(keepsScreen());
    }

    @Test public void nothingIsScheduledInEco() {
        launchConnected();
        pass(11_000);
        assertTrue(a.isEco());
        assertEquals("нет ни таймеров, ни кадров", Duration.ZERO,
                Shadows.shadowOf(Looper.getMainLooper()).getNextScheduledTaskTime());
    }

    @Test public void visibilityIsAskedOnlyForFirstProliner() {
        launch(false);
        Intent asked = Shadows.shadowOf(a).getNextStartedActivity();
        assertNotNull(asked);
        assertEquals(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE, asked.getAction());
        a.onConnected(link);
        pass(100);
        controller.pause().stop().destroy();
        open();
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        a.findViewById(R.id.visible).performClick();
        assertEquals(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE,
                Shadows.shadowOf(a).getNextStartedActivity().getAction());
    }

    @Test public void detailedLogIsOffByDefaultAndWritesInBatches() {
        launchConnected();
        File file = new File(app.getFilesDir(), "log.txt");
        DiagLog log = new DiagLog(app, app.getSharedPreferences("app", Context.MODE_PRIVATE));
        log.detail("TX ", new byte[]{'5', ' ', 0}, 3);
        log.flush();
        assertEquals("", log.text());
        assertFalse(file.exists());
        log.setDetailed(true);
        log.detail("TX ", new byte[]{'5', ' ', 0}, 3);
        assertFalse(file.exists());
        log.flush();
        assertTrue(file.length() > 0);
    }

    @Test public void exitStopsServerThreads() throws InterruptedException {
        Set<Thread> before = serverThreads();
        launch(true);
        Set<Thread> mine = serverThreads();
        mine.removeAll(before);
        assertEquals("одно ожидание", 1, mine.size());
        controller.pause().stop().destroy();
        controller = null;
        for (Thread t : mine) {
            t.join(5000);
            assertFalse(t.isAlive());
        }
    }

    @Test public void leavingWithoutLinkStopsWaitingAndReturnResumesIt() throws InterruptedException {
        Set<Thread> before = serverThreads();
        launch(true);
        Set<Thread> mine = serverThreads();
        mine.removeAll(before);
        controller.pause().stop(); // экран включён: ушли на циферблат
        for (Thread t : mine) {
            t.join(5000);
            assertFalse(t.isAlive());
        }
        controller.start().resume();
        Set<Thread> again = serverThreads();
        again.removeAll(before);
        assertEquals(1, again.stream().filter(Thread::isAlive).count());
    }

    @Test public void linkSurvivesScreenOff() {
        launchConnected();
        controller.pause().stop();
        controller.start().resume();
        pass(100);
        touch(MotionEvent.ACTION_DOWN, 400, 400);
        touch(MotionEvent.ACTION_UP, 400, 400);
        assertEquals(Collections.singletonList("5 \0"), sent);
    }

    /** Событие с собственным временем: обработано позже, чем случилось. */
    private void touchAt(int action, long down, long when) {
        MotionEvent e = MotionEvent.obtain(down, when, action, 400, 400, 0);
        a.dispatchTouchEvent(e);
        e.recycle();
    }

    private void document(String xml) {
        a.onDocument(link, XmlStream.parse(xml.getBytes(StandardCharsets.UTF_8)));
        pass(20);
    }

    @Test public void quickTapDuringStallStaysShort() {
        launchConnected();
        long down = SystemClock.uptimeMillis();
        touchAt(MotionEvent.ACTION_DOWN, down, down);
        ShadowSystemClock.advanceBy(Duration.ofMillis(600)); // главный поток стоит
        touchAt(MotionEvent.ACTION_UP, down, down + 100);
        pass(1000);
        assertEquals(Collections.singletonList("5 \0"), sent);
    }

    @Test public void firstFrameAfterStallDoesNotFireHold() {
        launchConnected();
        long down = SystemClock.uptimeMillis();
        touchAt(MotionEvent.ACTION_DOWN, down, down);
        ShadowSystemClock.advanceBy(Duration.ofMillis(600));
        Shadows.shadowOf(Looper.getMainLooper()).idle(); // кадр раньше отпускания
        assertEquals(Collections.emptyList(), sent);
        touchAt(MotionEvent.ACTION_UP, down, down + 100);
        assertEquals(Collections.singletonList("5 \0"), sent);
    }

    @Test public void slideInsideQuarterSendsNothing() {
        launchConnected();
        touch(MotionEvent.ACTION_DOWN, 280, 280);
        pass(50);
        touch(MotionEvent.ACTION_MOVE, 380, 340);
        pass(1000);
        touch(MotionEvent.ACTION_UP, 380, 340);
        assertEquals(Collections.emptyList(), sent);
    }

    @Test public void smallTremorKeepsHold() {
        launchConnected();
        touch(MotionEvent.ACTION_DOWN, 380, 380);
        pass(200);
        touch(MotionEvent.ACTION_MOVE, 400, 395);
        pass(500);
        touch(MotionEvent.ACTION_UP, 400, 395);
        assertEquals(Collections.singletonList("6 \0"), sent);
    }

    @Test public void accessibilityClickSendsShort() {
        launchConnected();
        a.findViewById(R.id.key4).performClick();
        assertEquals(Collections.singletonList("5 \0"), sent);
    }

    @Test public void replyGoesOnceAndNotToReplacedMessage() {
        launchConnected();
        String message = "<buttons><button id='32' enabled='1' text='OK'/><message id='%s' title='t' text='x'/></buttons>";
        document(String.format(message, "A"));
        pass(2000);
        document(String.format(message, "B"));
        a.findViewById(R.id.reply1).performClick();
        assertEquals("сменилось под пальцем", Collections.emptyList(), sent);
        pass(1000);
        a.findViewById(R.id.reply1).performClick();
        a.findViewById(R.id.reply1).performClick();
        assertEquals(Collections.singletonList("32@B \0"), sent);
    }

    @Test public void vibrationWorksAfterForgottenAlarm() {
        Vibrator vibrator = app.getSystemService(Vibrator.class);
        Haptics haptics = new Haptics(app);
        haptics.startAlarm();
        pass(10_000);
        vibrator.cancel();
        haptics.error();
        assertTrue(Shadows.shadowOf(vibrator).isVibrating());
    }

    private static Set<Thread> serverThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("rfcomm-server")).collect(Collectors.toSet());
    }
}
