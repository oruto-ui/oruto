package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import java.lang.foreign.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.concurrent.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacosStructs.*;

/// Blocks inside AppKit until input, a scheduled paint or an explicit wakeup.
@NotNullByDefault
@SuppressWarnings("try")
final class MacosEventLoop implements HostEventLoop {
    /// Host diagnostics for failed tasks.
    private final Consumer<Throwable> reporter;

    /// Deadline on the host monotonic clock.
    @NotNullByDefault
    private static final class Task implements Comparable<Task> {
        /// Timestamp in the host time domain.
        private final long due;
        /// Platform-thread work.
        private final Runnable body;
        /// Suppresses delivery after cancellation.
        private volatile boolean cancelled;

        /// Captures one scheduled callback.
        Task(long due, Runnable body) {
            this.due = due;
            this.body = Objects.requireNonNull(body);
        }

        /// Orders native waits by monotonic timestamp.
        @Override public int compareTo(Task other) { return Long.compare(due, other.due); }
    }
    /// Owner of all AppKit dispatch.
    private final Thread owner = Thread.currentThread();
    /// Thread-safe scheduled queue.
    private final PriorityBlockingQueue<Task> queue = new PriorityBlockingQueue<>();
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
    MacosEventLoop(MemorySegment app, Consumer<Throwable> reporter) {
        this.app = app;
        this.reporter = reporter;
    }
    /// Reports thread ownership.
    @Override public boolean isPlatformThread() { return Thread.currentThread() == owner; }
    /// Queues a deadline and interrupts the native wait.
    void schedule(long due, Runnable task) {
        if (exit) return;
        queue.add(new Task(due,task));
        wakeUp();
    }
    /// Includes a cancellable alarm in the next AppKit wait.
    @Override public Runnable scheduleAt(long deadlineNanos, Runnable task) {
        if (!isPlatformThread()) throw new IllegalStateException("Expected main thread");
        if (exit) return () -> {};
        var entry = new Task(deadlineNanos, task);
        queue.add(entry);
        wakeUp();
        return () -> {
            entry.cancelled = true;
            queue.remove(entry);
        };
    }

    /// Skips cancelled entries before computing the AppKit wait.
    private @Nullable Task first() {
        @Nullable Task head;
        while ((head = queue.peek()) != null && head.cancelled) queue.remove(head);
        return head;
    }

    /// Schedules immediate work.
    @Override public void post(Runnable task) { schedule(System.nanoTime(),task); }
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
                @Nullable var task = first();
                if (task != null && task.due <= System.nanoTime()) {
                    task = queue.poll();
                    if (task != null && !task.cancelled) {
                        try {
                            task.body.run();
                        } catch (Throwable failure) {
                            reporter.accept(failure);
                        }
                    }
                }
                if (exit) break;
                task = first();
                var date = task == null ? ptr(cls("NSDate"),"distantFuture")
                        : msg("pd",cls("NSDate"),"dateWithTimeIntervalSinceNow:",
                                Math.max(0d,((double) task.due - System.nanoTime()) * 1e-9));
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
        queue.clear();
    }
    /// Interrupts even an indefinite native wait.
    @Override public void requestExit() { exit = true; wakeUp(); }
}
