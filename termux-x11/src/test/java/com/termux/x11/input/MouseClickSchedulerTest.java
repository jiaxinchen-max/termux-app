package com.termux.x11.input;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import static org.junit.Assert.*;

public class MouseClickSchedulerTest {
    private static final class Timer implements MouseClickScheduler.Scheduler {
        static final class Task {
            final Runnable action; final long at;
            Task(Runnable action, long at) { this.action = action; this.at = at; }
        }
        long now;
        final List<Task> tasks = new ArrayList<>();
        @Override public void postDelayed(Runnable task, long delayMs) { tasks.add(new Task(task, now + delayMs)); }
        @Override public void removeCallbacks(Runnable task) { tasks.removeIf(t -> t.action == task); }
        void advance(long millis) {
            long target = now + millis;
            while (true) {
                Task next = tasks.stream().min(Comparator.comparingLong(t -> t.at)).orElse(null);
                if (next == null || next.at > target) break;
                tasks.remove(next); now = next.at; next.action.run();
            }
            now = target;
        }
    }
    private final Timer timer = new Timer();
    private final List<String> events = new ArrayList<>();
    private final MouseClickScheduler clicks = new MouseClickScheduler(timer,
        (x, y, button, down, relative) -> events.add(timer.now + ":" + button + ":" + down + ":" + x + ":" + y + ":" + relative));

    @Test public void defaultTapHasSixtyMillisecondsOfDownTime() {
        clicks.click(0, 0, 1, true, 0);
        assertEquals(List.of("0:1:true:0.0:0.0:true"), events);
        timer.advance(59); assertEquals(1, events.size());
        timer.advance(1); assertEquals("60:1:false:0.0:0.0:true", events.get(1));
    }
    @Test public void realTouchDurationIsNotDiscarded() {
        clicks.click(12, 24, 1, false, 137);
        timer.advance(136); assertEquals(1, events.size());
        timer.advance(1); assertEquals("137:1:false:12.0:24.0:false", events.get(1));
    }
    @Test public void rapidDoubleTapHasAnObservableReleaseGap() {
        clicks.click(0, 0, 1, true, 10); clicks.click(0, 0, 1, true, 10);
        timer.advance(160);
        assertEquals(List.of("0:1:true:0.0:0.0:true", "60:1:false:0.0:0.0:true",
            "100:1:true:0.0:0.0:true", "160:1:false:0.0:0.0:true"), events);
    }
    @Test public void nextTapArrivingDuringReleaseGapStillWaits() {
        clicks.click(0, 0, 1, true, 1); timer.advance(70);
        clicks.click(0, 0, 1, true, 1); timer.advance(29); assertEquals(2, events.size());
        timer.advance(1); assertEquals("100:1:true:0.0:0.0:true", events.get(2));
    }
    @Test public void queuedClicksKeepTheirOwnButtonCoordinatesAndDuration() {
        clicks.click(11, 22, 1, false, 80); clicks.click(33, 44, 3, false, 120);
        timer.advance(240);
        assertEquals(List.of("0:1:true:11.0:22.0:false", "80:1:false:11.0:22.0:false",
            "120:3:true:33.0:44.0:false", "240:3:false:33.0:44.0:false"), events);
    }
    @Test public void cancelReleasesActiveClickAndRemovesQueue() {
        clicks.click(0, 0, 1, true, 100); clicks.click(0, 0, 3, true, 100);
        timer.advance(20); clicks.cancel(); timer.advance(1000);
        assertEquals(List.of("0:1:true:0.0:0.0:true", "20:1:false:0.0:0.0:true"), events);
        assertTrue(timer.tasks.isEmpty());
    }
    @Test public void alreadyDequeuedOldReleaseCannotAffectNewClick() {
        clicks.click(0, 0, 1, true, 100);
        Runnable stale = timer.tasks.get(0).action;
        clicks.cancel(); clicks.click(0, 0, 1, true, 200);
        int count = events.size(); stale.run(); assertEquals(count, events.size());
        timer.advance(200); assertEquals("200:1:false:0.0:0.0:true", events.get(events.size() - 1));
    }
    @Test public void canceledGapCannotStartANewQueueEarly() {
        clicks.click(0, 0, 1, true, 60); timer.advance(60);
        Runnable stale = timer.tasks.get(0).action;
        clicks.cancel(); clicks.click(0, 0, 3, true, 100);
        int count = events.size(); stale.run(); assertEquals(count, events.size());
        timer.advance(100); assertEquals("160:3:false:0.0:0.0:true", events.get(events.size() - 1));
    }
    @Test public void cancelDuringGapDoesNotSendAnotherRelease() {
        clicks.click(0, 0, 1, true, 60); timer.advance(60); clicks.cancel(); clicks.cancel();
        timer.advance(1000); assertEquals(2, events.size());
    }
    @Test public void relativeClicksNeverAcquireAbsoluteCoordinates() {
        clicks.click(0, 0, 2, true, -1); timer.advance(60);
        assertEquals(List.of("0:2:true:0.0:0.0:true", "60:2:false:0.0:0.0:true"), events);
    }
    @Test public void focusCancellationDuringNativePressCannotResurrectTheClick() {
        MouseClickScheduler[] controller = new MouseClickScheduler[1];
        List<Boolean> states = new ArrayList<>();
        controller[0] = new MouseClickScheduler(timer, (x, y, button, down, relative) -> {
            states.add(down);
            if (down) controller[0].cancel();
        });
        controller[0].click(0, 0, 1, true, 60);
        timer.advance(1000);
        assertEquals(List.of(true, false), states);
        assertTrue(timer.tasks.isEmpty());
    }
    @Test public void tapArrivingDuringNativeReleaseStillObservesTheReleaseGap() {
        MouseClickScheduler[] controller = new MouseClickScheduler[1];
        List<Long> presses = new ArrayList<>();
        controller[0] = new MouseClickScheduler(timer, (x, y, button, down, relative) -> {
            if (down) presses.add(timer.now);
            else if (presses.size() == 1) controller[0].click(0, 0, 1, true, 60);
        });
        controller[0].click(0, 0, 1, true, 60);
        timer.advance(60); assertEquals(List.of(0L), presses);
        timer.advance(40); assertEquals(List.of(0L, 100L), presses);
        timer.advance(1000); assertEquals(2, presses.size());
    }

}
