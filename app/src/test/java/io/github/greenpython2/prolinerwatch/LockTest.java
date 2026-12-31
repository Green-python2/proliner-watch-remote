package io.github.greenpython2.prolinerwatch;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.app.KeyguardManager;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.os.PowerManager;
import android.view.View;
import android.widget.TextView;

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
import org.robolectric.shadows.ShadowChoreographer;
import org.robolectric.shadows.ShadowToast;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Пульт и блокировка часов. Как её показывает сама система, видно только на аппарате. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, qualifiers = "en-w234dp-h234dp-round-watch-340dpi",
        shadows = EcoTest.ClosableServerSocket.class)
public class LockTest {
    private final List<String> sent = new ArrayList<>();
    private final RemoteServer.Link link = data -> {
        sent.add(new String(data, StandardCharsets.UTF_8));
        return true;
    };
    private Application app;
    private Set<Thread> before;
    private ActivityController<MainActivity> controller;
    private MainActivity a;

    @Before public void setUp() {
        ShadowChoreographer.setPaused(true);
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16));
        app = RuntimeEnvironment.getApplication();
        grant();
        Shadows.shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
        before = serverThreads();
    }

    @After public void tearDown() {
        if (controller != null) controller.pause().stop().destroy();
    }

    private void grant() {
        Shadows.shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN);
    }

    private void launch(boolean known) {
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("prolinerKnown", known).commit();
        controller = Robolectric.buildActivity(MainActivity.class).setup();
        a = controller.get();
        idle();
    }

    private void lock(boolean on) {
        KeyguardManager keyguard = app.getSystemService(KeyguardManager.class);
        Shadows.shadowOf(keyguard).setIsKeyguardSecure(true);
        Shadows.shadowOf(keyguard).setKeyguardLocked(on);
    }

    private void screen(boolean on) {
        Shadows.shadowOf(app.getSystemService(PowerManager.class)).turnScreenOn(on);
    }

    private static void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
    }

    private static Set<Thread> serverThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().equals("rfcomm-server")).collect(Collectors.toSet());
    }

    private Set<Thread> mine() {
        Set<Thread> threads = serverThreads();
        threads.removeAll(before);
        return threads;
    }

    private static void assertStopped(Set<Thread> threads) throws InterruptedException {
        for (Thread t : threads) {
            t.join(5000);
            assertFalse(t.isAlive());
        }
    }

    /** Остановленный поток успел бы завершиться. */
    private static void assertStillWaiting(Set<Thread> threads) throws InterruptedException {
        assertEquals(1, threads.size());
        for (Thread t : threads) {
            t.join(300);
            assertTrue(t.isAlive());
        }
    }

    private void secure(boolean on) {
        Shadows.shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(on);
    }

    private boolean saved() {
        return app.getSharedPreferences("app", Context.MODE_PRIVATE).getBoolean("overLock", false);
    }

    /** Настройка уже включена раньше. */
    private void enabledBefore() {
        secure(true);
        app.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putBoolean("overLock", true).commit();
    }

    private void click(int id) {
        a.findViewById(id).performClick();
    }

    private int visibility(int id) {
        return a.findViewById(id).getVisibility();
    }

    private void assertOverLock(boolean on) {
        assertEquals(on, Shadows.shadowOf(a).getShowWhenLocked());
        assertEquals(on, saved());
        assertEquals("Work over the lock screen: " + (on ? "on" : "off"),
                ((TextView) a.findViewById(R.id.lockToggle)).getText().toString());
    }

    @Test public void offByDefault() {
        secure(true);
        launch(true);
        assertEquals(View.VISIBLE, visibility(R.id.lockToggle));
        assertEquals(View.GONE, visibility(R.id.lockPanel));
        assertOverLock(false);
    }

    @Test public void cancelAndBackLeaveItOff() {
        secure(true);
        launch(true);
        click(R.id.lockToggle);
        assertEquals(View.VISIBLE, visibility(R.id.lockPanel));
        assertOverLock(false);
        click(R.id.lockCancel);
        assertEquals(View.GONE, visibility(R.id.lockPanel));
        assertOverLock(false);
        click(R.id.lockToggle);
        a.onBackPressed();
        assertEquals(View.GONE, visibility(R.id.lockPanel));
        assertFalse(a.isFinishing());
        assertOverLock(false);
    }

    @Test public void enableIsAppliedAtOnceAndSurvivesRestart() {
        secure(true);
        launch(true);
        click(R.id.lockToggle);
        click(R.id.lockEnable);
        assertEquals(View.GONE, visibility(R.id.lockPanel));
        assertOverLock(true);
        controller.pause().stop().destroy();
        controller = Robolectric.buildActivity(MainActivity.class).create(); // ещё не показана
        a = controller.get();
        assertOverLock(true);
        controller.start().resume();
        click(R.id.lockToggle);
        assertEquals("без вопросов", View.GONE, visibility(R.id.lockPanel));
        assertOverLock(false);
    }

    @Test public void hiddenWithoutLock() {
        secure(false);
        launch(true);
        assertEquals(View.GONE, visibility(R.id.lockToggle));
        assertFalse(Shadows.shadowOf(a).getShowWhenLocked());
    }

    @Test public void lockRemovedAfterEnabling() {
        enabledBefore();
        launch(true);
        assertOverLock(true);
        controller.pause();
        secure(false);
        controller.resume();
        assertEquals(View.GONE, visibility(R.id.lockToggle));
        assertFalse(Shadows.shadowOf(a).getShowWhenLocked());
    }

    @Test public void enableNeedsUnlockedWatchButDisableDoesNot() {
        KeyguardManager keyguard = app.getSystemService(KeyguardManager.class);
        secure(true);
        launch(true);
        click(R.id.lockToggle);
        Shadows.shadowOf(keyguard).setIsDeviceLocked(true); // заблокировались при открытом предупреждении
        click(R.id.lockEnable);
        assertOverLock(false);
        assertEquals("Unlock the watch first", ShadowToast.getTextOfLatestToast());
        click(R.id.lockCancel);
        click(R.id.lockToggle);
        assertEquals(View.GONE, visibility(R.id.lockPanel));
        Shadows.shadowOf(keyguard).setIsDeviceLocked(false);
        click(R.id.lockToggle);
        click(R.id.lockEnable);
        assertOverLock(true);
        Shadows.shadowOf(keyguard).setIsDeviceLocked(true);
        click(R.id.lockToggle);
        assertOverLock(false);
    }

    @Test public void whenOffLockStopsWaitingAsIn12() throws InterruptedException {
        secure(true);
        launch(true);
        Set<Thread> server = mine();
        lock(true);
        controller.pause().stop();
        assertStopped(server);
    }

    @Test public void lockAndScreenOffKeepLink() throws InterruptedException {
        enabledBefore();
        launch(true);
        Set<Thread> server = mine();
        a.onConnected(link);
        idle();
        lock(true);
        screen(false);
        controller.pause().stop();
        assertStillWaiting(server);
        screen(true);
        controller.start().resume();
        idle();
        assertStillWaiting(server);
        assertEquals("тот же сервер", server, mine());
        a.findViewById(R.id.key4).performClick();
        assertEquals(Collections.singletonList("5 \0"), sent);
    }

    @Test public void lockWithScreenOnKeepsWaiting() throws InterruptedException {
        enabledBefore();
        launch(true);
        Set<Thread> server = mine();
        lock(true);
        controller.pause().stop();
        assertStillWaiting(server);
    }

    @Test public void linkLostUnderLockKeepsWaiting() throws InterruptedException {
        enabledBefore();
        launch(true);
        Set<Thread> server = mine();
        a.onConnected(link);
        idle();
        lock(true);
        controller.pause().stop();
        a.onDisconnected(link);
        idle();
        assertStillWaiting(server);
    }

    @Test public void leavingToWatchFaceWhileLockedStopsWaiting() throws InterruptedException {
        enabledBefore();
        launch(true);
        Set<Thread> server = mine();
        lock(true);
        controller.userLeaving().pause().stop();
        assertStopped(server);
    }

    @Test public void doubleBackUnderLockExitsWithoutUnlocking() throws InterruptedException {
        enabledBefore();
        launch(true);
        Set<Thread> server = mine();
        lock(true);
        // Часы в тесте идут с нуля, а нажатие ждёт паузы больше 2,5 с
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));
        a.onBackPressed();
        assertFalse(a.isFinishing());
        a.onBackPressed();
        assertTrue(a.isFinishing());
        assertStopped(server);
        assertTrue(app.getSystemService(KeyguardManager.class).isKeyguardLocked());
    }

    @Test public void systemWindowsNeedUnlock() {
        enabledBefore();
        lock(true);
        launch(false); // первое знакомство: без блокировки запрос появился бы сам
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        a.findViewById(R.id.visible).performClick();
        assertNull(Shadows.shadowOf(a).getNextStartedActivity());
        assertEquals("Unlock the watch first", ShadowToast.getTextOfLatestToast());
        lock(false);
        a.findViewById(R.id.visible).performClick();
        Intent asked = Shadows.shadowOf(a).getNextStartedActivity();
        assertNotNull(asked);
        assertEquals(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE, asked.getAction());
    }

    @Test public void settingsAndPermissionsNeedUnlock() {
        enabledBefore();
        Shadows.shadowOf(app).denyPermissions(Manifest.permission.BLUETOOTH_CONNECT);
        lock(true);
        launch(true);
        assertNull("запрос разрешений", Shadows.shadowOf(a).getNextStartedActivity());
        a.findViewById(R.id.visible).performClick();
        assertNull("настройки", Shadows.shadowOf(a).getNextStartedActivity());
        lock(false);
        a.findViewById(R.id.visible).performClick();
        assertNotNull(Shadows.shadowOf(a).getNextStartedActivity());
    }

    @Test public void logIsInEnglish() {
        launch(true);
        a.findViewById(R.id.reconnect).performClick();
        a.findViewById(R.id.diagnostics).performClick();
        idle();
        String text = ((TextView) a.findViewById(R.id.diagText)).getText().toString();
        assertTrue(text, text.contains("Reconnect requested"));
        assertFalse(text, text.matches("(?s).*[А-Яа-яЁё].*"));
    }
}
