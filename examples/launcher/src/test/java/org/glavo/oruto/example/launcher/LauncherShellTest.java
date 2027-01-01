package org.glavo.oruto.example.launcher;

import java.io.IOException;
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

    /// All design systems retain both color schemes.
    @Test
    void themes() throws IOException {
        LauncherFixture.run(shell -> {
            var s = shell.ui.store;
            for (var family : ThemeFamily.values()) {
                s.applyTheme(family);
                for (var appearance : new ThemeAppearance[]{ThemeAppearance.LIGHT, ThemeAppearance.DARK}) {
                    s.context.setThemeAppearance(appearance);
                    for (var page : new LauncherSection[]{LauncherSection.HOME, LauncherSection.ACCOUNTS, LauncherSection.SETTINGS}) {
                        s.selectSection(page);
                        s.context.session().commit();
                        assertEquals(appearance, s.context.theme().get().appearance());
                    }
                }
            }
        });
    }
}
