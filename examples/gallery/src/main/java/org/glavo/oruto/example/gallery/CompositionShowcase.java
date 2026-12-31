package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.CompositionAnimator;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.SpringTransition;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.composition.CompositionCurve;
import org.glavo.oruto.scene.composition.CompositionRepeat;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.CompositionSpring;
import org.glavo.oruto.scene.composition.MotionTransformTrack;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.SpinnerWidget;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Objects;

/// Separates logical interactions from motion sampled by the presentation backend.
@NotNullByDefault
final class CompositionShowcase extends Component {
    /// Localized copy and active graphics backend.
    private final GalleryState gallery;
    /// Supplies actual successful presentation counts, including repeated scene samples.
    private final WindowHostSession session;
    /// Platform-specific 500 ms stall, only invoked by the stress button.
    private final Runnable blockUiThread;

    /// Connects both browser and desktop versions to their own window.
    CompositionShowcase(GalleryState gallery, WindowHostSession session, Runnable blockUiThread) {
        this.gallery = gallery;
        this.session = session;
        this.blockUiThread = blockUiThread;
    }

    /// Starts a new motion loop and counter lifetime on each visit.
    @Override protected Widget build(BuildContext cx) {
        var m = gallery.messages();
        var stats = Signal.of(readout());
        var moving = movingButton(cx.runtime().deadlines().nowNanos());
        var reveal = revealCard();
        var animator = CompositionAnimator.attach(reveal);
        var folded = Signal.ofBoolean(false);
        var reverse = command(m.grCompReverse(), "composition-reverse", () -> {
            boolean collapse = !folded.peek();
            folded.set(collapse);
            var box = Objects.requireNonNull(reveal.layoutGeometry()).snappedLogicalBounds();
            var target = collapse ? new Rect(box.centerX() - 16, box.y(), 32, box.height()) : box;
            float scale = collapse ? .72f : 1f;
            animator.scaleTo(scale, scale, CompositionSpring.BOUNCY)
                    .clipTo(target, collapse ? 16 : 8, CompositionSpring.BOUNCY);
        });
        var block = command(m.grCompStall(), "composition-stall", () -> {
            blockUiThread.run();
            stats.set(readout());
        });
        if (gallery.interactive && !cx.environment().get(Environment.REDUCED_MOTION)) {
            scheduleSample(moving, stats);
        }
        var counts = GalleryComponents.boundText(gallery.theme, stats::get, 13, 600, false)
                .maxLines(1).materialize();
        counts.testTag("composition-stats");
        var capability = GalleryComponents.boundText(gallery.theme, () -> {
            gallery.backendId.get();
            return session.presentationCapabilities().independentPresentation()
                    ? m.grCompIndependent() : m.grCompInline();
        }, 12, 500, true).maxLines(1).materialize();
        return GalleryComponents.surfaceCard(() -> FlexWidget.create(FlexDirection.BLOCK).gap(14)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(gallery.theme, m.grCompTitle(), m.grCompHelp(),
                                SpinnerWidget::create).materialize(),
                        row(stage(reveal), stage(moving)), row(reverse, block), row(counts, capability)))
                .materialize();
    }

    /// Gives both actions and their examples the same width in each writing direction.
    private static Widget row(Widget left, Widget right) {
        return FlexWidget.create(FlexDirection.INLINE).gap(18).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexLayoutData.grow(1).applyTo(left), FlexLayoutData.grow(1).applyTo(right));
    }

    /// Reserves clearance for position and scale overshoot.
    private Widget stage(Widget child) {
        return GalleryComponents.subtlePanel(gallery.theme, () -> BoxWidget.create().height(48)
                .child(StackWidget.create().alignment(Alignment.CENTER).children(child))).materialize();
    }

    /// Lifts on hover and compresses on press without a UI animation ticker.
    private static Widget command(String text, String tag, Runnable action) {
        var spring = new SpringTransition(SpringSpec.SNAPPY);
        var button = ActionButtonWidget.of(text, action).size(ControlSize.L).variant(ControlVariant.SECONDARY);
        button.testTag(tag);
        button.style(s -> s.transition(StyleKey.SCALE_X, spring).transition(StyleKey.SCALE_Y, spring)
                .transition(StyleKey.TRANSLATE_Y, spring)
                .transition(StyleKey.OPACITY, new TweenTransition(180_000_000L, Easing.EASE_OUT))
                .pseudo(PseudoState.HOVERED, hover -> hover.scale(1.025f).translateY(-3).opacity(.9f))
                .pseudo(PseudoState.PRESSED, press -> press.scale(.94f).translateY(2).opacity(.72f)));
        return button;
    }

    /// A contrasting surface so the animated aperture and its rounded edges remain visible.
    private Widget revealCard() {
        var label = GalleryComponents.text(gallery.theme, gallery.messages().grCompClip(), 14, 600, false)
                .color(Signal.computed(() -> gallery.theme.get().palette().onAccent()))
                .materialize();
        var card = BoxWidget.create().size(192, 40).child(StackWidget.create().alignment(Alignment.CENTER).children(label));
        card.style(s -> s.rounded(8).bind(StyleKey.BACKGROUND,
                () -> Brush.solid(Theme.from(card.environment()).palette().accent())));
        card.testTag("composition-reveal");
        return card;
    }

    /// Samples the same physical spring in both directions with a short dwell for clicking.
    private Widget movingButton(long start) {
        var hits = Signal.ofInt(0);
        var button = ActionButtonWidget.of("", hits::inc).bindLabel(() -> gallery.messages().grCompHits(hits.get()));
        button.testTag("composition-moving");
        var stops = new ArrayList<ScalarMotion.Keyframe>();
        var linear = new CompositionCurve.Linear();
        for (int leg = 0; leg < 2; leg++) {
            float from = leg == 0 ? -64 : 64;
            for (int i = 0; i < 48; i++) {
                float value = CompositionSpring.BOUNCY.evaluatePosition(from, -from, 0, i / 48d);
                stops.add(new ScalarMotion.Keyframe(leg * .5f + i / 120f, value, linear));
            }
            stops.add(new ScalarMotion.Keyframe(leg * .5f + .4f, -from, linear));
        }
        stops.add(new ScalarMotion.Keyframe(1, -64, linear));
        var loop = new ScalarMotion.Keyframes(stops, start, 2_500_000_000L, CompositionRepeat.LOOP);
        button.animateTransform(MotionTransformTrack.translation(CompositionSlot.allocate().id(), loop,
                new ScalarMotion.Constant(0)));
        return button;
    }

    /// Reads the two monotonic host counters together on the UI thread.
    private String readout() {
        return gallery.messages().grCompStats(session.runtime().commitVersion(), session.presentationCount());
    }

    /// Samples once a second while mounted. Offscreen samples never invalidate layout.
    private void scheduleSample(Widget moving, Signal<String> stats) {
        runtime().deadlines().scheduleAfter(mountScope(), Duration.ofSeconds(1), () -> {
            if (environment().get(Environment.REDUCED_MOTION)) return;
            @Nullable var hits = runtime().lastHitTestSnapshot();
            @Nullable var entry = hits == null ? null : hits.entry(moving, null);
            if (entry != null && entry.worldBounds().intersects(entry.clipBounds())) stats.set(readout());
            scheduleSample(moving, stats);
        });
    }
}
