package io.github.greenpython2.prolinerwatch;

import static io.github.greenpython2.prolinerwatch.HoldTracker.Action.HOLD;
import static io.github.greenpython2.prolinerwatch.HoldTracker.Action.NONE;
import static io.github.greenpython2.prolinerwatch.HoldTracker.Action.SHORT;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HoldTrackerTest {
    private final HoldTracker t = new HoldTracker(500, true);

    @Test public void shortPress() {
        t.down(1000);
        assertEquals(NONE, t.tick(1400));
        assertEquals(SHORT, t.up(1499));
        assertEquals(NONE, t.up(1500));
    }

    @Test public void holdFiresOnceAndSuppressesShort() {
        t.down(0);
        assertEquals(NONE, t.tick(499));
        assertEquals(HOLD, t.tick(500));
        assertEquals(NONE, t.tick(900));
        assertEquals(NONE, t.tick(5000));
        assertEquals(NONE, t.up(5001));
    }

    @Test public void lateUpWithoutTickIsHold() {
        t.down(0);
        assertEquals(HOLD, t.up(900));
    }

    @Test public void cancelSendsNothing() {
        t.down(0);
        t.cancel();
        assertEquals(NONE, t.tick(900));
        assertEquals(NONE, t.up(900));
    }

    @Test public void nextPressWorksAfterHold() {
        t.down(0);
        t.tick(500);
        t.up(900);
        t.down(1000);
        assertEquals(SHORT, t.up(1100));
    }

    @Test public void holdCannotDisappearDuringPress() {
        t.down(0);
        t.setHasHold(false);
        assertEquals(HOLD, t.tick(500));
        t.up(600);
        t.setHasHold(false);
        t.down(1000);
        assertEquals(NONE, t.tick(3000));
        assertEquals(SHORT, t.up(3000));
    }

    @Test public void keyWithoutHoldIsAlwaysShort() {
        HoldTracker plain = new HoldTracker(500, false);
        plain.down(0);
        assertEquals(NONE, plain.tick(3000));
        assertEquals(0f, plain.progress(3000), 0);
        assertEquals(SHORT, plain.up(3000));
    }
}
