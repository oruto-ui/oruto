package org.glavo.oruto.example.launcher;

import java.io.IOException;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.junit.jupiter.api.Assertions.*;

/// End-to-end feature scenarios with virtual clocks and in-memory files.
@NotNullByDefault
final class LauncherFeaturesTest {
    /// Background transfers respect capacity, pause, retry and release the final active clock.
    @Test
    void transferQueue() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            var downloads = s.downloads;
            s.selectSection(LauncherSection.DOWNLOAD);
            session.commit();
            s.updateSettings(d -> d.maxConcurrentDownloads = 2);
            downloads.catalog.subList(0, 4).forEach(downloads::enqueue);
            assertEquals(2, downloads.active());
            downloads.step(1);
            session.commit();
            assertTrue(downloads.rates.size() > 0);
            assertTrue(downloads.tasks.get().getFirst().bytesDone() > 0);
            downloads.control(1, DownloadStage.PAUSED);
            downloads.control(2, DownloadStage.CANCELLED);
            assertEquals(2, downloads.active());
            downloads.control(3, DownloadStage.PAUSED);
            downloads.control(4, DownloadStage.PAUSED);
            assertEquals(0, session.runtime().activeTickers());
            for (int i = 1; i <= 4; i++) downloads.control(i, DownloadStage.QUEUED);
            downloads.step(30);
            session.commit();
            assertTrue(downloads.tasks.get().stream().allMatch(t -> t.stage() == DownloadStage.COMPLETED));
            assertEquals(8, s.instances.get().size());
            assertEquals(0, session.runtime().activeTickers());
        });
    }

    /// World shortcut, tree disclosure, typed validation and independent save points.
    @Test
    void nbtEditing() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            var world = s.library.current().worlds().get(1);
            shell.tools.inspect(world);
            session.commit();
            var view = shell.tools.inspector;
            assertEquals(world.nbtFileId(), view.file.get());
            assertEquals(LauncherSection.TOOLS, s.activeSection.get());
            var doc = view.document();
            var root = doc.root.get();
            assertTrue(root.walk().count() > 120);
            int rows = view.visibleRows();
            var list = root.children().getFirst().children().getLast();
            view.expand(list.id());
            session.commit();
            assertTrue(rows < view.visibleRows());
            view.search.set("DataVersion");
            session.commit();
            assertEquals(3, view.visibleRows());
            view.search.set("");
            session.commit();
            var tag = root.children().getFirst().children().getFirst();
            assertFalse(doc.edit(tag.id(), "1.5"));
            assertTrue(doc.edit(tag.id(), "42"));
            session.commit();
            assertTrue(doc.dirty());
            doc.undo();
            assertEquals(root, doc.root.get());
            doc.redo();
            assertEquals("42", doc.find(tag.id()).orElseThrow().scalarValue());
            doc.save();
            doc.delete(tag.id());
            doc.revert();
            assertTrue(doc.find(tag.id()).isPresent());
            assertFalse(doc.dirty());
            doc.delete(root.children().getFirst().id());
            session.commit();
            assertEquals(1, view.visibleRows());
            view.add(root.id(), "Custom", NBTValueType.INT_ARRAY, "1, 2, 3");
            assertEquals("Custom", doc.root.get().children().getFirst().name());
            session.commit();
            assertEquals(2, view.visibleRows());
            assertFalse(NBTValueType.BYTE.accepts("128"));
            assertFalse(NBTValueType.SHORT.accepts("-32769"));
            assertFalse(NBTValueType.LONG.accepts("9223372036854775808"));
            assertFalse(NBTValueType.INT_ARRAY.accepts("1,"));
            assertFalse(NBTValueType.DOUBLE.accepts("NaN"));
            assertFalse(NBTValueType.FLOAT.accepts("1e99"));
        });
    }

    /// ANSI output, signature recognition, fixes and process lifetime.
    @Test
    void crashRecovery() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            s.startSimulatedLaunch();
            s.stepLaunch(3);
            s.log.step(7);
            s.launchOrConsole();
            session.commit();
            assertTrue(s.log.session.snapshot().text().contains("FPS"));
            s.log.crash(CrashScenario.OUT_OF_MEMORY);
            session.commit();
            assertTrue(s.log.session.snapshot().text().contains("OutOfMemoryError"));
            assertEquals(0, session.runtime().activeTickers());
            assertEquals(CrashScenario.OUT_OF_MEMORY, s.log.diagnose(s.log.failure.get()).fixActionId());
            s.log.fix();
            assertEquals(4096, s.memoryMB());
            s.log.crash(CrashScenario.MISSING_DEPENDENCY);
            s.log.fix();
            assertFalse(s.library.current().mods().get().getFirst().enabled());
            s.log.crash(CrashScenario.OPENGL_CONTEXT);
            s.log.fix();
            assertTrue(s.log.compatibility.get());
            s.stopSimulatedGame();
            session.commit();
            assertEquals(0, session.runtime().activeTickers());
        });
    }

    /// Packaging creates an independent installation and exports only virtual files.
    @Test
    void packageWizard() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            var wizard = new LauncherWizardDialog(shell.ui, false);
            wizard.show();
            session.commit();
            assertFalse(wizard.valid());
            wizard.name.set("Wayfarer");
            wizard.next();
            session.commit();
            wizard.selected.set(java.util.Set.of("mods/shaderbridge", "config/"));
            wizard.next();
            session.commit();
            assertEquals(3, wizard.step.get());
            wizard.execute();
            wizard.advance(2);
            session.commit();
            assertEquals("Wayfarer", s.instance().name());
            assertEquals(1, s.instance().modCount());
            assertEquals(5, s.instances.get().size());
            shell.ui.close();
            session.commit();
            var export = new LauncherWizardDialog(shell.ui, true);
            export.show();
            session.commit();
            export.next();
            export.next();
            export.execute();
            export.advance(2);
            assertEquals(export.bytes(), s.disk.size(export.result.get()));
            assertTrue(export.result.get().endsWith(".mrpack"));
            assertFalse(export.valid());
            shell.ui.close();
            s.startSimulatedLaunch();
            s.stepLaunch(3);
            assertEquals(LaunchPhase.RUNNING, s.launchPhase.get());
            s.stopSimulatedGame();
        });
    }

    /// Resolving dependencies while browsing another installation must not change its inventory.
    @Test
    void installDependency() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var dependency = s.downloads.catalog.stream().filter(item -> item.title().equals("Vertex API")).findFirst().orElseThrow();
            s.downloads.enqueue(dependency);
            s.selectInstance(2);
            s.downloads.step(15);
            assertFalse(s.downloads.installed(dependency));
            assertEquals(82, s.instance().modCount());
            s.selectInstance(1);
            assertTrue(s.downloads.installed(dependency));
            assertTrue(s.library.current().mods().get().stream().noneMatch(mod -> mod.issueKind() == IssueKind.MISSING_DEPENDENCY));
            shell.manager.mods.change(mod -> mod.id().equals(dependency.id()), false, false, true);
            assertFalse(s.downloads.installed(dependency));
            assertTrue(s.library.current().mods().get().stream().anyMatch(mod -> mod.issueKind() == IssueKind.MISSING_DEPENDENCY));
            s.downloads.enqueue(dependency);
            assertEquals(1, s.downloads.active());
        });
    }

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
