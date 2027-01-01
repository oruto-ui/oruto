package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.*;
import java.util.function.Consumer;
import java.util.concurrent.ConcurrentLinkedQueue;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacOSStructs.*;

/// Blocks inside AppKit until input, a scheduled paint or an explicit wakeup.
@NotNullByDefault
@SuppressWarnings("try")
final class MacOSEventLoop implements HostEventLoop {
    /// Host diagnostics for failed tasks.
    private final Consumer<Throwable> reporter;

    /// Owner of all AppKit dispatch.
    private final Thread owner = Thread.currentThread();
    /// Work posted from any thread, dispatched in FIFO order.
    private final ConcurrentLinkedQueue<Runnable> tasks = new ConcurrentLinkedQueue<>();
    /// Timers and scheduled paints owned by the AppKit thread.
    private final PlatformAlarms alarms = new PlatformAlarms();
    /// Shared application.
    final MemorySegment app;
    /// One outstanding synthetic wakeup at most.
    private final java.util.concurrent.atomic.AtomicBoolean signaled = new java.util.concurrent.atomic.AtomicBoolean();
    /// Unique tag for synthetic wakeup NSEvents so app-defined events pass through undisturbed.
    private static final short WAKE_SUBTYPE = 0x4F52;
    /// Distinct payload marker for synthetic wakeup NSEvents.
    private static final long WAKE_DATA = 0x4F52_5554_4FL;
    /// Ends the outer loop.
    private volatile boolean exit;

    /// Initializes on the first thread.
    MacOSEventLoop(MemorySegment app, Consumer<Throwable> reporter) {
        this.app = app;
        this.reporter = reporter;
    }
    /// Reports thread ownership.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
    /// Routes paint deadlines from worker threads to the AppKit thread.
    void schedule(long due, Runnable task) {
        if (isPlatformThread()) scheduleAt(due, task);
        else post(() -> alarms.add(due, task));
    }

    /// Includes a cancellable alarm in the next AppKit wait.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        if (!isPlatformThread()) throw new IllegalStateException("Expected main thread");
        if (exit) return () -> {};
        var cancel = alarms.add(deadlineNanos, task);
        wakeUp();
        return cancel;
    }

    /// Schedules immediate work.
    @Override public void post(Runnable task) {
        if (exit) return;
        tasks.add(task);
        if (exit) tasks.clear();
        else wakeUp();
    }

    /// Reports callback failures without interrupting native event delivery.
    private void dispatch(@Nullable Runnable task) {
        if (task == null) return;
        try {
            task.run();
        } catch (Throwable failure) {
            reporter.accept(failure);
        }
    }

    /// AppKit permits posting events from secondary threads.
    @Override public void wakeUp() {
        if (!signaled.compareAndSet(false,true)) return;
        try (var scope = pool(); var a = Arena.ofConfined()) {
            var event = msg("plPldlpsll",cls("NSEvent"),
                    "otherEventWithType:location:modifierFlags:timestamp:windowNumber:context:subtype:data1:data2:",
                    15L,box(a,0,0),0L,0d,0L,NULL,WAKE_SUBTYPE,WAKE_DATA,0L);
            msg("vpb",app,"postEvent:atStart:",event,(byte)0);
        }
    }
    /// Processes one native event per turn to avoid starving user input.
    @Override public void runLoop() {
        if (!isPlatformThread()) throw new IllegalStateException("Expected main thread");
        while (!exit) {
            try (var scope = pool()) {
                // Reset before draining queued tasks so concurrent posts always enqueue a fresh wake event.
                signaled.set(false);
                dispatch(tasks.poll());
                if (!exit) dispatch(alarms.pollDue(System.nanoTime()));
                if (exit) break;
                long wait = tasks.isEmpty() ? alarms.waitNanos(System.nanoTime()) : 0L;
                var date = wait < 0 ? ptr(cls("NSDate"),"distantFuture")
                        : msg("pd",cls("NSDate"),"dateWithTimeIntervalSinceNow:", wait * 1e-9);
                var event = (MemorySegment)msg("plppb",app,"nextEventMatchingMask:untilDate:inMode:dequeue:",
                        -1L,date,str("kCFRunLoopDefaultMode"),(byte)1);
                if (event.address()!=0) {
                    if (number(event,"type")==15 && (short)msg("s",event,"subtype")==WAKE_SUBTYPE
                            && number(event,"data1")==WAKE_DATA) {
                        signaled.set(false);
                    } else send(app,"sendEvent:",event);
                }
                send(app,"updateWindows");
            }
        }
        tasks.clear();
        alarms.clear();
    }
    /// Interrupts even an indefinite native wait.
    @Override public void requestExit() { exit = true; wakeUp(); }
}
