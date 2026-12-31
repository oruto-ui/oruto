package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.spi.clipboard.PrimarySelectionCapability;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link PrimarySelectionCapability} integration with {@link TextInput}.
@NotNullByDefault
final class PrimarySelectionTextInputTest {
    /// Captures writes and serves a controllable async read future.
    @NotNullByDefault
    private static final class MockPrimarySelection implements PrimarySelectionCapability {
        /// Recorded primary writes.
        final List<String> writes = new ArrayList<>();
        /// Future returned by {@link #readPrimaryAsync()}.
        CompletableFuture<@Nullable String> nextRead = CompletableFuture.completedFuture("pasted");

        @Override public void writePrimary(String text) { writes.add(text); }
        @Override public CompletableFuture<@Nullable String> readPrimaryAsync() { return nextRead; }
    }

    /// Selecting text writes primary selection; password fields never write; middle-click pastes and ignores stale unmounts.
    @Test void selectionWritePasswordGuardAndMiddleClickPaste() {
        var primary = new MockPrimarySelection();
        var env = Environment.empty()
                .with(Environment.PLATFORM_BEHAVIOR, org.glavo.oruto.spi.host.PlatformBehavior.LINUX_GNOME)
                .with(Environment.PRIMARY_SELECTION, primary)
                .with(Environment.UI_EXECUTOR, Runnable::run);

        var input = TextInput.of("hello world");
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 48), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(env, input));
            ui.commitFrame(0L);

            input.select(0, 5);
            assertEquals(List.of("hello"), primary.writes);

            // Middle-click paste inserts primary selection text.
            var entry = ui.lastHitTestSnapshot().entry(input, null);
            assertNotNull(entry);
            primary.nextRead = CompletableFuture.completedFuture("!");
            var middleDown = new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.DOWN,
                    entry.worldBounds().x() + 4f, entry.worldBounds().centerY(),
                    1f, 0f, 0f, false, 4, 4, 0, 1_000_000L,
                    ui.surfaceGeneration(), ui.commitVersion());
            ui.inputDispatcher().dispatch(middleDown);
            assertTrue(input.text().contains("!"));

            // Stale async completion after unmount is safely ignored.
            var deferred = new CompletableFuture<@Nullable String>();
            primary.nextRead = deferred;
            ui.inputDispatcher().dispatch(middleDown);
            ui.unmount();
            assertDoesNotThrow(() -> deferred.complete("LATE"));
        }

        // Password mode must NEVER publish to primary selection.
        var pwPrimary = new MockPrimarySelection();
        var pwEnv = Environment.empty()
                .with(Environment.PLATFORM_BEHAVIOR, org.glavo.oruto.spi.host.PlatformBehavior.LINUX_GNOME)
                .with(Environment.PRIMARY_SELECTION, pwPrimary)
                .with(Environment.UI_EXECUTOR, Runnable::run);
        var pwInput = TextInput.of("secret").passwordMode(true);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 48), 1f, Color.WHITE);
            ui.mount(new EnvironmentProvider(pwEnv, pwInput));
            ui.commitFrame(0L);
            pwInput.select(0, 6);
            assertTrue(pwPrimary.writes.isEmpty(), "Password input must never write to primary selection");
        }
    }
}
