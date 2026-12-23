package cloud.oruto.font.tests;

import org.jetbrains.annotations.*;
import cloud.oruto.font.*;
import static cloud.oruto.font.TableTag.*;
import static cloud.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.resource.FontResourceId;
import cloud.oruto.core.UiRuntime;
import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.style.*;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.text.*;
import java.util.Objects;

/// Virtual frame times drive variable text through the real layout cache.
@NotNullByDefault
class AnimatedFontWeightTest {
    /// Verifies the midpoint is laid out, not merely painted.
    @Test void animatedLayout() {
        var fonts=FontFallbackChain.of(new FontEntry(new FontResourceId(1),TrueTypeGvarAndIupTest.iup()));
        var label=TextWidget.of("A").fonts(fonts);
        label.style(s -> s.fontWeight(400));
        try (var runtime=new UiRuntime()) {
            runtime.configureViewport(new Size(240,100),1,Color.WHITE);
            runtime.mount(label,Environment.empty());
            runtime.commitFrame(0);
            runtime.runEventBatch(() -> label.style(s -> s.fontWeight(800)
                    .transition(StyleKey.FONT_WEIGHT,new TweenTransition(100,Easing.LINEAR))));
            runtime.commitFrame(1);
            for (int i=1;i<=2;i++) {
                runtime.commitFrame(1+i*50L);
                assertEquals(400+200*i,label.presented(StyleKey.FONT_WEIGHT));
                var run=Objects.requireNonNull(label.lastLayoutResult()).glyphRuns().getFirst();
                assertEquals(i/2f,run.variations().coordFloat(0));
            }
        }
    }
}
