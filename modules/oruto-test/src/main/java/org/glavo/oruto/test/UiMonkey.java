package org.glavo.oruto.test;

import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.core.control.TextInputClient;
import org.glavo.oruto.core.focus.FocusEditable;
import org.glavo.oruto.core.focus.FocusManager;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.spi.controller.UiNavigationAction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Objects;
import java.util.SplittableRandom;

import static org.glavo.oruto.core.input.PhysicalKey.*;

/// Seeded interaction checks against a mounted tree and a virtual clock.
@SuppressWarnings("exports")
@NotNullByDefault
public final class UiMonkey {
    /// The second Tab slot exercises reverse traversal.
    private static final @Unmodifiable List<PhysicalKey> KEYS = List.of(
            TAB, TAB, UP, DOWN, LEFT, RIGHT, ENTER, SPACE, ESCAPE, BACKSPACE, HOME, END);
    /// Intents include both focus traversal and value adjustment.
    private static final @Unmodifiable List<UiNavigationAction> ACTIONS = List.of(
            UiNavigationAction.UP, UiNavigationAction.DOWN, UiNavigationAction.LEFT, UiNavigationAction.RIGHT,
            UiNavigationAction.CONFIRM, UiNavigationAction.CANCEL, UiNavigationAction.STEP_PREV,
            UiNavigationAction.STEP_NEXT, UiNavigationAction.PAGE_PREV, UiNavigationAction.PAGE_NEXT);
    /// Driver for this run.
    private final HeadlessTestPlatform platform;
    /// Fixed run parameters.
    private final MonkeyConfig config;
    /// The only source of randomness.
    private final SplittableRandom random;
    /// Bounded history, including the action currently being attempted.
    private final ArrayDeque<String> history = new ArrayDeque<>();
    /// One-based position and completed action counts.
    private int step, clicks, drags, scrolls, keys, navigations, frames;

    /// Starts a fresh random stream even when the same config is reused.
    private UiMonkey(HeadlessTestPlatform platform, MonkeyConfig config) {
        this.platform = platform;
        this.config = config;
        random = new SplittableRandom(config.seed());
    }

    /// Runs on the UI writer and reports the seed, one-based step and action tail on failure.
    public static MonkeyReport run(HeadlessTestPlatform platform, MonkeyConfig config) {
        return new UiMonkey(platform, config).execute();
    }

    /// Advances time and checks publication, interaction and raster invariants.
    private MonkeyReport execute() {
        for (int index = 0; index < config.steps(); index++) {
            step = index + 1;
            try {
                checkFailure();
                long min = config.minTimeStep().toNanos(), max = config.maxTimeStep().toNanos();
                long nanos = min == max ? min : max - min == Long.MAX_VALUE
                        ? random.nextLong() & Long.MAX_VALUE : min + random.nextLong(max - min + 1);
                platform.advanceTime(Duration.ofNanos(nanos));
                checkFailure();
                action();
                checkFailure();
                var manager = platform.runtime().focusManager();
                @Nullable var focus = manager.currentFocus();
                if (focus != null && (!focus.widget().isMounted() || FocusManager.isInert(focus.widget())))
                    throw new AssertionError("Detached or inert focus");
                if (manager.isEditing() && (focus == null || !(focus.widget() instanceof FocusEditable)))
                    throw new AssertionError("Invalid edit target");
                if (step % config.renderEvery() == 0 || step == config.steps()) {
                    platform.renderFrame();
                    frames++;
                }
                if (config.invariant() != null) config.invariant().accept(platform);
            } catch (Exception | AssertionError failure) {
                throw new AssertionError("UiMonkey seed=" + config.seed() + " step=" + step
                        + "\nRecent actions:\n" + String.join("\n", history), failure);
            }
        }
        return new MonkeyReport(config.seed(), step, clicks, drags, scrolls, keys, navigations, frames, List.copyOf(history));
    }

    /// Propagates a failed publication with its original cause.
    private void checkFailure() {
        @Nullable var failure = platform.runtime().lastFailure();
        if (failure != null) throw new AssertionError("UI publication failed", failure);
    }

    /// Records input before dispatch so the failing action remains visible.
    private void record(String action) {
        if (history.size() == 25) history.removeFirst();
        history.addLast(step + " @" + platform.nowNanos() + " " + action);
    }

    /// Picks a visible clipped entry or explores the full surface including its boundaries.
    private Point point(boolean targeted) {
        var hits = Objects.requireNonNull(platform.runtime().lastHitTestSnapshot(), "No hit snapshot");
        var size = hits.viewportSize();
        var entries = hits.entries();
        if (targeted && !entries.isEmpty() && random.nextInt(100) < 65) {
            int start = random.nextInt(entries.size());
            for (int i = 0; i < entries.size(); i++) {
                var entry = entries.get((start + i) % entries.size());
                var box = entry.worldBounds().intersect(entry.clipBounds());
                if (box.isEmpty() || hits.isBlocked(entry.widget(), entry.partId())) continue;
                return new Point(box.centerX(), box.centerY());
            }
        }
        return new Point(coordinate(size.width()), coordinate(size.height()));
    }

    /// Includes both the first and the last representable interior coordinate.
    private float coordinate(float extent) {
        return switch (random.nextInt(10)) {
            case 0 -> 0;
            case 1 -> Math.max(0, Math.nextDown(extent));
            default -> random.nextFloat() * extent;
        };
    }

    /// Chooses a weighted input category without expanding a probability table.
    private void action() {
        long choice = random.nextLong((long) config.clickWeight() + config.dragWeight() + config.moveWeight()
                + config.scrollWeight() + config.keyWeight() + config.navigationWeight() + config.textInputWeight());
        if ((choice -= config.clickWeight()) < 0) {
            var p = point(true);
            record("click " + p);
            platform.click(p.x(), p.y());
            released();
            clicks++;
        } else if ((choice -= config.dragWeight()) < 0) {
            var p = point(true);
            var end = point(false);
            var kind = random.nextBoolean() ? PointerKind.MOUSE : PointerKind.TOUCH;
            record("drag " + kind + " " + p + " -> " + end);
            platform.drag(p.x(), p.y(), end.x(), end.y(), 4, kind);
            released();
            drags++;
        } else if ((choice -= config.moveWeight()) < 0) {
            var p = point(false);
            record("move " + p);
            platform.movePointer(p.x(), p.y(), PointerKind.MOUSE);
        } else if ((choice -= config.scrollWeight()) < 0) {
            var p = point(true);
            int delta = random.nextBoolean() ? 64 : -64;
            int dx = random.nextInt(4) == 0 ? delta : 0, dy = dx == 0 ? delta : 0;
            record("scroll " + p + " dx=" + dx + " dy=" + dy);
            var ui = platform.runtime();
            ui.inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE, PointerAction.SCROLL,
                    p.x(), p.y(), 0, dx, dy, false, 0, 0, 0, platform.nowNanos(), ui.surfaceGeneration(), ui.commitVersion()));
            platform.commit();
            scrolls++;
        } else if ((choice -= config.keyWeight()) < 0) {
            key();
        } else if ((choice -= config.navigationWeight()) < 0) {
            var intent = ACTIONS.get(random.nextInt(ACTIONS.size()));
            record("navigation " + intent);
            platform.sendNavigation(intent);
            navigations++;
        } else {
            @Nullable var focus = platform.runtime().focusManager().currentFocus();
            if (focus != null && focus.widget() instanceof TextInputClient) {
                String text = Character.toString(random.nextInt(33, 127));
                record("text '" + text + "'");
                platform.pressKey(UNKNOWN, 0, text);
                keys++;
            } else key();
        }
    }

    /// Generates a complete key press, including Shift+Tab.
    private void key() {
        int index = random.nextInt(KEYS.size());
        var key = KEYS.get(index);
        record("key " + (index == 1 ? "Shift+" : "") + key);
        platform.pressKey(key, index == 1 ? KeyEvent.SHIFT : 0, null);
        keys++;
    }

    /// The driver uses pointer one for all completed sequences.
    private void released() {
        if (platform.runtime().inputDispatcher().capturedTarget(1) != null)
            throw new AssertionError("Pointer 1 still captured after release");
    }
}
