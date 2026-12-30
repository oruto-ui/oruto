package org.glavo.oruto.platform.sdl3.tests;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Tests explicit and platform loader search orders.
@NotNullByDefault
class SDL3LibraryResolverTest {
    /// Stops at an explicit override even if it is missing.
    @Test void explicit(@TempDir Path root) throws Exception {
        var dll = Files.createFile(root.resolve("SDL3.dll"));
        var other = Files.createFile(root.resolve("custom.dll"));
        String dir = root.toString(), file = dll.toString(), prop = other.toString();
        assertEquals(file, SDL3LibraryResolver.candidates("Windows", dir, prop, prop, null).getFirst());
        assertEquals(prop, SDL3LibraryResolver.candidates("Windows", null, prop, file, null).getFirst());
        assertEquals(file, SDL3LibraryResolver.candidates("Windows", null, null, file, null).getFirst());
        assertTrue(SDL3LibraryResolver.candidates("Windows", file + ".missing", prop, file, root).isEmpty());
    }

    /// Prefers the executable directory and platform ABI names.
    @Test void platforms(@TempDir Path root) {
        for (String os : new String[]{"Windows", "Mac OS X", "Haiku", "Linux"}) {
            String name = os.equals("Windows") ? "SDL3.dll" : os.startsWith("Mac") ? "libSDL3.0.dylib" : "libSDL3.so.0";
            var paths = SDL3LibraryResolver.candidates(os, null, null, null, root);
            assertEquals(root.resolve(name).toString(), paths.getFirst());
            assertTrue(paths.contains(name));
            if (os.equals("Haiku")) assertTrue(paths.contains(Path.of("/boot/system/lib", name).toString()));
        }
    }
}
