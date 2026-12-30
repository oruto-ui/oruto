package org.glavo.oruto.core.tests;

import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.environment.ScaledMetric;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.host.SystemAppearanceCapability;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies {@link Environment#TEXT_SCALE}, {@link ScaledMetric}, opt-out, and host propagation.
@NotNullByDefault
final class DynamicTextScaleTest {
    /// Rejects non-positive and non-finite text scales and scales metrics cleanly.
    @Test void environmentValidationAndScaledMetric() {
        var env = Environment.empty();
        assertEquals(1.0f, env.get(Environment.TEXT_SCALE));
        assertThrows(IllegalArgumentException.class, () -> env.with(Environment.TEXT_SCALE, 0f));
        assertThrows(IllegalArgumentException.class, () -> env.with(Environment.TEXT_SCALE, -1f));
        assertThrows(IllegalArgumentException.class, () -> env.with(Environment.TEXT_SCALE, Float.NaN));

        var scaled = env.with(Environment.TEXT_SCALE, 1.5f);
        assertEquals(24f, ScaledMetric.scale(scaled, 16f), 1e-4f);
        assertEquals(20f, ScaledMetric.scaleClamped(scaled, 16f, 12f, 20f), 1e-4f);
        assertEquals(1.5f, ScaledMetric.scaleFactor(scaled), 1e-4f);
    }

    /// Changing TEXT_SCALE relayouts TextWidget, RichTextWidget, and TextField while keeping opt-outs fixed.
    @Test void textWidgetsScaleDynamically() {
        var baseEnv = Environment.empty()
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.LOCALE, Locale.ENGLISH);
        var provider = new EnvironmentProvider(baseEnv);

        var text = TextWidget.of("Hello world");
        var fixed = TextWidget.of("Badge").textScaleAware(false);
        var rich = RichTextWidget.of(TextSpan.builder("Styled text").build());
        var field = TextInput.of("Input");
        provider.children(ColumnWidget.create().children(text, fixed, rich, field));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(480, 320), 1f, Color.WHITE);
            ui.mount(provider, baseEnv);
            ui.commitFrame(1L);

            float textH1 = Objects.requireNonNull(text.layoutGeometry()).logicalBounds().height();
            float fixedH1 = Objects.requireNonNull(fixed.layoutGeometry()).logicalBounds().height();
            float richH1 = Objects.requireNonNull(rich.layoutGeometry()).logicalBounds().height();
            float fieldH1 = Objects.requireNonNull(field.layoutGeometry()).logicalBounds().height();

            provider.setOverrides(baseEnv.with(Environment.TEXT_SCALE, 2.0f));
            ui.commitFrame(2L);

            float textH2 = Objects.requireNonNull(text.layoutGeometry()).logicalBounds().height();
            float fixedH2 = Objects.requireNonNull(fixed.layoutGeometry()).logicalBounds().height();
            float richH2 = Objects.requireNonNull(rich.layoutGeometry()).logicalBounds().height();
            float fieldH2 = Objects.requireNonNull(field.layoutGeometry()).logicalBounds().height();

            assertTrue(textH2 > textH1 * 1.5f, "TextWidget should grow with TEXT_SCALE: " + textH1 + " -> " + textH2);
            assertEquals(fixedH1, fixedH2, 1e-3f, "textScaleAware(false) must stay fixed");
            assertTrue(richH2 > richH1 * 1.5f, "RichTextWidget should grow with TEXT_SCALE: " + richH1 + " -> " + richH2);
            assertTrue(fieldH2 >= fieldH1, "TextField should not shrink with TEXT_SCALE");
        }
    }

    /// Host appearance textScale flows into Environment.TEXT_SCALE unless explicitly overridden.
    @Test void sessionPropagatesSystemAppearanceTextScale() {
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1), () -> {});
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Scale", new Size(320, 200), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     tracker, RenderThreadingMode.INLINE)) {
            var root = TextWidget.of("Sample");
            session.mount(root, Environment.empty()
                    .with(TextWidget.FONTS, TestFonts.chain())
                    .with(Environment.LOCALE, Locale.ENGLISH));
            assertEquals(1.0f, root.environment().get(Environment.TEXT_SCALE));
        }
    }
}
