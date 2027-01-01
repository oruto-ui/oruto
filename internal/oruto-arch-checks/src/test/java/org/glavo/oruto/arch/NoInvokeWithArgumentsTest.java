package org.glavo.oruto.arch;

import java.io.File;
import java.io.IOException;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeElement;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.instruction.InvokeInstruction;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies compiled FFM bytecode never uses {@code MethodHandle.invokeWithArguments} or inline uncached downcalls.
@NotNullByDefault
final class NoInvokeWithArgumentsTest {
    /// Scans compiled classes from every module in {@code oruto.backends} and {@code oruto.abi}.
    @Test void nativeDispatch() throws IOException {
        var dirs = new ArrayList<Path>();
        for (String prop : List.of("oruto.backends", "oruto.abi")) {
            String value = System.getProperty(prop, "");
            assertFalse(value.isBlank(), "Missing -" + "D" + prop + " system property");
            for (String entry : value.split(File.pathSeparator)) {
                Path dir = Path.of(entry);
                assertTrue(Files.isDirectory(dir), "Missing compiled classes dir: " + dir);
                dirs.add(dir);
            }
        }
        int expectedModules = System.getProperty("oruto.ffmModules", "").split(",").length;
        assertEquals(expectedModules, dirs.size(), "Expected every configured FFM module classpath entry");

        var cf = ClassFile.of();
        var violations = new TreeSet<String>();
        int scannedClasses = 0;
        for (Path dir : dirs) {
            try (var stream = Files.walk(dir)) {
                for (Path classFile : stream.filter(p -> p.toString().endsWith(".class")).toList()) {
                    scannedClasses++;
                    var model = cf.parse(Files.readAllBytes(classFile));
                    String internal = model.thisClass().asInternalName();
                    for (var entry : model.constantPool()) {
                        if (entry instanceof MemberRefEntry ref
                                && ref.owner().asInternalName().equals("java/lang/invoke/MethodHandle")
                                && ref.name().equalsString("invokeWithArguments")) {
                            violations.add(internal + " references MethodHandle.invokeWithArguments");
                        }
                    }
                    for (var method : model.methods()) {
                        method.code().ifPresent(code -> {
                            boolean sawDowncallHandle = false;
                            for (CodeElement el : code) {
                                if (el instanceof InvokeInstruction inv) {
                                    String owner = inv.owner().asInternalName();
                                    String name = inv.name().stringValue();
                                    if (owner.equals("java/lang/foreign/Linker") && name.equals("downcallHandle")) {
                                        sawDowncallHandle = true;
                                    } else if (sawDowncallHandle
                                            && owner.equals("java/lang/invoke/MethodHandle")
                                            && (name.equals("invoke") || name.equals("invokeExact")
                                                || name.equals("invokeWithArguments"))) {
                                        violations.add(internal + "#" + method.methodName().stringValue()
                                                + " invokes a MethodHandle in the same method as Linker.downcallHandle");
                                    }
                                }
                            }
                        });
                    }
                }
            }
        }
        assertTrue(scannedClasses > 0, "Expected FFM classes to be scanned");
        assertTrue(violations.isEmpty(), () -> String.join("\n", violations));
    }
}
