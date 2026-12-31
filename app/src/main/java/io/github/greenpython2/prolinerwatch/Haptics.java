package io.github.greenpython2.prolinerwatch;

import android.content.Context;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

final class Haptics {
    private final Vibrator vibrator;
    private long alarmUntil; // elapsedRealtime

    Haptics(Context context) {
        vibrator = context.getSystemService(Vibrator.class);
    }

    void press() {
        play(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
    }

    void hold() {
        wave(0, 180);
    }

    void error() {
        wave(0, 70, 60, 70, 60, 70);
    }

    void warning() {
        wave(0, 400);
    }

    void confirm() {
        wave(0, 40, 70, 40);
    }

    void battery() {
        wave(0, 150, 120, 400);
    }

    void startAlarm() {
        if (vibrator == null) return;
        // 15 повторов по 0,6 с: забытая тревога не должна вибрировать без конца
        long[] timings = new long[30];
        java.util.Arrays.fill(timings, 300);
        timings[0] = 0;
        alarmUntil = SystemClock.elapsedRealtime() + 300 * (timings.length - 1);
        vibrator.vibrate(VibrationEffect.createWaveform(timings, -1));
    }

    void stopAlarm() {
        if (isAlarm() && vibrator != null) vibrator.cancel();
        alarmUntil = 0;
    }

    private boolean isAlarm() {
        return SystemClock.elapsedRealtime() < alarmUntil;
    }

    private void wave(long... timings) {
        play(VibrationEffect.createWaveform(timings, -1));
    }

    private void play(VibrationEffect effect) {
        if (vibrator == null) return;
        if (isAlarm()) return; // не прерывать тревогу
        vibrator.vibrate(effect);
    }
}
