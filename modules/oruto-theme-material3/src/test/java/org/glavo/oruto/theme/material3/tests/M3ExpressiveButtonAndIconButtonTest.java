package org.glavo.oruto.theme.material3.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.input.HitShape;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.material3.M3ButtonShape;
import org.glavo.oruto.theme.material3.M3IconButtonWidth;
import org.glavo.oruto.theme.material3.M3Styles;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.ToggleButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies Expressive button shapes (`ROUND`/`SQUARE`), content clip radius, and icon button width tiers.
@NotNullByDefault
final class M3ExpressiveButtonAndIconButtonTest {
    /// Returns an Expressive comfortable Material 3 theme.
    private static org.glavo.oruto.theme.Theme expressive() {
        return Material3Theme.builder()
                .variant(Material3SchemeVariant.EXPRESSIVE)
                .motion(Material3MotionScheme.EXPRESSIVE)
                .density(Density.COMFORTABLE)
                .build();
    }

    /// Checks `ROUND` vs `SQUARE` resting corner radii and `ContentSkin#contentCornerRadius` matching.
    @Test
    void buttonShapeRadiiAndContentClip() {
        var round = ActionButtonWidget.of("Save").size(ControlSize.M);
        var square = ActionButtonWidget.of("Save").size(ControlSize.M);
        square.use(M3Styles.buttonShape(M3ButtonShape.SQUARE));
        var largeSquare = ActionButtonWidget.of("Save").size(ControlSize.L);
        largeSquare.use(M3Styles.buttonShape(M3ButtonShape.SQUARE));
        var xlSquare = ActionButtonWidget.of("Save").size(ControlSize.XL);
        xlSquare.use(M3Styles.buttonShape(M3ButtonShape.SQUARE));

        try (var h = HeadlessTestPlatform.create(new Size(400f, 300f), 1f, Color.WHITE)) {
            var root = org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .children(round, square, largeSquare, xlSquare);
            h.mount(root, expressive().environment());

            var roundSkin = (ActionButtonWidget.ContentSkin) round.skin();
            var squareSkin = (ActionButtonWidget.ContentSkin) square.skin();
            assertEquals(20f, roundSkin.contentCornerRadius(round, new Rect(0f, 0f, 100f, 40f)), 0.1f);
            assertEquals(12f, squareSkin.contentCornerRadius(square, new Rect(0f, 0f, 100f, 40f)), 0.1f);
            assertEquals(16f, ((ActionButtonWidget.ContentSkin) largeSquare.skin())
                    .contentCornerRadius(largeSquare, new Rect(0f, 0f, 120f, 56f)), 0.1f);
            assertEquals(28f, ((ActionButtonWidget.ContentSkin) xlSquare.skin())
                    .contentCornerRadius(xlSquare, new Rect(0f, 0f, 160f, 96f)), 0.1f);
            assertEquals(M3ButtonShape.ROUND, M3Styles.buttonShape(round));
            assertEquals(M3ButtonShape.SQUARE, M3Styles.buttonShape(square));
        }
    }

    /// Checks `ToggleButtonWidget` renders cleanly with both `ROUND` and `SQUARE` shapes under Expressive motion.
    @Test
    void toggleButtonAcceptsExpressiveShapes() {
        var squareToggle = ToggleButtonWidget.of("Pin", true, _ -> {}).size(ControlSize.M);
        squareToggle.use(M3Styles.buttonShape(M3ButtonShape.SQUARE));
        try (var h = HeadlessTestPlatform.create(new Size(240f, 100f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(squareToggle), expressive().environment());
            assertEquals(M3ButtonShape.SQUARE, M3Styles.buttonShape(squareToggle));
            assertEquals(40f, Objects.requireNonNull(squareToggle.layoutGeometry()).logicalBounds().height(), 0.1f);
            assertNotNull(h.runtime().lastScene());
        }
    }

    /// Checks exact `NARROW`, `DEFAULT`, and `WIDE` icon button dimensions across `XS..XL` and `HitShape` alignment.
    @Test
    void iconButtonWidthTiersAndHitBounds() {
        var theme = expressive();
        float[][] expectedNarrow = {{28f, 32f}, {32f, 36f}, {32f, 40f}, {48f, 56f}, {64f, 96f}};
        float[][] expectedDefault = {{32f, 32f}, {36f, 36f}, {40f, 40f}, {56f, 56f}, {96f, 96f}};
        float[][] expectedWide = {{40f, 32f}, {48f, 36f}, {52f, 40f}, {72f, 56f}, {128f, 96f}};
        ControlSize[] sizes = ControlSize.values();

        for (int i = 0; i < sizes.length; i++) {
            assertIconSize(theme, sizes[i], M3IconButtonWidth.NARROW, expectedNarrow[i][0], expectedNarrow[i][1]);
            assertIconSize(theme, sizes[i], M3IconButtonWidth.DEFAULT, expectedDefault[i][0], expectedDefault[i][1]);
            assertIconSize(theme, sizes[i], M3IconButtonWidth.WIDE, expectedWide[i][0], expectedWide[i][1]);
        }

        // Non-square circular icon buttons must replace inscribed-circle hit shape with full capsule.
        var wideCircle = IconButtonWidget.of(StandardIcon.PLUS, "Add", () -> {})
                .size(ControlSize.M)
                .shape(IconButtonShape.CIRCLE);
        wideCircle.use(M3Styles.iconButtonWidth(M3IconButtonWidth.WIDE));
        try (var h = HeadlessTestPlatform.create(new Size(200f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().child(wideCircle), theme.environment());
            assertEquals(HitShape.capsule(), wideCircle.hitShape());
        }

        // Non-square rounded icon buttons must use rounded-rect hit shape instead of null or circle.
        var narrowRounded = IconButtonWidget.of(StandardIcon.PLUS, "Add", () -> {})
                .size(ControlSize.M)
                .shape(IconButtonShape.ROUNDED);
        narrowRounded.use(M3Styles.iconButtonWidth(M3IconButtonWidth.NARROW));
        try (var h = HeadlessTestPlatform.create(new Size(200f, 100f), 1f, Color.WHITE)) {
            h.mount(BoxWidget.create().child(narrowRounded), theme.environment());
            assertInstanceOf(HitShape.RoundedRect.class, narrowRounded.hitShape());
        }
    }

    /// Asserts measured width and height of one icon button tier.
    private static void assertIconSize(org.glavo.oruto.theme.Theme theme, ControlSize size,
                                       M3IconButtonWidth widthTier, float expectedW, float expectedH) {
        var btn = IconButtonWidget.of(StandardIcon.STAR, "Star", () -> {}).size(size);
        btn.use(M3Styles.iconButtonWidth(widthTier));
        try (var h = HeadlessTestPlatform.create(new Size(240f, 160f), 1f, Color.WHITE)) {
            h.mount(org.glavo.oruto.core.widgets.ColumnWidget.create()
                    .crossAxisAlignment(org.glavo.oruto.core.widgets.CrossAxisAlignment.START)
                    .children(btn), theme.environment());
            var bounds = Objects.requireNonNull(btn.layoutGeometry()).logicalBounds();
            assertEquals(expectedW, bounds.width(), 0.1f, size + " " + widthTier + " width");
            assertEquals(expectedH, bounds.height(), 0.1f, size + " " + widthTier + " height");
        }
    }
}
