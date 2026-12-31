package org.glavo.oruto.core.tests;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.RangeSlider.Range;
import org.glavo.oruto.core.data.ListDataModel;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.RedactionReason;
import org.glavo.oruto.core.environment.RedactionReasons;
import org.glavo.oruto.core.widgets.AnimatedSize;
import org.glavo.oruto.core.widgets.AnimatedSizeWidget;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.ErrorBoundary;
import org.glavo.oruto.core.widgets.RangeSlider;
import org.glavo.oruto.core.widgets.SliverSpec;
import org.glavo.oruto.core.widgets.SliverViewport;
import org.glavo.oruto.core.widgets.SliverViewportWidget;
import org.glavo.oruto.core.widgets.Stack;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests declarative {@link SliverViewport}, {@link ErrorBoundary}, {@link AnimatedSize},
/// {@link RangeSlider}, and {@link EnvironmentScope#derive}.
@NotNullByDefault
final class DeclarativeCorePrimitivesTest {
    /// Declarative SliverViewport supports header collapse progress, keyed SliverList with ListDeltaSource,
    /// SliverGrid, SliverSection, and SliverBox.
    @Test
    void declarativeSliverViewportSupportsDeltaListAndSections() {
        var model = new ListDataModel<>(List.of("a", "b", "c"));
        var view = (SliverViewportWidget) SliverViewport.vertical(
                SliverSpec.header("hdr", 24, 48, true, true, false, _ -> Box.create().height(48)),
                SliverSpec.box("intro", Box.create().height(20)),
                SliverSpec.section("grp",
                        SliverSpec.pinnedHeader(Box.create().height(16), 16),
                        SliverSpec.list("rows", model, s -> s, (item, _) -> Box.create().height(30), 30f)))
                .overscanExtent(80f)
                .maxRealizationsPerCommit(16)
                .materialize();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            ui.mount(view);
            ui.commitFrame(0L);
            assertEquals(3, view.slivers().size());
            assertEquals(24, view.pinnedHeaderExtent());
            model.appendAll(List.of("d", "e"));
            ui.commitFrame(16_000_000L);
            assertTrue(view.contentExtent() >= 48 + 20 + 16 + 5 * 30 - 1);
            assertNull(ui.lastFailure());
        }
    }

    /// Declarative ErrorBoundary catches child mount failure and renders fallback spec.
    @Test
    void declarativeErrorBoundaryRendersFallback() {
        var captured = new AtomicReference<Throwable>();
        var spec = ErrorBoundary.of(
                org.glavo.oruto.core.component.WidgetSpec.fromFactory(() -> {
                    throw new IllegalStateException("boom");
                }),
                fault -> {
                    captured.set(fault);
                    return Box.create().height(42).testTag("recovered");
                });
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 100), 1f, Color.WHITE);
            ui.mount(spec);
            ui.commitFrame(0L);
            assertNotNull(captured.get());
            assertEquals("boom", captured.get().getMessage());
            assertNull(ui.lastFailure());
        }
    }

    /// Declarative AnimatedSize materializes AnimatedSizeWidget and wraps its child.
    @Test
    void declarativeAnimatedSizeMaterializesWidget() {
        var widget = AnimatedSize.of(Box.create().width(100).height(40))
                .spring(SpringSpec.SNAPPY)
                .materialize();
        assertInstanceOf(AnimatedSizeWidget.class, widget);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 200), 1f, Color.WHITE);
            ui.mount(Stack.of(AnimatedSize.of(Box.create().width(80).height(30))));
            ui.commitFrame(0L);
            assertNull(ui.lastFailure());
        }
    }

    /// Declarative RangeSlider binds unboxed lower and upper ReadableDoubleSignals.
    @Test
    void declarativeRangeSliderBindsUnboxedSignals() {
        var low = Signal.ofDouble(10.0);
        var high = Signal.ofDouble(70.0);
        var observed = new AtomicReference<Range>();
        var widget = (org.glavo.oruto.core.control.RangeSlider) RangeSlider.controlled(
                0, 100, 5, low, high, observed::set).materialize();
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 40), 1f, Color.WHITE);
            ui.mount(widget);
            ui.commitFrame(0L);
            assertEquals(10.0, widget.lower());
            assertEquals(70.0, widget.upper());
            Signal.batch(() -> {
                low.set(20.0);
                high.set(85.0);
            });
            ui.commitFrame(16_000_000L);
            assertEquals(20.0, widget.lower());
            assertEquals(85.0, widget.upper());
        }
    }

    /// EnvironmentScope.derive and builder compose multiple environment overrides onto descendants.
    @Test
    void environmentScopeDeriveAndBuilderComposeOverrides() {
        var observedScale = new AtomicReference<Float>();
        var observedRedaction = new AtomicReference<RedactionReasons>();
        Widget probe = new Widget() {
            @Override
            protected void onMount() {
                observedScale.set(environment().get(Environment.TEXT_SCALE));
                observedRedaction.set(environment().get(Environment.REDACTION_REASONS));
            }
        };
        var spec = EnvironmentScope.builder()
                .textScale(1.5f)
                .redact(RedactionReasons.of(RedactionReason.PRIVACY))
                .build(EnvironmentScope.derive(
                        env -> env.with(Environment.REDUCED_MOTION, true),
                        org.glavo.oruto.core.component.WidgetSpec.fromFactory(() -> probe)));
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(100, 100), 1f, Color.WHITE);
            ui.mount(spec);
            ui.commitFrame(0L);
            assertEquals(1.5f, observedScale.get());
            assertTrue(Objects.requireNonNull(observedRedaction.get()).contains(RedactionReason.PRIVACY));
            assertTrue(probe.environment().get(Environment.REDUCED_MOTION));
        }
    }
}
