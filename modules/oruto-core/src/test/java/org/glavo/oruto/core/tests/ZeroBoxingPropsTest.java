package org.glavo.oruto.core.tests;

import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.spec.BooleanProp;
import org.glavo.oruto.core.spec.DoubleProp;
import org.glavo.oruto.core.spec.FloatProp;
import org.glavo.oruto.core.spec.IntProp;
import org.glavo.oruto.core.spec.Prop;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-boxing static-or-signal property slots.
@NotNullByDefault
final class ZeroBoxingPropsTest {
    /// Lightweight probe widget recording applied property values.
    @NotNullByDefault
    private static final class ProbeWidget extends Widget {
        @Nullable String text;
        int textCalls;
        boolean flag;
        int flagCalls;
        int count;
        int countCalls;
        float ratio;
        int ratioCalls;
        double offset;
        int offsetCalls;
    }

    @Test
    void staticPropsApplyImmediatelyWithZeroSubscriptions() {
        var probe = new ProbeWidget();
        Prop.of("static").apply(probe, v -> { probe.text = v; probe.textCalls++; });
        BooleanProp.of(true).apply(probe, v -> { probe.flag = v; probe.flagCalls++; });
        IntProp.of(42).apply(probe, v -> { probe.count = v; probe.countCalls++; });
        FloatProp.of(1.5f).apply(probe, v -> { probe.ratio = v; probe.ratioCalls++; });
        DoubleProp.of(2.5).apply(probe, v -> { probe.offset = v; probe.offsetCalls++; });

        assertEquals("static", probe.text);
        assertTrue(probe.flag);
        assertEquals(42, probe.count);
        assertEquals(1.5f, probe.ratio);
        assertEquals(2.5, probe.offset);
        assertEquals(1, probe.textCalls);
        assertEquals(1, probe.flagCalls);
        assertEquals(1, probe.countCalls);
        assertEquals(1, probe.ratioCalls);
        assertEquals(1, probe.offsetCalls);
    }

    /// A sleeping branch must apply missed modifier changes before it receives input again.
    @Test
    void disabledModifierCatchesUpWhenBranchResumes() {
        var page = Signal.of(0);
        var disabled = Signal.ofBoolean(false);
        var button = org.glavo.oruto.core.widgets.Box.empty().disabled(disabled).materialize();
        try (var runtime = new UIRuntime()) {
            runtime.mount(org.glavo.oruto.core.widgets.Switch.keepAlive(page,
                    key -> key == 0 ? () -> button : org.glavo.oruto.core.widgets.Box.empty()).materialize());
            runtime.commitFrame(0);
            page.set(1);
            runtime.commitFrame(1);
            disabled.set(true);
            runtime.commitFrame(2);
            page.set(0);
            runtime.commitFrame(3);
            assertTrue(button.isDisabled());
            assertNull(runtime.lastFailure());
        }
    }

    @Test
    void dynamicPropsUpdateDeduplicateAndDisposeOnUnmount() {
        var textSig = Signal.of("a");
        var boolSig = Signal.ofBoolean(false);
        var intSig = Signal.ofInt(1);
        var floatSig = Signal.ofFloat(0.5f);
        var doubleSig = Signal.ofDouble(10.0);

        var probe = new ProbeWidget();
        Prop.bind(textSig).apply(probe, v -> { probe.text = v; probe.textCalls++; });
        BooleanProp.bind(boolSig).apply(probe, v -> { probe.flag = v; probe.flagCalls++; });
        IntProp.bind(intSig).apply(probe, v -> { probe.count = v; probe.countCalls++; });
        FloatProp.bind(floatSig).apply(probe, v -> { probe.ratio = v; probe.ratioCalls++; });
        DoubleProp.bind(doubleSig).apply(probe, v -> { probe.offset = v; probe.offsetCalls++; });

        var runtime = new UIRuntime();
        runtime.mount(probe);
        runtime.commitFrame(0);
        // Initial mount skips redundant apply when seeded value is unchanged.
        assertEquals(1, probe.textCalls);
        assertEquals(1, probe.flagCalls);
        assertEquals(1, probe.countCalls);
        assertEquals(1, probe.ratioCalls);
        assertEquals(1, probe.offsetCalls);

        textSig.set("b");
        boolSig.set(true);
        intSig.set(2);
        floatSig.set(2.0f);
        doubleSig.set(20.0);
        runtime.commitFrame(16_000_000L);

        assertEquals("b", probe.text);
        assertTrue(probe.flag);
        assertEquals(2, probe.count);
        assertEquals(2.0f, probe.ratio);
        assertEquals(20.0, probe.offset);
        assertEquals(2, probe.textCalls);
        assertEquals(2, probe.flagCalls);
        assertEquals(2, probe.countCalls);
        assertEquals(2, probe.ratioCalls);
        assertEquals(2, probe.offsetCalls);

        // Unmount disposes all subscriptions.
        runtime.unmount();
        runtime.commitFrame(32_000_000L);
        var afterCalls = new AtomicInteger(probe.countCalls);
        textSig.set("c");
        boolSig.set(false);
        intSig.set(3);
        floatSig.set(3.0f);
        doubleSig.set(30.0);
        runtime.commitFrame(48_000_000L);
        assertEquals(afterCalls.get(), probe.countCalls);
        assertEquals("b", probe.text);
        runtime.close();
    }
}
