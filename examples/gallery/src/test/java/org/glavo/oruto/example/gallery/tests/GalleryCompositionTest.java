package org.glavo.oruto.example.gallery.tests;

import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.example.gallery.OrutoShowcase;
import org.glavo.oruto.scene.composition.EvaluatedPose;
import org.glavo.oruto.scene.composition.MotionClipTrack;
import org.glavo.oruto.scene.composition.MotionOpacityTrack;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies the interactive composition examples on the mounted Graphics & Motion page.
@NotNullByDefault
final class GalleryCompositionTest {
    /// Locates the reveal aperture in the current committed scene.
    private static MotionClipTrack reveal(UiRuntime runtime) {
        return Objects.requireNonNull(runtime.lastScene()).compositionTracks().tracks().stream()
                .filter(track -> track instanceof MotionClipTrack)
                .map(track -> (MotionClipTrack) track).findFirst().orElseThrow();
    }

    /// Finds the live control or card, excluding any overlay retained for an exit animation.
    private static Widget tagged(UiRuntime runtime, String tag) {
        return Objects.requireNonNull(runtime.lastHitTestSnapshot()).entries().stream()
                .filter(entry -> tag.equals(entry.widget().testTag())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing live widget " + tag)).widget();
    }

    /// Exercises reflow, immediate removal, clipped expansion and a return trip before the flight settles.
    @Test void declarativeMotion() throws IOException {
        try (var host = new VirtualOutputHost(() -> 0, 1)) {
            OrutoShowcase.runHeadless(host, 5, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    platform.commit();
                    var card = tagged(runtime, "motion-card-1").mountId();
                    platform.click(platform.requireByTestTag("motion-axis"));
                    assertEquals(card, tagged(runtime, "motion-card-1").mountId());
                    assertTrue(Objects.requireNonNull(runtime.lastScene()).compositionTracks().tracks().stream()
                            .anyMatch(track -> track instanceof MotionTransformTrack t
                                    && t.translateY() instanceof ScalarMotion.Spring));
                    platform.advanceTime(Duration.ofSeconds(2));

                    var counter = (TextWidget) tagged(runtime, "motion-live");
                    var initial = counter.text();
                    platform.click(platform.requireByTestTag("motion-add"));
                    var added = tagged(runtime, "motion-card-4");
                    assertNotEquals(initial, counter.text());
                    platform.advanceTime(Duration.ofSeconds(2));
                    platform.click(platform.requireByTestTag("motion-remove"));
                    assertFalse(added.isMounted());
                    assertEquals(initial, counter.text());
                    assertTrue(Objects.requireNonNull(runtime.lastScene()).compositionTracks().tracks().stream()
                            .anyMatch(track -> track instanceof MotionOpacityTrack t && t.opacity().endpointValue() == 0));
                    platform.advanceTime(Duration.ofSeconds(2));

                    platform.click(platform.requireByTestTag("motion-explain"));
                    assertTrue(reveal(runtime).isActiveAt(platform.nowNanos()));
                    platform.advanceTime(Duration.ofSeconds(2));
                    var tile = tagged(runtime, "motion-tile-0");
                    platform.click(platform.requireByTestTag("motion-tile-0"));
                    assertFalse(tile.isMounted());
                    var hero = tagged(runtime, "motion-hero");
                    assertTrue(Objects.requireNonNull(runtime.lastScene()).compositionTracks().tracks().stream()
                            .anyMatch(track -> track instanceof MotionTransformTrack t
                                    && t.scaleX() instanceof ScalarMotion.Spring));
                    platform.advanceTime(Duration.ofMillis(70));
                    platform.click(platform.requireByTestTag("motion-back"));
                    assertFalse(hero.isMounted());
                    assertNotSame(tile, tagged(runtime, "motion-tile-0"));
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }

    /// Clicks a displaced button and reverses both decorators before they can settle.
    @Test void independentComposition() throws IOException {
        try (var host = new VirtualOutputHost(() -> 0, 1)) {
            OrutoShowcase.runHeadless(host, 5, (runtime, resources) -> {
                try (var platform = HeadlessTestPlatform.attach(runtime, resources)) {
                    platform.commit();
                    var scene = Objects.requireNonNull(runtime.lastScene());
                    assertTrue(scene.compositionTracks().tracks().stream().anyMatch(
                            track -> track instanceof MotionTransformTrack t
                                    && t.translateX() instanceof ScalarMotion.Keyframes));
                    var button = platform.requireByTestTag("composition-moving");
                    var hits = Objects.requireNonNull(runtime.lastHitTestSnapshot());
                    var moving = hits.entries().stream().filter(entry -> entry.widget().nodeId() == button.widgetNodeId())
                            .findFirst().orElseThrow();
                    var pose = EvaluatedPose.sample(scene.compositionTracks(), 210_000_000L);
                    runtime.setVisualPoseSupplier(() -> pose);
                    var visual = Objects.requireNonNull(hits.visualBounds(moving.widget(), null, pose));
                    assertFalse(moving.worldBounds().contains(visual.centerX(), visual.centerY()));
                    platform.click(visual.centerX(), visual.centerY());
                    assertNotEquals(button.name(), platform.requireByTestTag("composition-moving").name());

                    var reverse = platform.requireByTestTag("composition-reverse");
                    platform.movePointer(reverse.bounds().centerX(), reverse.bounds().centerY(), PointerKind.MOUSE);
                    assertTrue(Objects.requireNonNull(runtime.lastScene()).compositionTracks().tracks().stream()
                            .anyMatch(track -> track instanceof MotionOpacityTrack));
                    platform.click(reverse);
                    var first = reveal(runtime);
                    platform.advanceTime(Duration.ofMillis(60));
                    platform.click(reverse);
                    var next = reveal(runtime);
                    assertEquals(first.slotId(), next.slotId());
                    assertTrue(first.left().endpointValue() > next.left().endpointValue());
                    assertEquals(first.left().sample(platform.nowNanos()), next.left().sample(platform.nowNanos()), .001f);
                    assertNull(runtime.lastFailure());
                }
            });
        }
    }
}
