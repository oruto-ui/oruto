package org.glavo.oruto.image;

import org.glavo.oruto.image.spi.*;
import java.io.*;
import java.lang.foreign.MemorySegment;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Immutable codec snapshot. Probing follows registration order (with discovered providers
/// ordered by descending {@link ImageCodecProvider#priority()} then ascending {@link ImageCodecProvider#id()}).
@NotNullByDefault
public final class ImageCodecRegistry {
    /// Signature readers in stable order.
    private final @UnmodifiableView Map<ImageFormat, ImageDecoder> decoders;
    /// Writers indexed by format ID.
    private final @UnmodifiableView Map<ImageFormat, ImageEncoder> encoders;

    /// Snapshots both codec tables.
    private ImageCodecRegistry(Builder builder) {
        decoders = Collections.unmodifiableMap(new LinkedHashMap<>(builder.decoders));
        encoders = Map.copyOf(builder.encoders);
    }

    /// Deterministic ordering for discovered providers: higher priority first, then ID ascending.
    private static final Comparator<ImageCodecProvider> PROVIDER_ORDER =
            Comparator.comparingInt(ImageCodecProvider::priority).reversed()
                    .thenComparing(ImageCodecProvider::id);

    /// Explicit registration and opt-in service discovery.
    @NotNullByDefault
    public static final class Builder {
        /// Registered readers.
        private final Map<ImageFormat, ImageDecoder> decoders = new LinkedHashMap<>();
        /// Registered writers.
        private final Map<ImageFormat, ImageEncoder> encoders = new HashMap<>();

        /// Starts empty.
        public Builder() {
        }

        /// Replaces any reader with the same format ID.
        public Builder register(ImageDecoder decoder) {
            decoders.put(decoder.format(), decoder);
            return this;
        }

        /// Replaces any writer with the same format ID.
        public Builder register(ImageEncoder encoder) {
            encoders.put(encoder.format(), encoder);
            return this;
        }

        /// Registers all codecs from the provider, replacing any existing entries for the same formats.
        public Builder register(ImageCodecProvider provider) {
            provider.decoders().forEach(this::register);
            provider.encoders().forEach(this::register);
            return this;
        }

        /// Registers discovered providers sorted descending by {@code (priority, id)} using {@code putIfAbsent}
        /// so higher-priority providers win deterministically and probe first without clobbering explicit registrations.
        private Builder registerDiscovered(Iterable<ImageCodecProvider> discovered) {
            var sorted = new ArrayList<ImageCodecProvider>();
            discovered.forEach(sorted::add);
            sorted.sort(PROVIDER_ORDER);
            for (var provider : sorted) {
                for (var decoder : provider.decoders()) {
                    decoders.putIfAbsent(decoder.format(), decoder);
                }
                for (var encoder : provider.encoders()) {
                    encoders.putIfAbsent(encoder.format(), encoder);
                }
            }
            return this;
        }

        /// Discovers providers visible to the current context loader.
        public Builder discoverServiceProviders() {
            return registerDiscovered(ServiceLoader.load(ImageCodecProvider.class));
        }

        /// Discovers providers in a layer and its ancestors.
        public Builder discoverServiceProviders(ModuleLayer layer) {
            return registerDiscovered(ServiceLoader.load(layer, ImageCodecProvider.class));
        }

        /// Returns an immutable snapshot.
        public ImageCodecRegistry build() {
            return new ImageCodecRegistry(this);
        }
    }

    /// Resolves a signature or reports an unsupported format.
    private ImageDecoder requireDecoder(MemorySegment source) {
        @Nullable ImageFormat format = probe(source);
        if (format == null) {
            throw new UnsupportedImageFormatException("Unrecognized image signature");
        }
        return decoders.get(format);
    }

    /// Starts an empty registry.
    public static Builder builder() {
        return new Builder();
    }

    /// Returns an immutable registry with no registered codecs.
    public static ImageCodecRegistry empty() {
        return builder().build();
    }

    /// Builds a registry populated purely from discovered {@link ImageCodecProvider} services.
    public static ImageCodecRegistry createDefault() {
        return builder().discoverServiceProviders().build();
    }

    /// Discovers providers and lets {@code configure} customize the builder before building an immutable registry.
    public static ImageCodecRegistry createDefault(Consumer<Builder> configure) {
        Objects.requireNonNull(configure, "configure");
        var builder = builder().discoverServiceProviders();
        configure.accept(builder);
        return builder.build();
    }

    /// Returns the first matching format, or null for unknown or short input.
    public @Nullable ImageFormat probe(MemorySegment source) {
        for (var decoder : decoders.values()) {
            long length = Math.min(source.byteSize(), decoder.maxSignatureBytes());
            if (decoder.matchesSignature(source.asSlice(0, length).asReadOnly())) {
                return decoder.format();
            }
        }
        return null;
    }

    /// Returns the first matching format, or null for unknown or short input.
    public @Nullable ImageFormat probe(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return probe(MemorySegment.ofArray(bytes));
    }

    /// Looks up a reader by format ID.
    public @Nullable ImageDecoder findDecoder(ImageFormat format) {
        return decoders.get(format);
    }

    /// Looks up a writer by format ID.
    public @Nullable ImageEncoder findEncoder(ImageFormat format) {
        return encoders.get(format);
    }

    /// Inspects metadata without decoding pixels.
    public ImageHeader readHeader(MemorySegment source) {
        return requireDecoder(source).readHeader(source.asReadOnly());
    }

    /// Inspects metadata from an encoded byte array without decoding pixels.
    public ImageHeader readHeader(byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return readHeader(MemorySegment.ofArray(bytes));
    }

    /// Inspects metadata from a file bounded by {@link DecodeOptions#maxEncodedBytes()}.
    public ImageHeader readHeader(Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        return readHeader(readPathBounded(path, DecodeOptions.defaults()));
    }

    /// Borrows source until the returned session closes.
    public ImageDecodeSession open(MemorySegment source, DecodeOptions options) {
        return requireDecoder(source).open(source.asReadOnly(), options);
    }

    /// Returns caller-owned first-frame pixels with default options.
    public PixelBuffer decode(MemorySegment source) {
        return decode(source, DecodeOptions.defaults());
    }

    /// Returns caller-owned first-frame pixels.
    public PixelBuffer decode(MemorySegment source, DecodeOptions options) {
        try (var session = open(source, options)) {
            return session.decodeFrame(0).pixels();
        }
    }

    /// Returns caller-owned first-frame pixels from an encoded byte array with default options.
    public PixelBuffer decode(byte[] bytes) {
        return decode(bytes, DecodeOptions.defaults());
    }

    /// Returns caller-owned first-frame pixels from an encoded byte array, enforcing cancellation and byte limits.
    public PixelBuffer decode(byte[] bytes, DecodeOptions options) {
        Objects.requireNonNull(bytes, "bytes");
        Objects.requireNonNull(options, "options");
        checkCancelled(options);
        if (bytes.length > options.maxEncodedBytes()) {
            throw new ImageLimitExceededException(
                    "Encoded image size " + bytes.length + " exceeds limit of " + options.maxEncodedBytes() + " bytes");
        }
        return decode(MemorySegment.ofArray(bytes), options);
    }

    /// Returns caller-owned first-frame pixels from a file with default options.
    public PixelBuffer decode(Path path) throws IOException {
        return decode(path, DecodeOptions.defaults());
    }

    /// Returns caller-owned first-frame pixels from a file, enforcing cancellation and byte limits.
    public PixelBuffer decode(Path path, DecodeOptions options) throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(options, "options");
        return decode(MemorySegment.ofArray(readPathBounded(path, options)), options);
    }

    /// Reads an input stream incrementally and decodes first-frame pixels while enforcing cancellation and byte limits.
    public PixelBuffer decode(InputStream input, DecodeOptions options) throws IOException {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(options, "options");
        return decode(MemorySegment.ofArray(readBoundedBytes(input, options)), options);
    }

    /// Throws when cooperative cancellation has already been requested.
    private static void checkCancelled(DecodeOptions options) {
        if (options.cancellationToken().isCancelled()) {
            throw new ImageDecodeCancelledException("Decode cancelled");
        }
    }

    /// Reads a file after verifying its reported size and enforcing the streaming byte limit.
    private static byte[] readPathBounded(Path path, DecodeOptions options) throws IOException {
        checkCancelled(options);
        long size = Files.size(path);
        long maxEncodedBytes = options.maxEncodedBytes();
        if (size > maxEncodedBytes) {
            throw new ImageLimitExceededException(
                    "Encoded image size " + size + " exceeds limit of " + maxEncodedBytes + " bytes");
        }
        try (InputStream input = Files.newInputStream(path)) {
            return readBoundedBytes(input, options);
        }
    }

    /// Reads bytes in chunks while checking cancellation and preventing allocation past {@link DecodeOptions#maxEncodedBytes()}.
    private static byte[] readBoundedBytes(InputStream input, DecodeOptions options) throws IOException {
        long maxEncodedBytes = options.maxEncodedBytes();
        var output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        long total = 0;
        while (true) {
            checkCancelled(options);
            int read = input.read(buffer);
            if (read < 0) {
                break;
            }
            if (read == 0) {
                continue;
            }
            if (read > maxEncodedBytes - total) {
                throw new ImageLimitExceededException(
                        "Encoded image size exceeds limit of " + maxEncodedBytes + " bytes");
            }
            total += read;
            output.write(buffer, 0, read);
        }
        checkCancelled(options);
        return output.toByteArray();
    }

    /// Starts a known-format incremental session.
    public IncrementalDecodeSession openIncremental(ImageFormat format, DecodeOptions options) {
        @Nullable ImageDecoder decoder = findDecoder(format);
        if (decoder == null) {
            throw new UnsupportedImageFormatException("No decoder for " + format.id());
        }
        return decoder.openIncremental(options);
    }

    /// Selects a decoder as soon as a prefix matches.
    public IncrementalDecodeSession openIncremental(DecodeOptions options) {
        return new ProbingSession(options);
    }

    /// Encodes to a caller-owned stream.
    public void encode(ImageFormat format, PixelBuffer source, EncodeOptions options, OutputStream output)
            throws IOException {
        @Nullable ImageEncoder encoder = findEncoder(format);
        if (encoder == null) {
            throw new UnsupportedImageFormatException("No encoder for " + format.id());
        }
        encoder.encode(source, options, output);
    }

    /// Encodes to a file path.
    public void encode(ImageFormat format, PixelBuffer source, EncodeOptions options, Path path)
            throws IOException {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(path, "path");
        try (OutputStream output = Files.newOutputStream(path)) {
            encode(format, source, options, output);
        }
    }

    /// Encodes in memory and wraps I/O errors in UncheckedIOException.
    public byte[] encodeToBytes(ImageFormat format, PixelBuffer source, EncodeOptions options) {
        var output = new ByteArrayOutputStream();
        try {
            encode(format, source, options, output);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        return output.toByteArray();
    }

    /// Holds no input while awaiting enough bytes to recognize a signature.
    @NotNullByDefault
    private final class ProbingSession implements IncrementalDecodeSession {
        /// Options passed to the selected decoder.
        private final DecodeOptions options;
        /// Selected incremental reader.
        private @Nullable IncrementalDecodeSession delegate;
        /// Whether the session has been released.
        private boolean closed;

        /// Starts in probing state.
        private ProbingSession(DecodeOptions options) {
            this.options = options;
        }

        /// Rejects use after closure or cancellation.
        private void checkActive() {
            if (closed) {
                throw new IllegalStateException("Session closed");
            }
            if (options.cancellationToken().isCancelled()) {
                close();
                throw new ImageDecodeCancelledException("Decode cancelled");
            }
        }

        /// Selects a decoder once and forwards the cumulative prefix.
        @Override
        public void updateData(MemorySegment prefix, boolean endOfStream) {
            checkActive();
            if (delegate == null) {
                @Nullable ImageFormat format = probe(prefix);
                if (format == null) {
                    if (endOfStream || decoders.values().stream()
                            .allMatch(decoder -> prefix.byteSize() >= decoder.maxSignatureBytes())) {
                        throw new UnsupportedImageFormatException("Unrecognized image signature");
                    }
                    return;
                }
                delegate = openIncremental(format, options);
            }
            delegate.updateData(prefix.asReadOnly(), endOfStream);
        }

        /// Waits for a match before decoding.
        @Override
        public DecodeStepResult stepDecode() {
            checkActive();
            return delegate == null
                    ? new DecodeStepResult(DecodeStepKind.NEED_MORE_DATA, 0, 0, false, null, null)
                    : delegate.stepDecode();
        }

        /// Returns metadata from the selected decoder.
        @Override
        public @Nullable ImageHeader header() {
            return delegate == null ? null : delegate.header();
        }

        /// Releases the selected decoder.
        @Override
        public void close() {
            if (!closed) {
                closed = true;
                if (delegate != null) {
                    delegate.close();
                }
            }
        }
    }
}
