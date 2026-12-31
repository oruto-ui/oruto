package org.glavo.oruto.core.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.animation.SpringDriver;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies convergence, velocity-preserving retargeting, reduced motion, and zero-idle detachment for {@link SpringDriver}.
@NotNullByDefault
final class SpringDriverTest {
    /// Animates smoothly to target and detaches its ticker once settled.
    @Test
    void convergesAndDetachesWhenSettled() {
        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            var box = BoxWidget.create().size(40f, 40f);
            host.mount(box);
            var driver = new SpringDriver(DirtyDomain.PAINT);
            driver.snap(0f);
            driver.animateTo(box, 100f, SpringSpec.SNAPPY);
            assertTrue(driver.isRunning());
            assertTrue(host.runtime().hasPendingWork());

            for (int i = 0; i < 120 && driver.isRunning(); i++) {
                host.advanceTime(java.time.Duration.ofMillis(16));
            }
            host.commit();
            assertFalse(driver.isRunning());
            assertEquals(100f, driver.value(), 0.001f);
            assertEquals(0f, driver.velocity(), 0.001f);
            assertFalse(host.runtime().hasPendingWork());
        }
    }

    /// Retargeting mid-flight preserves momentum instead of resetting velocity to zero.
    @Test
    void retargetingPreservesVelocity() {
        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            var box = BoxWidget.create().size(40f, 40f);
            host.mount(box);
            var driver = new SpringDriver(DirtyDomain.PAINT);
            driver.snap(0f);
            driver.animateTo(box, 100f, SpringSpec.SMOOTH);
            host.advanceTime(java.time.Duration.ofMillis(16));
            host.advanceTime(java.time.Duration.ofMillis(16));
            float velBefore = driver.velocity();
            assertTrue(velBefore > 0f);
            driver.animateTo(box, -50f, SpringSpec.SMOOTH);
            assertEquals(velBefore, driver.velocity(), 0.001f);
            assertTrue(driver.isRunning());
        }
    }

    /// Reduced motion snaps instantaneously without scheduling any animation frames.
    @Test
    void reducedMotionSnapsImmediately() {
        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            var box = BoxWidget.create().size(40f, 40f);
            host.mount(box, Environment.empty().with(Environment.REDUCED_MOTION, true));
            var driver = new SpringDriver(DirtyDomain.PAINT);
            driver.snap(10f);
            assertEquals(75f, driver.animateTo(box, 75f, SpringSpec.BOUNCY));
            assertFalse(driver.isRunning());
            assertEquals(0f, driver.velocity());
        }
    }

    /// Detaching or unmounting clears running state and stops pending ticks.
    @Test
    void stopsOnDetach() {
        try (var host = HeadlessTestPlatform.create(new Size(120, 80), 1f, Color.WHITE)) {
            var box = BoxWidget.create().size(40f, 40f);
            host.mount(box);
            var driver = new SpringDriver(DirtyDomain.PAINT);
            driver.snap(0f);
            driver.animateTo(box, 200f, SpringSpec.SMOOTH);
            assertTrue(driver.isRunning());
            driver.detach();
            assertFalse(driver.isRunning());
            assertFalse(host.runtime().hasPendingWork());
        }
    }
}
