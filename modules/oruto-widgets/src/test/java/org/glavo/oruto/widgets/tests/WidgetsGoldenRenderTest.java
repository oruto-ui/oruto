package org.glavo.oruto.widgets.tests;

import static java.lang.foreign.ValueLayout.*;
import static org.junit.jupiter.api.Assertions.*;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.image.*;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import java.lang.foreign.MemorySegment;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Headless gallery covering the same control families in both color schemes.
@NotNullByDefault
final class WidgetsGoldenRenderTest {
    /// Solid controls and vector symbols must survive the PNG round trip.
    @Test
    void gallery() {
        double light = render(Themes.light());
        double dark = render(Themes.dark());
        assertTrue(light - dark > 100, () -> "Mean channel values " + light + " and " + dark);
    }

    /// Renders a deterministic snapshot with motion held at its accessible static state.
    private static double render(Theme theme) {
        var icons = Arrays.stream(StandardIcon.values()).map(IconWidget::of).toArray(Widget[]::new);
        var dialog = DialogWidget.of("Save", CheckboxWidget.of("Remember", CheckState.CHECKED));
        var controls = ColumnWidget.create().gap(14).children(
                TitlebarWidget.of("Gallery").fixedSize(580, 40),
                RowWidget.create().gap(8).children(icons),
                RowWidget.create().gap(16).children(ActionButtonWidget.of("Save", dialog::open).leadingIcon(StandardIcon.CHECK),
                        CheckboxWidget.of("Sync", CheckState.INDETERMINATE), ToggleSwitchWidget.of("Online", true),
                        RadioGroupWidget.of(List.of(new RadioOption<>(0, "A", false), new RadioOption<>(1, "B", false)), 1)),
                RowWidget.create().gap(14).children(ProgressBarWidget.of(.6f), SpinnerWidget.create()),
                TabsWidget.of(List.of(TabItem.of(0, "First", () -> ProgressBarWidget.of(.3f)),
                        TabItem.of(1, "Second", SpinnerWidget::create)), 0),
                RowWidget.create().gap(16).children(ComboBoxWidget.of(List.of("A", "B"), "A"),
                        MenuWidget.of("Edit", List.of(MenuItem.of("Save", dialog::open)))));
        var background = BoxWidget.create().size(640, 440).child(controls)
                .style(s -> s.bg(theme.palette().canvas()).paddingBlock(20).paddingInline(20));
        try (var app = HeadlessTestPlatform.create(new Size(640, 440), 1, Color.TRANSPARENT)) {
            app.mount(StackWidget.create().children(background, dialog), Environment.empty().with(Theme.KEY, theme)
                    .with(Environment.REDUCED_MOTION, true));
            assertNull(app.runtime().lastFailure());
            double mean;
            try (var pixels = app.renderPixels(SceneRenderResources.EMPTY);
                 var png = ImageCodecRegistry.createDefault().decode(MemorySegment.ofArray(app.renderPNG(SceneRenderResources.EMPTY)),
                         DecodeOptions.builder().preferredPixelFormat(PixelFormat.RGBA8_UNORM).build())) {
                assertEquals(-1, png.segment().mismatch(pixels.segment()));
                int different = 0;
                long sum = 0;
                int first = pixels.segment().get(JAVA_INT_UNALIGNED, 0);
                for (long i = 0; i < pixels.byteSize(); i += 4) {
                    if (pixels.segment().get(JAVA_INT_UNALIGNED, i) != first) different++;
                    for (int j = 0; j < 3; j++) sum += pixels.segment().get(JAVA_BYTE, i + j) & 255;
                }
                assertTrue(different > 2000);
                mean = sum / (3d * pixels.width() * pixels.height());
            }
            app.runtime().runEventBatch(dialog::open);
            app.commit();
            assertNotNull(app.findByRoleAndName(SemanticRole.DIALOG, "Save"));
            assertTrue(app.renderPNG(SceneRenderResources.EMPTY).length > 1000);
            return mean;
        }
    }
}
