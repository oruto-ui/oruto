package org.glavo.oruto.example.launcher;

import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end feature scenarios with virtual clocks and in-memory files.
@NotNullByDefault
final class LauncherFeaturesTest {
    /// Virtual rows, filter composition, sort order, bulk changes and isolation.
    @Test
    void manifests() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            var view = shell.manager.mods;
            s.selectSection(LauncherSection.INSTANCES);
            session.commit();
            assertEquals(256, view.proxy.viewSize());
            view.proxy.search("ShaderBridge");
            session.commit();
            assertEquals(1, view.proxy.viewSize());
            view.proxy.search("");
            view.filter(ModManagerView.Filter.UPDATES, "*");
            session.commit();
            assertTrue(view.proxy.viewSize() > 0 && view.proxy.viewSize() < 256);
            assertTrue(view.proxy.items().stream().allMatch(mod -> mod.issueKind() == IssueKind.OUTDATED));
            view.filter(ModManagerView.Filter.ALL, "*");
            view.proxy.sortBy(java.util.Comparator.comparingLong(ModEntry::fileSizeBytes).reversed());
            session.commit();
            var first = view.proxy.items().getFirst();
            assertTrue(first.fileSizeBytes() > view.proxy.items().getLast().fileSizeBytes());
            view.change(first::equals, !first.enabled(), false, false);
            session.commit();
            assertNotEquals(first.enabled(), view.proxy.items().getFirst().enabled());
            view.install("/Users/player/Downloads/Lanterns.jar");
            session.commit();
            assertEquals(257, s.instance().modCount());
            s.selectInstance(2);
            session.commit();
            assertEquals(82, view.proxy.viewSize());
            for (int i = 1; i < 5; i++) {
                shell.manager.tab.set(i);
                session.commit();
            }
        });
    }
}
