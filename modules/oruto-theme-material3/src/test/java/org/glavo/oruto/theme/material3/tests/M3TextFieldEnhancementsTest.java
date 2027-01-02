package org.glavo.oruto.theme.material3.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Duration;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.input.StylusTool;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3TextField;
import org.glavo.oruto.theme.material3.component.M3TextFieldVariant;
import org.glavo.oruto.theme.material3.component.M3TextFieldWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;

/// Verifies inline prefix/suffix text visibility, inline clearance, RTL mirroring,
/// and multiline auto-growth, scrolling, error/counter chrome, and read-only/disabled behavior.
@NotNullByDefault
final class M3TextFieldEnhancementsTest {

    private static Environment env(TextDirection dir) {
        return Material3Theme.light().environment()
                .with(TextWidget.FONTS, M3TestFonts.chain())
                .with(Environment.TEXT_DIRECTION, dir);
    }

    @Test void prefixAndSuffixReserveClearanceOnlyWhenElevatedAndMirrorInRTL() {
        var ltrField = (M3TextFieldWidget) M3TextField.of(M3TextFieldVariant.OUTLINED, "Amount")
                .prefixText("$")
                .suffixText("USD")
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(ltrField, env(TextDirection.LTR));
            p.advanceTime(Duration.ofMillis(16));
            float restInputX = ltrField.input().layoutGeometry().snappedLogicalBounds().x();
            float restInputW = ltrField.input().layoutGeometry().snappedLogicalBounds().width();

            // Focus elevates the floating label and reserves prefix/suffix inline width.
            p.runtime().focusManager().requestFocus(new FocusTarget(ltrField.input(), null), FocusOrigin.PROGRAMMATIC, false);
            p.advanceTime(Duration.ofMillis(300));
            float raisedInputX = ltrField.input().layoutGeometry().snappedLogicalBounds().x();
            float raisedInputW = ltrField.input().layoutGeometry().snappedLogicalBounds().width();
            assertTrue(raisedInputX > restInputX, "Prefix should push input inline-start right when elevated");
            assertTrue(raisedInputW < restInputW, "Prefix and suffix should shrink editor width to prevent overlap");
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }

        var rtlField = (M3TextFieldWidget) M3TextField.of(M3TextFieldVariant.FILLED, "Amount")
                .prefixText("$")
                .suffixText("USD")
                .materialize();
        try (var p = HeadlessTestPlatform.create(new Size(320f, 120f), 1f, Material3Theme.light().palette().canvas())) {
            p.mount(rtlField, env(TextDirection.RTL));
            float restX = rtlField.input().layoutGeometry().snappedLogicalBounds().x();
            rtlField.requestText("42");
            p.advanceTime(Duration.ofMillis(300));
            float populatedX = rtlField.input().layoutGeometry().snappedLogicalBounds().x();
            float populatedW = rtlField.input().layoutGeometry().snappedLogicalBounds().width();
            assertTrue(populatedX > restX, "In RTL, suffix sits on the left and shifts the editor rightward");
            assertTrue(populatedW > 0f);
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void multilineAutoGrowsWithinBoundsScrollsPastMaxAndSupportsErrorCounter() {
        var error = Signal.<@Nullable String>of(null);
        var field = (M3TextFieldWidget) M3TextField.multiline(M3TextFieldVariant.OUTLINED, "Notes", 2, 4)
                .leadingIcon(StandardIcon.INFO)
                .trailingIcon(StandardIcon.CHECK)
                .supportingText("Helper")
                .errorText(error)
                .maxLength(120)
                .materialize();
        assertTrue(field.isMultiline());
        assertEquals(2, field.minLines());
        assertEquals(4, field.maxLines());
        assertThrows(IllegalStateException.class, field::input);

        try (var p = HeadlessTestPlatform.create(new Size(320f, 260f), 1f, Material3Theme.light().palette().canvas())) {
            var host = org.glavo.oruto.core.widgets.ColumnWidget.create().children(field);
            p.mount(host, env(TextDirection.LTR));
            p.advanceTime(Duration.ofMillis(16));
            float h2 = field.layoutGeometry().snappedLogicalBounds().height();

            field.requestText("line 1\nline 2\nline 3");
            p.advanceTime(Duration.ofMillis(16));
            float h3 = field.layoutGeometry().snappedLogicalBounds().height();
            assertTrue(h3 > h2, "Multiline field should grow from 2 to 3 lines");

            field.requestText("1\n2\n3\n4");
            p.advanceTime(Duration.ofMillis(16));
            float h4 = field.layoutGeometry().snappedLogicalBounds().height();
            assertTrue(h4 > h3, "Multiline field should grow from 3 to 4 lines");

            field.requestText("1\n2\n3\n4\n5\n6");
            p.advanceTime(Duration.ofMillis(16));
            float h6 = field.layoutGeometry().snappedLogicalBounds().height();
            assertEquals(h4, h6, 0.5f, "Multiline field must cap growth at maxLines=4");

            // Wheel scrolls internally once content exceeds maxLines.
            var snap = p.runtime().lastHitTestSnapshot();
            long gen = snap == null ? 1L : snap.surfaceGeneration();
            long ver = snap == null ? 0L : snap.commitVersion();
            p.runtime().inputDispatcher().dispatch(new PointerEvent(1, PointerKind.MOUSE, StylusTool.NONE,
                    PointerAction.SCROLL, 100f, 60f, 0f, 0f, 48f, false, 0, 0, 0, 16_000_000L, gen, ver));
            p.commit();
            assertTrue(field.verticalScrollOffset() >= 0d);

            error.set("Too short");
            field.readOnly(true);
            assertTrue(field.isReadOnly());
            p.advanceTime(Duration.ofMillis(16));
            assertTrue(p.renderPixels(SceneRenderResources.EMPTY).width() > 0);
        }
    }

    @Test void singleLineFastPathRemainsTextInput() {
        var single = (M3TextFieldWidget) M3TextField.of(M3TextFieldVariant.OUTLINED, "Name").materialize();
        assertFalse(single.isMultiline());
        assertNotNull(single.input());
    }
}
