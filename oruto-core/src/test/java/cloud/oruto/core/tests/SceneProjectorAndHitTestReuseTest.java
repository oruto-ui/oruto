package cloud.oruto.core.tests;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.component.ContainerWidget;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.*;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.Stack;
import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static cloud.oruto.core.input.EventPhase.*;
import static cloud.oruto.core.input.PointerAction.*;
import static cloud.oruto.core.input.PointerKind.*;
import static org.junit.jupiter.api.Assertions.*;


/// Paint-only publications share immutable geometry while preserving snapshot versions.
@NotNullByDefault
class SceneProjectorAndHitTestReuseTest {
    /// An unchanged subtree keeps its identity until an input or geometry change.
    @Test void paintOnly() {
        var first = new ContainerWidget();
        var second = new ContainerWidget();
        var root = new ContainerWidget().children(first, second);
        try (var ui = new UiRuntime()) {
            ui.configureViewport(new Size(120, 90), 1, Color.TRANSPARENT);
            ui.mount(root);
            ui.commitFrame(0);
            var before = Objects.requireNonNull(ui.lastHitTestSnapshot());
            var group = (cloud.oruto.scene.tree.GroupNode) ui.lastScene().root();
            first.markDirty(cloud.oruto.core.DirtyDomain.PAINT);
            ui.commitFrame(1);
            var after = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertSame(before.entries(), after.entries());
            assertNotEquals(before.commitVersion(), after.commitVersion());
            var next = (cloud.oruto.scene.tree.GroupNode) ui.lastScene().root();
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
