package org.glavo.oruto.example.launcher;

import java.io.IOException;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Software3DRasterizer;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.junit.jupiter.api.Assertions.*;

/// Integration coverage for the launcher's retained pages.
@NotNullByDefault
final class LauncherShellTest {
    /// The public entry point exercises all pages on the CPU presenter.
    @Test
    void smoke() throws IOException {
        LauncherAppMain.main(new String[]{"--platform=headless", "--backend=cpu", "--smoke"});
    }

    /// A suspended dashboard catches up when reactivated.
    @Test
    void navigationAndLaunch() throws IOException {
        LauncherFixture.run(shell -> {
            var store = shell.ui.store;
            var session = store.context.session();
            store.selectInstance(2);
            store.startSimulatedLaunch();
            store.stepLaunch(1);
            assertEquals(LaunchPhase.PREPARING_LIBS, store.launchPhase.get());
            store.stepLaunch(1);
            assertEquals(LaunchPhase.LAUNCHING_JVM, store.launchPhase.get());
            for (var section : LauncherSection.values()) {
                store.selectSection(section);
                session.commit();
            }
            store.stepLaunch(1);
            assertEquals(LaunchPhase.RUNNING, store.launchPhase.get());
            store.stopSimulatedGame();
            store.selectSection(LauncherSection.HOME);
            session.commit();
            assertEquals(2, store.instance().id());
            assertTrue(shell.pages.cachedCount() >= 5);
            assertEquals(0, session.runtime().activeTickers());
        });
    }

    /// Checks every pose and model against real software-rasterized pixels.
    @Test
    void articulatedSkins() {
        var rig = new VoxelCharacterRig3D();
        var raster = new Software3DRasterizer(1);
        var camera = new OrbitCameraController(Vec3.ZERO, 56, 0.3f, 0.1f, 39).camera();
        for (var skin : CharacterSkinPreset.values()) {
            for (var model : ArmModel.values()) {
                for (var pose : CharacterPose.values()) {
                    var scene = rig.buildScene(camera, skin, model, true, true, pose, 0.31f);
                    assertEquals(9, scene.nodes().size());
                    int[] pixels = raster.render(scene, 96, 96);
                    assertTrue(java.util.Arrays.stream(pixels).filter(pixel -> pixel != pixels[0]).count() > 300);
                }
            }
        }
    }

    /// The camera persists while off-screen animation work ceases.
    @Test
    void studioActivity() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            s.selectSection(LauncherSection.ACCOUNTS);
            session.commit();
            assertEquals(0, session.runtime().activeTickers());
            shell.studio.camera.azimuthRad(1);
            shell.studio.setPose(CharacterPose.WALK);
            session.commit();
            assertEquals(1, session.runtime().activeTickers());
            s.selectSection(LauncherSection.HOME);
            session.commit();
            assertEquals(0, session.runtime().activeTickers());
            s.selectSection(LauncherSection.ACCOUNTS);
            session.commit();
            assertEquals(1f, shell.studio.camera.azimuthRad());
            s.updateSettings(d -> d.reducedMotion = true);
            session.commit();
            assertEquals(0, session.runtime().activeTickers());
            s.updateSettings(d -> d.reducedMotion = false);
            session.commit();
            assertEquals(1, session.runtime().activeTickers());
            shell.studio.setPose(CharacterPose.STATIC);
            session.commit();
            assertEquals(0, session.runtime().activeTickers());
            s.addAccount("Pilot", AccountKind.OFFLINE, "");
            assertEquals("Pilot", s.account().name());
            s.removeAccount();
            assertEquals(3, s.accounts.get().size());
        });
    }

    /// Verifies virtual binaries, memory bounds, modal mounting and live locale changes.
    @Test
    void preferences() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            var session = s.context.session();
            s.selectSection(LauncherSection.SETTINGS);
            session.commit();
            s.setMemory(6144);
            assertEquals(6144, s.memoryMB());
            var path = MockLauncherFileSystem.key(LauncherStore.RUNTIMES.get(1).path());
            assertTrue(s.disk.exists(path));
            assertFalse(s.disk.isDirectory(path));
            assertFalse(s.disk.validPath("bad|path", true));
            assertFalse(s.disk.validPath("/Users/player/Downloads/Lanterns.jar", false));
            assertTrue(s.disk.validPath("/opt/jdks/graalvm-25/bin/javaw", false));
            var runtimes = new MockLauncherFileSystem(true);
            assertFalse(runtimes.isWithinRoot(MockLauncherFileSystem.key("/Users/player")));
            assertNull(runtimes.parentOf(runtimes.defaultDirectory()));
            new LauncherSettingsView(shell.ui).browseJava();
            session.commit();
            var nodes = new java.util.ArrayDeque<org.glavo.oruto.core.component.Widget>();
            nodes.add(java.util.Objects.requireNonNull(session.runtime().root()));
            while (!(nodes.getFirst() instanceof org.glavo.oruto.widgets.filechooser.FileChooserWidget)) {
                nodes.addAll(nodes.removeFirst().children());
            }
            var chooser = (org.glavo.oruto.widgets.filechooser.FileChooserWidget) nodes.getFirst();
            chooser.navigateTo(path.getParent());
            var host = (org.glavo.oruto.core.host.VirtualOutputHost) s.context.host();
            long deadline = System.nanoTime() + 5_000_000_000L;
            while (chooser.visibleEntries().stream().noneMatch(entry -> entry.path().equals(path))) {
                assertTrue(System.nanoTime() < deadline, "Waiting for virtual directory");
                host.drainPending();
                session.commit();
            }
            chooser.selectSingle(path);
            chooser.confirm();
            session.commit();
            assertEquals(MockLauncherFileSystem.display(path), s.settings.get().selectedJavaPath());
            s.toggleLanguage();
            session.commit();
            assertEquals("zh", s.messages().locale().getLanguage());
            s.toggleLanguage();
            session.commit();
            assertEquals("en", s.messages().locale().getLanguage());
        });
    }

    /// All design systems retain both color schemes.
    @Test
    void themes() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            for (var family : ThemeFamily.values()) {
                s.applyTheme(family);
                for (var appearance : new ThemeAppearance[]{ThemeAppearance.LIGHT, ThemeAppearance.DARK}) {
                    s.context.setThemeAppearance(appearance);
                    for (var page : LauncherSection.values()) {
                        s.selectSection(page);
                        s.context.session().commit();
                        assertEquals(appearance, s.context.theme().get().appearance());
                    }
                }
            }
        });
    }
}
