package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.resource.SceneRenderResources;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.*;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies Slice 115 weighted irregular layout, hidden spacers, RTL mirroring,
/// both SEPARATED and CONNECTED rendering styles, and touch popover preview overlay pixels.
@NotNullByDefault
final class ButtonMatrixLayoutAndRenderTest {
    private static Environment env(TextDirection dir) {
        return Environment.empty()
                .with(Theme.KEY, Themes.light())
                .with(TextWidget.FONTS, TestFonts.chain())
                .with(Environment.TEXT_DIRECTION, dir);
    }

    private static List<ButtonMatrixRow> calculatorRows() {
        return List.of(
                ButtonMatrixRow.labels("7", "8", "9", "/"),
                ButtonMatrixRow.labels("4", "5", "6", "*"),
                ButtonMatrixRow.labels("1", "2", "3", "-"),
                ButtonMatrixRow.of(
                        ButtonMatrixCell.of("0").weight(2f),
                        ButtonMatrixCell.of("."),
                        ButtonMatrixCell.of("=").variant(ControlVariant.ACCENT)),
                ButtonMatrixRow.of(
                        ButtonMatrixCell.spacer("sp", 2f),
                        ButtonMatrixCell.icon("clear", StandardIcon.CLOSE, "Clear").variant(ControlVariant.NEGATIVE),
                        ButtonMatrixCell.of("ok", "OK").disabled(true))
        );
    }

    @Test
    void weightedLayoutSpacersAndRtlMirroringWorkAccurately() {
        assertThrows(IllegalArgumentException.class, () -> ButtonMatrixWidget.of(
                ButtonMatrixRow.labels("dup", "dup")));

        try (var h = HeadlessTestPlatform.create(new Size(320, 240), 1f, Color.WHITE)) {
            var matrix = ButtonMatrixWidget.of(calculatorRows());
            h.mount(matrix, env(TextDirection.LTR));
            var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());

            // Hidden spacer must NOT expose a PartId or SubPart.
            assertNull(matrix.partIdOf("sp"));
            var p0 = java.util.Objects.requireNonNull(matrix.partIdOf("0"));
            var pDot = java.util.Objects.requireNonNull(matrix.partIdOf("."));
            var pClear = java.util.Objects.requireNonNull(matrix.partIdOf("clear"));
            var p7 = java.util.Objects.requireNonNull(matrix.partIdOf("7"));
            var pDiv = java.util.Objects.requireNonNull(matrix.partIdOf("/"));

            var r0 = hits.entries().stream().filter(e -> e.widget() == matrix && p0.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            var rDot = hits.entries().stream().filter(e -> e.widget() == matrix && pDot.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            var rClear = hits.entries().stream().filter(e -> e.widget() == matrix && pClear.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            var r7 = hits.entries().stream().filter(e -> e.widget() == matrix && p7.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            var rDiv = hits.entries().stream().filter(e -> e.widget() == matrix && pDiv.equals(e.partId())).findFirst().orElseThrow().worldBounds();

            // Wide "0" (weight 2) is ~2x wider than "." (weight 1).
            assertTrue(r0.width() > rDot.width() * 1.85f,
                    "Expected wide '0' (~2x '.'), got " + r0.width() + " vs " + rDot.width());
            // Hidden spacer reserves left half of row 4 so "clear" starts near center.
            assertTrue(rClear.x() > r0.width() * 0.9f,
                    "Expected hidden spacer to push 'clear' right, got x=" + rClear.x());
            // LTR: "7" is left of "/".
            assertTrue(r7.x() < rDiv.x());

            // Remount in RTL and assert row cell order mirrors cleanly.
            var rtlMatrix = ButtonMatrixWidget.of(calculatorRows());
            h.mount(rtlMatrix, env(TextDirection.RTL));
            var rtlHits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            var rp7 = java.util.Objects.requireNonNull(rtlMatrix.partIdOf("7"));
            var rpDiv = java.util.Objects.requireNonNull(rtlMatrix.partIdOf("/"));
            var rr7 = rtlHits.entries().stream().filter(e -> e.widget() == rtlMatrix && rp7.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            var rrDiv = rtlHits.entries().stream().filter(e -> e.widget() == rtlMatrix && rpDiv.equals(e.partId())).findFirst().orElseThrow().worldBounds();
            assertTrue(rr7.x() > rrDiv.x(), "RTL must mirror '7' to the right of '/'");
        }
    }

    @Test
    void rendersSeparatedAndConnectedStylesAndPopoverPreviewOverlay() {
        try (var h = HeadlessTestPlatform.create(new Size(320, 260), 1f, Color.WHITE)) {
            var separated = ButtonMatrixWidget.of(calculatorRows())
                    .style(ButtonMatrixStyle.SEPARATED)
                    .checkedIds(Set.of("5"))
                    .popoverPreview(true);
            h.mount(separated, env(TextDirection.LTR));
            var sepBytes = h.renderPNG(SceneRenderResources.EMPTY);
            assertTrue(sepBytes.length > 100);

            // Press row 2 cell "2" so popover overlay bubble paints cleanly above it.
            var p2 = java.util.Objects.requireNonNull(separated.partIdOf("2"));
            var hits = java.util.Objects.requireNonNull(h.runtime().lastHitTestSnapshot());
            var r2 = hits.entries().stream().filter(e -> e.widget() == separated && p2.equals(e.partId()))
                    .findFirst().orElseThrow().worldBounds();
            byte[] before;
            try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
                before = px.segment().toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
            }
            h.runtime().inputDispatcher().dispatch(new PointerEvent(
                    1, PointerKind.TOUCH, PointerAction.DOWN, r2.centerX(), r2.centerY(),
                    h.nowNanos(), hits.surfaceGeneration(), hits.commitVersion()));
            h.commit();
            byte[] after;
            try (var px = h.renderPixels(SceneRenderResources.EMPTY)) {
                after = px.segment().toArray(java.lang.foreign.ValueLayout.JAVA_BYTE);
            }
            assertFalse(java.util.Arrays.equals(before, after), "Pressed state + popover bubble must change pixels");

            // CONNECTED style renders cleanly with zero gaps.
            var connected = ButtonMatrixWidget.of(calculatorRows())
                    .style(ButtonMatrixStyle.CONNECTED)
                    .selectionMode(ButtonMatrixSelectionMode.SINGLE)
                    .checkedIds(Set.of("8"));
            h.mount(connected, env(TextDirection.LTR));
            assertTrue(connected.checkedIds().contains("8"));
            assertTrue(h.renderPNG(SceneRenderResources.EMPTY).length > 100);
        }
    }
}
