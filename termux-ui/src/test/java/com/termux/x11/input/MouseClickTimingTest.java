package com.termux.x11.input;

import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.InputDevice;
import org.robolectric.RuntimeEnvironment;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class MouseClickTimingTest {
    private static class ButtonEvent {
        final int button;
        final boolean down;
        final long time;
        final float x, y;
        final boolean relative;
        ButtonEvent(float x, float y, int button, boolean down, boolean relative) {
            this.button = button; this.down = down; this.time = SystemClock.uptimeMillis();
            this.x = x; this.y = y; this.relative = relative;
        }
    }
    private final List<ButtonEvent> events = new ArrayList<>();
    private InputEventSender sender;

    @Before public void setup() {
        InputStub stub = (InputStub) Proxy.newProxyInstance(InputStub.class.getClassLoader(),
            new Class<?>[]{InputStub.class}, (proxy, method, args) -> {
                if (method.getName().equals("sendMouseEvent") && (int) args[2] != 0)
                    events.add(new ButtonEvent((float) args[0], (float) args[1], (int) args[2], (boolean) args[3], (boolean) args[4]));
                return null;
            });
        sender = new InputEventSender(stub);
    }
    private void advance(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }
    private List<ButtonEvent> left() {
        List<ButtonEvent> left = new ArrayList<>();
        for (ButtonEvent event : events) if (event.button == 1) left.add(event);
        return left;
    }

    @Test public void tapKeepsButtonDownUntilAtLeastSixtyMilliseconds() {
        sender.sendMouseClick(1, true);
        assertEquals(1, events.size());
        assertTrue(events.get(0).down);
        advance(59);
        assertEquals(1, events.size());
        advance(1);
        assertEquals(2, events.size());
        assertFalse(events.get(1).down);
        assertTrue(events.get(1).time - events.get(0).time >= 60);
    }

    @Test public void rapidClicksHavePairedEventsAndObservableReleaseBetweenThem() {
        sender.sendMouseClick(1, true);
        sender.sendMouseClick(1, true);
        assertEquals(1, events.size());
        advance(60);
        assertEquals(2, events.size());
        advance(39);
        assertEquals(2, events.size());
        advance(1);
        assertEquals(3, events.size());
        advance(60);
        assertEquals(4, events.size());
        assertTrue(events.get(0).down); assertFalse(events.get(1).down);
        assertTrue(events.get(2).down); assertFalse(events.get(3).down);
        assertTrue(events.get(2).time - events.get(1).time >= 40);
    }

    @Test public void lifecycleReleaseRemovesQueuedClicks() {
        sender.sendMouseClick(1, true);
        sender.sendMouseClick(1, true);
        sender.releaseInput();
        int count = events.size();
        advance(1000);
        assertEquals(count, events.size());
        assertFalse(left().get(left().size() - 1).down);
    }

    @Test public void manualDragCannotBeReleasedByOldSyntheticCallback() {
        sender.sendMouseClick(1, true);
        sender.sendMouseClick(1, true);
        advance(10);
        sender.sendMouseDown(1, true);
        int count = events.size();
        assertTrue(events.get(count - 1).down);
        advance(1000);
        assertEquals(count, events.size());
        sender.sendMouseUp(1, true);
        assertFalse(events.get(events.size() - 1).down);
    }

    @Test public void syntheticTapDoesNotReleaseAManuallyHeldButton() {
        sender.sendMouseDown(1, true);
        sender.sendMouseClick(1, true);
        advance(1000);
        assertEquals(1, events.size());
        assertTrue(events.get(0).down);
        sender.sendMouseUp(1, true);
        assertEquals(2, events.size());
    }
    @Test public void actualPressDurationReachesBothMouseStrategies() {
        InputStrategyInterface[] strategies = {
            new InputStrategyInterface.SimulatedTouchInputStrategy(new RenderData(), sender, RuntimeEnvironment.getApplication()),
            new InputStrategyInterface.TrackpadInputStrategy(sender)
        };
        for (InputStrategyInterface strategy : strategies) {
            events.clear();
            strategy.onTap(1, 137);
            advance(136); assertEquals(1, events.size());
            advance(1); assertEquals(2, events.size());
            assertEquals(137, events.get(1).time - events.get(0).time);
            advance(40);
        }
    }

    private TapGestureDetector detector(InputStrategyInterface strategy) {
        return new TapGestureDetector(RuntimeEnvironment.getApplication(), new TapGestureDetector.OnTapListener() {
            @Override public void onTap(int count, float x, float y, long durationMs) {
                strategy.onTap(count == 1 ? 1 : count == 2 ? 3 : 2, durationMs);
            }
            @Override public void onLongPress(int count, float x, float y) {}
        });
    }
    private void touch(TapGestureDetector detector, long down, long time, int action) {
        MotionEvent event = MotionEvent.obtain(down, time, action, 50, 60, 0);
        try { detector.onTouchEvent(event); } finally { event.recycle(); }
    }

    @Test public void realMotionEventsCarryTheirOriginalDurationIntoTheClick() {
        TapGestureDetector detector = detector(new InputStrategyInterface.TrackpadInputStrategy(sender));
        long start = SystemClock.uptimeMillis();
        touch(detector, start, start, MotionEvent.ACTION_DOWN);
        advance(123);
        assertTrue(events.isEmpty());
        touch(detector, start, start + 123, MotionEvent.ACTION_UP);
        assertEquals(1, events.size());
        advance(122); assertEquals(1, events.size());
        advance(1); assertEquals(123, events.get(1).time - events.get(0).time);
    }

    @Test public void cancellationCannotTurnALateFingerUpIntoANewTap() {
        TapGestureDetector detector = detector(new InputStrategyInterface.TrackpadInputStrategy(sender));
        long start = SystemClock.uptimeMillis();
        touch(detector, start, start, MotionEvent.ACTION_DOWN);
        touch(detector, start, start + 20, MotionEvent.ACTION_CANCEL);
        touch(detector, start, start + 40, MotionEvent.ACTION_UP);
        advance(1000); assertTrue(events.isEmpty());
    }

    @Test public void bothStrategiesReleaseLongPressOnCancelWithoutADelayedRelease() {
        InputStrategyInterface[] strategies = {
            new InputStrategyInterface.SimulatedTouchInputStrategy(new RenderData(), sender, RuntimeEnvironment.getApplication()),
            new InputStrategyInterface.TrackpadInputStrategy(sender)
        };
        for (InputStrategyInterface strategy : strategies) {
            events.clear();
            assertTrue(strategy.onPressAndHold(1, true));
            advance(500); assertEquals(1, events.size());
            MotionEvent cancel = MotionEvent.obtain(0, 500, MotionEvent.ACTION_CANCEL, 0, 0, 0);
            try { strategy.onMotionEvent(cancel); } finally { cancel.recycle(); }
            assertEquals(2, events.size()); assertFalse(events.get(1).down);
            advance(1000); assertEquals(2, events.size());
        }
    }

    @Test public void directTouchStrategyDoesNotSynthesizeMouseClicks() {
        new InputStrategyInterface.NullInputStrategy().onTap(1, 120);
        advance(1000); assertTrue(events.isEmpty());
    }

    @Test public void hardwareButtonEventsRemainImmediate() {
        sender.sendMouseEvent(null, 1, true, true);
        advance(120);
        sender.sendMouseEvent(null, 1, false, true);
        assertEquals(2, events.size());
        assertEquals(120, events.get(1).time - events.get(0).time);
        advance(1000); assertEquals(2, events.size());
    }

    @Test public void queuedAbsoluteClicksKeepTheirOwnTargets() {
        sender.sendCursorMove(10, 20, false);
        sender.sendMouseClick(1, false);
        sender.sendCursorMove(30, 40, false);
        sender.sendMouseClick(1, false);
        advance(160);
        assertEquals(4, events.size());
        assertEquals(10, events.get(0).x, 0); assertEquals(20, events.get(0).y, 0);
        assertEquals(30, events.get(2).x, 0); assertEquals(40, events.get(2).y, 0);
        assertFalse(events.get(0).relative); assertFalse(events.get(2).relative);
    }

    @Test public void delayedReleaseDoesNotWarpBackAfterPointerMovement() {
        sender.sendCursorMove(10, 20, false);
        sender.sendMouseClick(1, false);
        sender.sendCursorMove(80, 90, false);
        advance(60);
        assertEquals(80, events.get(1).x, 0); assertEquals(90, events.get(1).y, 0);
    }

    private void fingers(TapGestureDetector detector, long down, long time, int action, int count) {
        MotionEvent.PointerProperties[] properties = new MotionEvent.PointerProperties[count];
        MotionEvent.PointerCoords[] coords = new MotionEvent.PointerCoords[count];
        for (int i = 0; i < count; i++) {
            properties[i] = new MotionEvent.PointerProperties();
            properties[i].id = i; properties[i].toolType = MotionEvent.TOOL_TYPE_FINGER;
            coords[i] = new MotionEvent.PointerCoords(); coords[i].x = 50 + i * 20; coords[i].y = 60;
        }
        MotionEvent event = MotionEvent.obtain(down, time, action, count, properties, coords,
            0, 0, 1, 1, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0);
        try { detector.onTouchEvent(event); } finally { event.recycle(); }
    }

    @Test public void multiFingerTapsDoNotAddAnUnwantedLeftClick() {
        for (int count : new int[]{2, 3}) {
            events.clear();
            TapGestureDetector detector = detector(new InputStrategyInterface.SimulatedTouchInputStrategy(
                new RenderData(), sender, RuntimeEnvironment.getApplication()));
            long start = SystemClock.uptimeMillis();
            fingers(detector, start, start, MotionEvent.ACTION_DOWN, 1);
            for (int n = 2; n <= count; n++)
                fingers(detector, start, start + n, MotionEvent.ACTION_POINTER_DOWN | ((n - 1) << 8), n);
            assertTrue(events.isEmpty());
            for (int n = count; n > 1; n--)
                fingers(detector, start, start + 30, MotionEvent.ACTION_POINTER_UP | ((n - 1) << 8), n);
            fingers(detector, start, start + 80, MotionEvent.ACTION_UP, 1);
            advance(80);
            assertEquals(2, events.size());
            int expected = count == 2 ? 3 : 2;
            for (ButtonEvent event : events) assertEquals(expected, event.button);
            advance(40);
        }
    }

    @Test public void lifecycleReleaseAllowsANewPhysicalPressAndNewTap() {
        sender.sendMouseDown(1, true); sender.releaseInput(); events.clear();
        sender.sendMouseClick(1, true); advance(60);
        assertEquals(2, events.size());
    }

    @Test public void explicitAbsoluteButtonEventsKeepFractionalCoordinates() {
        sender.sendCursorMove(10.25f, 20.5f, false);
        sender.sendMouseDown(1, false); sender.sendMouseUp(1, false);
        assertEquals(10.25f, events.get(0).x, 0); assertEquals(20.5f, events.get(0).y, 0);
        assertEquals(10.25f, events.get(1).x, 0); assertEquals(20.5f, events.get(1).y, 0);
    }

}
