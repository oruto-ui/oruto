package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowClosePolicy;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.host.WindowSpec;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.KeyboardAccelerator;
import org.glavo.oruto.core.control.KeymapPreset;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.ShortcutPlatform;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.glavo.oruto.spi.host.FocusRingPolicy;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies dynamic {@link PlatformBehavior} propagation, derived environment keys,
/// key-sequence cancellation, word-boundary movement, primary-selection gating, focus-ring policy,
/// and {@link WindowClosePolicy#PLATFORM_DEFAULT}.
@NotNullByDefault
final class PlatformBehaviorTest {
    /// Captures the effective environment seen by a mounted widget.
    @NotNullByDefault
    private static final class EnvProbe extends Component {
        /// Latest captured environment snapshot.
        final AtomicReference<@Nullable Environment> captured = new AtomicReference<>();

        @Override protected Widget build(BuildContext cx) {
            captured.set(cx.environment());
            return BoxWidget.create().size(20, 20);
        }
    }

    /// Minimal primary-selection mock tracking writes and returning fixed paste text.
    @NotNullByDefault
    private static final class MockPrimary implements PrimarySelectionCapability {
        final List<String> writes = new ArrayList<>();
        @Override public void writePrimary(String text) { writes.add(text); }
        @Override public CompletableFuture<@Nullable String> readPrimaryAsync() {
            return CompletableFuture.completedFuture("!");
        }
    }

    /// Pushing WINDOWS -> MACOS updates derived keys and cancels any active chord prefix.
    @Test
    void livePlatformBehaviorSwitchUpdatesDerivedKeysAndCancelsChord() {
        var tracker = new ResourceLifecycleTracker();
        var size = new Size(200, 120);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Behavior", size, true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (_, _, _, _, _) -> true, tracker, RenderThreadingMode.INLINE)) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            var probe = new EnvProbe();
            var chorded = BoxWidget.create().size(40, 40)
                    .accelerator(KeyboardAccelerator.primary(PhysicalKey.K).then(KeyboardAccelerator.primary(PhysicalKey.C)),
                            () -> {});
            var root = ColumnWidget.create().children(probe, chorded);
            session.mount(root);

            var envWin = probe.environment();
            assertEquals(PlatformBehavior.WINDOWS, envWin.get(Environment.PLATFORM_BEHAVIOR));
            assertEquals(ShortcutPlatform.WINDOWS, envWin.get(Environment.SHORTCUT_PLATFORM));
            assertEquals(KeyEvent.CTRL, envWin.get(Environment.PRIMARY_MODIFIER_MASK));
            assertFalse(envWin.get(Environment.USE_MAC_SHORTCUT_SYMBOLS));
            assertEquals(KeymapPreset.STANDARD, envWin.get(KeymapPreset.KEY));

            // Enter a pending Ctrl+K chord prefix.
            session.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.K, null, null, false, null, KeyEvent.CTRL, 1_000L));
            assertNotNull(session.runtime().activeKeySequenceSignal().peek());

            // Live switch from WINDOWS to MACOS.
            host.setPlatformBehavior(PlatformBehavior.MACOS);
            session.runtime().commitFrame(2_000L);

            assertNull(session.runtime().activeKeySequenceSignal().peek(),
                    "Pending chord must be cancelled when PlatformBehavior switches");
            var envMac = probe.environment();
            assertEquals(PlatformBehavior.MACOS, envMac.get(Environment.PLATFORM_BEHAVIOR));
            assertEquals(ShortcutPlatform.MACOS, envMac.get(Environment.SHORTCUT_PLATFORM));
            assertEquals(KeyEvent.META, envMac.get(Environment.PRIMARY_MODIFIER_MASK));
            assertTrue(envMac.get(Environment.USE_MAC_SHORTCUT_SYMBOLS));
            assertEquals(KeymapPreset.MACOS, envMac.get(KeymapPreset.KEY));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// Explicit local override on SHORTCUT_PLATFORM is preserved over PLATFORM_BEHAVIOR derivation.
    @Test
    void explicitShortcutPlatformOverrideWins() {
        var env = Environment.empty()
                .with(Environment.PLATFORM_BEHAVIOR, PlatformBehavior.WINDOWS)
                .with(Environment.SHORTCUT_PLATFORM, ShortcutPlatform.MACOS);
        assertEquals(ShortcutPlatform.MACOS, env.get(Environment.SHORTCUT_PLATFORM));
        assertEquals(KeyEvent.META, env.get(Environment.PRIMARY_MODIFIER_MASK));
        assertTrue(env.get(Environment.USE_MAC_SHORTCUT_SYMBOLS));
    }

    /// TextInput switches word-right boundary and primary-selection paste dynamically.
    @Test
    void textInputWordRightAndPrimarySelectionFollowPlatformBehavior() {
        var primary = new MockPrimary();
        var tracker = new ResourceLifecycleTracker();
        var size = new Size(300, 60);
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Input", size, true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(),
                     (_, _, _, _, _) -> true, tracker, RenderThreadingMode.INLINE)) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            var input = TextInput.of("alpha   beta");
            var root = new EnvironmentProvider(
                    Environment.empty()
                            .with(Environment.PRIMARY_SELECTION, primary)
                            .with(Environment.UI_EXECUTOR, Runnable::run),
                    input);
            session.mount(root);
            session.runtime().focusManager().requestFocus(new FocusTarget(input), FocusOrigin.KEYBOARD);
            input.select(0, 0);
            session.runtime().commitFrame(1_000L);

            // WINDOWS: NEXT_WORD_START -> jumps past "alpha   " to index 8.
            session.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.RIGHT, null, null, false, null, KeyEvent.CTRL, 2_000L));
            assertEquals(8, input.selectionEndUTF16());

            // WINDOWS: primary selection disabled -> writes ignored and middle-click paste ignored.
            input.select(0, 5);
            assertTrue(primary.writes.isEmpty());
            var entry = Objects.requireNonNull(session.runtime().lastHitTestSnapshot().entry(input, null));
            session.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.DOWN, entry.worldBounds().x() + 4f, entry.worldBounds().centerY(),
                    1f, 0f, 0f, false, 4, 4, 0, 3_000L,
                    session.runtime().surfaceGeneration(), session.runtime().commitVersion()));
            assertFalse(input.text().contains("!"));

            // Switch live to LINUX_GNOME: WORD_END -> jumps from 0 to 5, primary selection enabled.
            host.setPlatformBehavior(PlatformBehavior.LINUX_GNOME);
            session.runtime().commitFrame(4_000L);
            input.select(0, 0);
            session.runtime().inputDispatcher().dispatchConsumed(
                    new KeyEvent(KeyAction.DOWN, PhysicalKey.RIGHT, null, null, false, null, KeyEvent.CTRL, 5_000L));
            assertEquals(5, input.selectionEndUTF16());

            input.select(0, 5);
            assertEquals(List.of("alpha"), primary.writes);
            entry = Objects.requireNonNull(session.runtime().lastHitTestSnapshot().entry(input, null));
            session.runtime().inputDispatcher().dispatch(new PointerEvent(2, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.DOWN, entry.worldBounds().x() + 4f, entry.worldBounds().centerY(),
                    1f, 0f, 0f, false, 4, 4, 0, 6_000L,
                    session.runtime().surfaceGeneration(), session.runtime().commitVersion()));
            assertTrue(input.text().contains("!"));
        }
        assertEquals(0, tracker.activeResourceCount());
    }

    /// FocusManager honors NON_POINTER_ONLY, TEXT_AND_NON_POINTER, and ALWAYS.
    @Test
    void focusRingPolicyControlsPointerFocusVisibility() {
        var box = BoxWidget.create().size(60, 30);
        box.focusable(true);
        var input = TextInput.of("abc");
        var root = ColumnWidget.create().children(box, input);

        // NON_POINTER_ONLY: pointer focus never shows ring.
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(root, Environment.empty().with(Environment.PLATFORM_BEHAVIOR,
                    PlatformBehavior.WINDOWS.withFocusRingPolicy(FocusRingPolicy.NON_POINTER_ONLY)));
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(box), FocusOrigin.POINTER);
            assertFalse(ui.focusManager().isFocusVisible());
            ui.focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
            assertFalse(ui.focusManager().isFocusVisible());
        }

        // TEXT_AND_NON_POINTER: pointer focus shows ring on TextInputClient only.
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(root, Environment.empty().with(Environment.PLATFORM_BEHAVIOR,
                    PlatformBehavior.WINDOWS.withFocusRingPolicy(FocusRingPolicy.TEXT_AND_NON_POINTER)));
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(box), FocusOrigin.POINTER);
            assertFalse(ui.focusManager().isFocusVisible());
            ui.focusManager().requestFocus(new FocusTarget(input), FocusOrigin.POINTER);
            assertTrue(ui.focusManager().isFocusVisible());
        }

        // ALWAYS: pointer focus shows ring even on non-text targets.
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 120), 1f, Color.WHITE);
            ui.mount(root, Environment.empty().with(Environment.PLATFORM_BEHAVIOR,
                    PlatformBehavior.WINDOWS.withFocusRingPolicy(FocusRingPolicy.ALWAYS)));
            ui.commitFrame(0L);
            ui.focusManager().requestFocus(new FocusTarget(box), FocusOrigin.POINTER);
            assertTrue(ui.focusManager().isFocusVisible());
        }
    }

    /// WindowClosePolicy.PLATFORM_DEFAULT exits on WINDOWS and stays alive on MACOS.
    @Test
    void windowClosePolicyPlatformDefaultFollowsHostBehavior() {
        var tracker = new ResourceLifecycleTracker();
        var descriptor = new WindowDescriptor("Main", new Size(120, 80), true, true);
        try (var host = new VirtualOutputHost()) {
            host.setPlatformBehavior(PlatformBehavior.WINDOWS);
            try (var manager = new WindowManager(host, tracker, _ -> (_, _, _, _, _) -> true, RenderThreadingMode.INLINE)) {
                manager.closePolicy(WindowClosePolicy.PLATFORM_DEFAULT);
                var win = manager.open(WindowSpec.of(descriptor, _ -> BoxWidget.create()));
                win.close();
                assertTrue(host.isExiting());
            }
        }

        try (var host = new VirtualOutputHost()) {
            host.setPlatformBehavior(PlatformBehavior.MACOS);
            try (var manager = new WindowManager(host, tracker, _ -> (_, _, _, _, _) -> true, RenderThreadingMode.INLINE)) {
                manager.closePolicy(WindowClosePolicy.PLATFORM_DEFAULT);
                var win = manager.open(WindowSpec.of(descriptor, _ -> BoxWidget.create()));
                win.close();
                assertFalse(host.isExiting());
            }
        }
        assertEquals(0, tracker.activeResourceCount());
    }
}
