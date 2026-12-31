package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.FrameTicker;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.scroll.ScrollController;
import org.glavo.oruto.core.widgets.ActivityMode;
import org.glavo.oruto.core.widgets.ActivityWidget;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ActivityWidget}, {@link FrameTicker} hibernation, dual lifecycle scopes, and focus restoration.
@NotNullByDefault
final class ActivityTest {
    /// Probe widget recording mount, activate, deactivate, unmount, and ticker ticks.
    @NotNullByDefault
    private static final class LifecycleProbe extends ContainerWidget {
        final List<String> events = new ArrayList<>();
        final AtomicInteger tickerTicks = new AtomicInteger();
        final AtomicInteger deadlineFires = new AtomicInteger();
        final boolean installTicker;
        @Nullable EffectScope lastActiveScope;

        LifecycleProbe(boolean installTicker) {
            this.installTicker = installTicker;
            fixedSize(80f, 32f);
            focusable(true);
        }

        @Override
        protected void onMount() {
            events.add("mount");
            mountScope().onDispose(() -> events.add("mountDispose"));
            if (installTicker) {
                runtime().addTicker(mountScope(), new FrameTicker() {
                    @Override public boolean isActive() { return true; }
                    @Override public void tick(long nowNanos) { tickerTicks.incrementAndGet(); }
                });
            }
        }

        @Override
        protected void onActivate(EffectScope scope) {
            events.add("activate");
            lastActiveScope = scope;
            scope.onDispose(() -> events.add("activeDispose"));
            runtime().deadlines().scheduleAt(scope, 50_000_000L, deadlineFires::incrementAndGet);
        }

        @Override
        protected void onDeactivate() {
            events.add("deactivate");
        }

        @Override
        protected void onUnmount() {
            events.add("unmount");
        }
    }

    /// Preserves mount identity, ScrollView offset, and TextInput draft across VISIBLE -> HIDDEN -> VISIBLE.
    @Test
    void preservesMountIdScrollOffsetAndTextDraft() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var scrollController = new ScrollController();
        var input = TextInput.of("hello");
        var tallChild = BoxWidget.create().fixedSize(200f, 600f);
        var scroll = new ScrollViewWidget(tallChild).verticalController(scrollController);
        var content = new ContainerWidget().children(scroll, input);
        var activity = ActivityWidget.of(mode, content);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300f, 200f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);

            MountId initialMountId = content.mountId();
            scrollController.jumpTo(120d);
            input.requestText("draft text");
            ui.commitFrame(2_000_000L);
            assertEquals(120d, scroll.scrollY(), 0.5d);

            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(3_000_000L);
            assertEquals(initialMountId, content.mountId());
            assertTrue(content.isMounted());
            assertFalse(content.isSubtreeActive());
            assertNull(content.activeScope());

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(4_000_000L);
            assertEquals(initialMountId, content.mountId());
            assertTrue(content.isSubtreeActive());
            assertNotNull(content.activeScope());
            assertEquals(120d, scroll.scrollY(), 0.5d);
            assertEquals("draft text", input.text());
        }
    }

    /// Hibernates mounted FrameTickers automatically while hidden and resumes them when shown.
    @Test
    void hibernatesFrameTickerWhileHidden() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var probe = new LifecycleProbe(true);
        var activity = ActivityWidget.of(mode, probe);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);
            assertEquals(1, ui.activeTickers());
            ui.commitFrame(2_000_000L);
            assertEquals(1, probe.tickerTicks.get());

            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(16_000_000L);
            assertEquals(0, ui.activeTickers(), "Hidden Activity must hibernate descendant tickers");
            int ticksWhenHidden = probe.tickerTicks.get();

            ui.commitFrame(32_000_000L);
            ui.commitFrame(48_000_000L);
            assertEquals(ticksWhenHidden, probe.tickerTicks.get(), "Hibernated ticker must not tick");

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(64_000_000L);
            assertEquals(1, ui.activeTickers(), "Visible Activity must resume descendant tickers");
            ui.commitFrame(80_000_000L);
            assertEquals(ticksWhenHidden + 1, probe.tickerTicks.get());
        }
    }

    /// Separates mountScope lifetime from repeatable activeScope and cancels deadlines while hidden.
    @Test
    void separatesMountScopeAndActiveScopeAndCancelsDeadlines() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var probe = new LifecycleProbe(false);
        var whenActiveStarts = new AtomicInteger();
        var whenActiveStops = new AtomicInteger();
        probe.whenActive(scope -> {
            whenActiveStarts.incrementAndGet();
            scope.onDispose(whenActiveStops::incrementAndGet);
        });
        var activity = ActivityWidget.of(mode, probe);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);

            assertEquals(List.of("mount", "activate"), probe.events);
            assertEquals(1, whenActiveStarts.get());
            assertEquals(0, whenActiveStops.get());
            EffectScope firstActive = probe.lastActiveScope;
            assertNotNull(firstActive);
            assertFalse(firstActive.isDisposed());

            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(10_000_000L);

            assertTrue(firstActive.isDisposed(), "activeScope must close on hide");
            assertEquals(List.of("mount", "activate", "activeDispose", "deactivate"), probe.events);
            assertEquals(1, whenActiveStops.get());

            assertFalse(ui.dispatchDueDeadlines(100_000_000L));
            assertEquals(0, probe.deadlineFires.get(), "Deadlines bound to activeScope must be cancelled on hide");

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(110_000_000L);

            assertNotSame(firstActive, probe.lastActiveScope);
            assertFalse(probe.lastActiveScope.isDisposed());
            assertEquals(2, whenActiveStarts.get());
            assertEquals(List.of("mount", "activate", "activeDispose", "deactivate", "activate"), probe.events);
        }
        assertEquals(List.of("mount", "activate", "activeDispose", "deactivate", "activate",
                "activeDispose", "deactivate", "mountDispose", "unmount"), probe.events);
    }

    /// Resuming an outer Activity leaves an inner HIDDEN Activity hibernated.
    @Test
    void nestedHiddenActivityStaysHibernatedWhenOuterResumes() {
        var outerMode = Signal.of(ActivityMode.VISIBLE);
        var innerMode = Signal.of(ActivityMode.HIDDEN);
        var innerProbe = new LifecycleProbe(true);
        var outerProbe = new LifecycleProbe(false);
        var inner = ActivityWidget.of(innerMode, innerProbe);
        var outer = ActivityWidget.of(outerMode, new ContainerWidget().children(outerProbe, inner));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(outer);
            ui.commitFrame(1_000_000L);
            assertTrue(outerProbe.isSubtreeActive());
            assertFalse(innerProbe.isSubtreeActive());
            assertEquals(0, ui.activeTickers());
            assertEquals(List.of("mount"), innerProbe.events);

            outerMode.set(ActivityMode.HIDDEN);
            ui.commitFrame(2_000_000L);
            assertFalse(outerProbe.isSubtreeActive());
            assertFalse(innerProbe.isSubtreeActive());
            assertEquals(0, ui.activeTickers());

            outerMode.set(ActivityMode.VISIBLE);
            ui.commitFrame(3_000_000L);
            assertTrue(outerProbe.isSubtreeActive());
            assertFalse(innerProbe.isSubtreeActive(), "Inner HIDDEN Activity must remain hibernated when outer resumes");
            assertEquals(0, ui.activeTickers());
            assertEquals(List.of("mount"), innerProbe.events);
        }
    }

    /// Mounting an Activity initially HIDDEN skips onActivate and starts with zero active tickers.
    @Test
    void initialHiddenMountDoesNotActivateOrTick() {
        var probe = new LifecycleProbe(true);
        var activity = ActivityWidget.of(ActivityMode.HIDDEN, probe);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);

            assertTrue(probe.isMounted());
            assertFalse(probe.isSubtreeActive());
            assertNull(probe.activeScope());
            assertEquals(0, ui.activeTickers());
            assertEquals(List.of("mount"), probe.events);
        }
    }

    /// Clears focus on hide and restores it on show when restoreFocus is enabled.
    @Test
    void retiresAndRestoresFocus() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var probe = new LifecycleProbe(false);
        var activity = ActivityWidget.of(mode, probe).restoreFocus(true);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);

            assertTrue(ui.focusManager().requestFocus(new FocusTarget(probe), FocusOrigin.KEYBOARD));
            assertEquals(probe, ui.focusManager().currentFocus().widget());

            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(2_000_000L);
            assertNull(ui.focusManager().currentFocus());

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(3_000_000L);
            assertNotNull(ui.focusManager().currentFocus());
            assertEquals(probe, ui.focusManager().currentFocus().widget());
        }
    }

    /// Coalesces multiple signal mutations while hidden into a single effect execution on return to VISIBLE.
    @Test
    void coalescesChildEffectsWhileHidden() {
        var mode = Signal.of(ActivityMode.VISIBLE);
        var count = Signal.ofInt(0);
        var effectRuns = new AtomicInteger();
        var observed = new ArrayList<Integer>();
        var child = new ContainerWidget() {
            @Override
            protected void onMount() {
                mountScope().effect(() -> {
                    effectRuns.incrementAndGet();
                    observed.add(count.get());
                });
            }
        };
        var activity = ActivityWidget.of(mode, child);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200f, 100f), 1f, Color.WHITE);
            ui.mount(activity);
            ui.commitFrame(1_000_000L);
            assertEquals(1, effectRuns.get());

            mode.set(ActivityMode.HIDDEN);
            ui.commitFrame(2_000_000L);
            for (int i = 1; i <= 5; i++) {
                count.set(i);
                ui.commitFrame((2 + i) * 1_000_000L);
            }
            assertEquals(1, effectRuns.get(), "Child mountScope effect must stay paused while hidden");

            mode.set(ActivityMode.VISIBLE);
            ui.commitFrame(10_000_000L);
            assertEquals(2, effectRuns.get(), "Child effect must replay exactly once with final value");
            assertEquals(List.of(0, 5), observed);
        }
    }
}
