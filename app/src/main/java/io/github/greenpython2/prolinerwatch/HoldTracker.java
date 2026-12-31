package io.github.greenpython2.prolinerwatch;

/** Различает короткое нажатие и удержание. Одно касание даёт не больше одного действия. */
final class HoldTracker {
    enum Action {NONE, SHORT, HOLD}

    private final long holdMs;
    private boolean hasHold;
    private boolean pressed;
    private boolean fired;
    private long start;

    HoldTracker(long holdMs, boolean hasHold) {
        this.holdMs = holdMs;
        this.hasHold = hasHold;
    }

    /** Меняется только между нажатиями. */
    void setHasHold(boolean value) {
        if (!pressed) hasHold = value;
    }

    void down(long now) {
        pressed = true;
        fired = false;
        start = now;
    }

    /** Вызывать, пока палец на кнопке. */
    Action tick(long now) {
        if (!pressed || fired || !hasHold || now - start < holdMs) return Action.NONE;
        fired = true;
        return Action.HOLD;
    }

    Action up(long now) {
        if (!pressed) return Action.NONE;
        Action late = tick(now);
        pressed = false;
        if (late == Action.HOLD) return late;
        return fired ? Action.NONE : Action.SHORT;
    }

    void cancel() {
        pressed = false;
    }

    boolean isPressed() {
        return pressed;
    }

    /** Нужны ли кадры: только пока идёт заполнение. */
    boolean isFilling() {
        return pressed && hasHold && !fired;
    }

    /** Заполнение от 0 до 1; у кнопки без удержания всегда 0. */
    float progress(long now) {
        if (!pressed || !hasHold) return 0f;
        return fired ? 1f : Math.max(0f, Math.min(1f, (now - start) / (float) holdMs));
    }
}
