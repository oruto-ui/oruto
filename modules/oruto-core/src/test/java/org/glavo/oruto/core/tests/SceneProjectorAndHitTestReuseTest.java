package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.StackWidget;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.core.input.EventPhase.*;
import static org.glavo.oruto.core.input.PointerAction.*;
import static org.glavo.oruto.core.input.PointerKind.*;
import static org.junit.jupiter.api.Assertions.*;


/// Paint-only publications share immutable geometry while preserving snapshot versions.
@NotNullByDefault
class SceneProjectorAndHitTestReuseTest {
    /// An unchanged subtree keeps its identity until an input or geometry change.
    @Test void paintOnly() {
        var first = new ContainerWidget();
        var second = new ContainerWidget();
        var root = new ContainerWidget().children(first, second);
        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(120, 90), 1, Color.TRANSPARENT);
            ui.mount(root);
            ui.commitFrame(0);
            var before = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var group = (org.glavo.oruto.scene.tree.GroupNode) ui.lastScene().root();
            first.markDirty(org.glavo.oruto.core.DirtyDomain.PAINT);
            ui.commitFrame(1);
            var after = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(before.entries(), after.entries());
            assertNotEquals(before.commitVersion(), after.commitVersion());
            var next = (org.glavo.oruto.scene.tree.GroupNode) ui.lastScene().root();
            assertSame(group.children().get(1), next.children().get(1));
            second.hitTestPolicy(HitTestPolicy.MODAL_BARRIER);
            ui.commitFrame(2);
            assertNotSame(after.entries(), ui.lastHitTestSnapshot().entries());
            second.disabled(true);
            var modal = ui.lastHitTestSnapshot();
            ui.commitFrame(3);
            assertNotSame(modal.entries(), ui.lastHitTestSnapshot().entries());
            var interactive = new ContainerWidget();
            var root2 = new ContainerWidget().children(interactive);
            ui.mount(root2);
            ui.commitFrame(4);
            var beforePointer = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertEquals(HitTestPolicy.PASSTHROUGH,
                    Objects.requireNonNull(beforePointer.entry(interactive, null)).policy());
            interactive.onPointer(AT_TARGET, cx -> {});
            ui.commitFrame(5);
            var afterPointer = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertNotSame(beforePointer.entries(), afterPointer.entries());
            assertEquals(HitTestPolicy.OPAQUE,
                    Objects.requireNonNull(afterPointer.entry(interactive, null)).policy());
        }
    }
}
