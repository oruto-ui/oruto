package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.PointerKind;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.widgets.AvatarShape;
import org.glavo.oruto.widgets.AvatarWidget;
import org.glavo.oruto.widgets.IconButtonShape;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.SplitPaneWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Integration tests verifying {@link org.glavo.oruto.core.input.HitShape} and {@code hitInsets}
/// across real widgets ({@link SplitPaneWidget}, circular {@link IconButtonWidget}, and {@link AvatarWidget}).
@NotNullByDefault
final class HitShapeWidgetIntegrationTest {
    /// SplitPane divider carries non-zero horizontal hitInsets so grabs near the thin line resolve to the divider.
    @Test void splitPaneDividerHasExpandedHitInsets() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(400, 200), 1f, Color.WHITE);
        var split = SplitPaneWidget.horizontal(BoxWidget.create(), BoxWidget.create());
        ui.mount(split);
        ui.commitFrame(1L);
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(hits);

        var divider = split.children().get(1);
        assertNotNull(divider.hitInsets());
        assertTrue(divider.hitInsets().left() >= 4f && divider.hitInsets().right() >= 4f);
        var entry = hits.entry(divider, null);
        assertNotNull(entry);
        assertNotNull(entry.hitInsets());
    }

    /// Circular IconButton and Avatar expose inscribed-circle HitShape passing corner clicks through.
    @Test void circularIconButtonAndAvatarPassThroughCorners() {
        var ui = new UIRuntime();
        ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
        var behind = BoxWidget.create().fixedSize(48f, 48f).hitTestPolicy(HitTestPolicy.OPAQUE);
        var iconBtn = IconButtonWidget.of(StandardIcon.PLUS, "Add", () -> {})
                .shape(IconButtonShape.CIRCLE);
        iconBtn.fixedSize(48f, 48f);
        ui.mount(StackWidget.create().children(behind, iconBtn));
        ui.commitFrame(1L);
        var hits = ui.lastHitTestSnapshot();
        assertNotNull(hits);

        assertSame(iconBtn, hits.hitTest(24f, 24f, PointerKind.MOUSE).widget());
        assertSame(behind, hits.hitTest(2f, 2f, PointerKind.MOUSE).widget(),
                "Corner outside circular IconButton must pass through to lower sibling");

        var avatar = AvatarWidget.of("Oruto").shape(AvatarShape.CIRCLE);
        assertNotNull(avatar.hitShape());
    }
}
