package org.glavo.oruto.conformance;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// CLI entrypoint implementing upstream fauntlet's {@code compare-glyphs} command.
@NotNullByDefault
public final class FauntletMain {
    /// Utility class.
    private FauntletMain() {}

    /// Invokes {@link #run(String[], PrintStream, PrintStream)} and exits with its status code.
    public static void main(String[] args) throws IOException {
        int status = run(args, System.out, System.err);
        if (status != 0) System.exit(status);
    }

    /// Parses CLI options, expands file globs, and runs comparisons in parallel.
    public static int run(String[] args, PrintStream stdout, PrintStream stderr) throws IOException {
        int index = 0;
        if (args.length > 0 && args[0].equals("compare-glyphs")) index = 1;
        boolean printPaths = false;
        boolean printInstances = false;
        boolean exitOnFail = false;
        @Nullable FauntletHinting.Engine engine = null;
        @Nullable FauntletHinting.Target target = null;
        float[] ppemSizes = FauntletOptions.DEFAULT_PPEM_SIZES;
        short[] varCoords = FauntletOptions.DEFAULT_VAR_COORDS;
        int workers = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
        var patterns = new ArrayList<String>();
        try {
            while (index < args.length) {
                String arg = args[index++];
                switch (arg) {
                    case "--print-paths" -> printPaths = true;
                    case "--print-instances" -> printInstances = true;
                    case "--exit-on-fail" -> exitOnFail = true;
                    case "--hinting-engine" -> engine = FauntletHinting.parseEngine(nextValue(args, index++, arg));
                    case "--hinting-target" -> target = FauntletHinting.parseTarget(nextValue(args, index++, arg));
                    case "--ppem" -> ppemSizes = parseFloats(nextValue(args, index++, arg));
                    case "--coords" -> varCoords = parseCoords(nextValue(args, index++, arg));
                    case "--workers" -> workers = Integer.parseInt(nextValue(args, index++, arg));
                    case "--help", "-h" -> {
                        usage(stdout);
                        return 0;
                    }
                    default -> {
                        if (arg.startsWith("--")) throw new IllegalArgumentException("Unknown option: " + arg);
                        patterns.add(arg);
                    }
                }
            }
            if (patterns.isEmpty()) throw new IllegalArgumentException("Expected at least one font path or glob");
        } catch (IllegalArgumentException ex) {
            stderr.println(ex.getMessage());
            usage(stderr);
            return 2;
        }
        if (!LwjglOracleSupport.isAvailable()) {
            stderr.println("Native FreeType libraries are unavailable on this host.");
            return 1;
        }
        var files = FauntletComparer.expandGlobs(patterns, Path.of("").toAbsolutePath());
        if (files.isEmpty()) {
            stderr.println("No font files matched: " + patterns);
            return 2;
        }
        var config = new FauntletOptions.Config(ppemSizes, varCoords, FauntletHinting.expand(engine, target),
                printPaths, printInstances, exitOnFail, workers);
        var abort = new AtomicBoolean();
        boolean ok = true;
        int poolSize = Math.min(config.workers(), files.size());
        try (var pool = Executors.newFixedThreadPool(poolSize)) {
            var futures = files.stream().map(file -> pool.submit(() -> {
                if (abort.get()) {
                    return new FauntletComparer.Summary(file.toString(), 0, 0, 0, 0, 0, 0, 0, 0, List.of());
                }
                byte[] bytes = Files.readAllBytes(file);
                try (var comparer = new FauntletComparer()) {
                    return comparer.compare(file.toString(), bytes, config, stdout, stderr, abort);
                }
            })).toList();
            for (var future : futures) {
                try {
                    var summary = future.get();
                    if (!summary.passed()) ok = false;
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted fauntlet comparison", ex);
                } catch (ExecutionException ex) {
                    ok = false;
                    stderr.println("Comparison failed: " + ex.getCause());
                }
            }
        }
        return ok ? 0 : 1;
    }

    /// Reads the value following a valued CLI option.
    private static String nextValue(String[] args, int index, String flag) {
        if (index >= args.length) throw new IllegalArgumentException("Missing value for " + flag);
        return args[index];
    }

    /// Parses a comma-separated list of ppem sizes.
    private static float[] parseFloats(String value) {
        String[] parts = value.split(",");
        float[] result = new float[parts.length];
        for (int i = 0; i < parts.length; i++) result[i] = Float.parseFloat(parts[i].strip());
        return result;
    }

    /// Parses a comma-separated list of normalized floating-point variation coordinates into F2Dot14.
    private static short[] parseCoords(String value) {
        String[] parts = value.split(",");
        short[] result = new short[parts.length];
        for (int i = 0; i < parts.length; i++) {
            float v = Float.parseFloat(parts[i].strip());
            if (!(Math.abs(v) <= 1.0f)) throw new IllegalArgumentException("Coordinate outside [-1, 1]: " + v);
            result[i] = (short) Math.round(v * 16384.0f);
        }
        return result;
    }

    /// Prints concise CLI usage instructions.
    private static void usage(PrintStream stream) {
        stream.println("Usage: compare-glyphs [--print-paths] [--print-instances] [--exit-on-fail]");
        stream.println("       [--hinting-engine none|interpreter|auto|all]");
        stream.println("       [--hinting-target normal|light|lcd|vertical-lcd|mono|all]");
        stream.println("       [--ppem 0,8,16,24.8,...] [--coords -1,-0.32,0,0.42,1] [--workers N] <files...>");
    }
}
