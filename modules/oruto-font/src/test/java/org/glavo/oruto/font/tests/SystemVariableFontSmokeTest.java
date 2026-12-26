package org.glavo.oruto.font.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.font.*;
import static org.glavo.oruto.font.TableTag.*;
import static org.glavo.oruto.font.tests.TestFontBuilder.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.lang.foreign.MemorySegment;
import org.junit.jupiter.api.Assumptions;
import static org.glavo.oruto.font.tests.VariableTextLayoutAndRenderTest.*;

/// Exercises real composite, shared tuple and avar data when installed.
@NotNullByDefault
class SystemVariableFontSmokeTest {
    /// Sweeps the installed UI designs without assuming that width always changes with weight.
    @Test void sweep() throws Exception {
        boolean found=false;
        for (var path : java.util.List.of(Path.of(System.getenv().getOrDefault("SystemRoot","C:/Windows"),"Fonts","bahnschrift.ttf"),
                Path.of(System.getenv().getOrDefault("SystemRoot","C:/Windows"),"Fonts","SegUIVar.ttf"),
                Path.of("/usr/share/fonts/truetype/inter-vf/Inter.var.ttf"),
                Path.of("/System/Library/Fonts/SFNS.ttf"))) {
            if (!Files.isRegularFile(path)) continue;
            var face=FontFace.parse(MemorySegment.ofArray(Files.readAllBytes(path)));
            for (var axis : face.variationAxes()) {
                if (!axis.tag().equals(VariationAxis.WGHT)) continue;
                found=true;
                int min=ink(face,shape(face,axis.minValue()));
                int max=ink(face,shape(face,axis.maxValue()));
                assertTrue(max>min && min>0,path.toString());
                assertTrue(ink(face,shape(face,axis.defaultValue()))>0);
            }
        }
        Assumptions.assumeTrue(found,"No installed variable UI font");
    }
}
