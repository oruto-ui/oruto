package org.glavo.oruto.image;

import org.glavo.oruto.image.spi.*;
import java.io.*;
import java.lang.foreign.MemorySegment;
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

    /// Writable only during the synchronous application configuration callback.
    private @Nullable Builder configuration;

    /// Exposes a private builder's live tables until configuration finishes.
    private ImageCodecRegistry() {
        var builder = builder().discoverServiceProviders();
        decoders = Collections.unmodifiableMap(builder.decoders);
        encoders = Collections.unmodifiableMap(builder.encoders);
        configuration = builder;
    }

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

    /// Allows synchronous registration after discovery. The returned registry is frozen.
    public static ImageCodecRegistry createDefault(Consumer<ImageCodecRegistry> configure) {
        var registry = new ImageCodecRegistry();
        try {
            configure.accept(registry);
            return registry;
        } finally {
            registry.configuration = null;
        }
    }

    /// Rejects registration outside the creation callback.
    private Builder configuration() {
        if (configuration == null) throw new IllegalStateException("Image codec registry is frozen");
        return configuration;
    }

    /// Installs or replaces a decoder during default registry configuration.
    public void register(ImageDecoder decoder) { configuration().register(decoder); }

    /// Installs or replaces an encoder during default registry configuration.
    public void register(ImageEncoder encoder) { configuration().register(encoder); }

    /// Installs a provider during default registry configuration.
    public void register(ImageCodecProvider provider) { configuration().register(provider); }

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
