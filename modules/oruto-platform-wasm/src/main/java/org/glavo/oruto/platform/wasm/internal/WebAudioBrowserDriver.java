package org.glavo.oruto.platform.wasm.internal;

import org.graalvm.webimage.api.JS;
import org.graalvm.webimage.api.JSObject;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// GraalVM Web Image bridge wrapping browser `AudioContext` with automatic user-gesture unlock
/// and scheduled `AudioBufferSourceNode` playback.
@NotNullByDefault
public final class WebAudioBrowserDriver {
    /// Replaceable abstraction allowing pure-Java unit testing without a browser runtime.
    @NotNullByDefault
    public interface Driver {
        /// Returns `true` when browser Web Audio API (`AudioContext`) is present.
        boolean isSupported();

        /// Opens an audio context and returns an opaque handle, or `null` if creation fails.
        @Nullable Handle open(int sampleRate, int channels);
    }

    /// Active browser audio context handle.
    @NotNullByDefault
    public interface Handle extends AutoCloseable {
        /// Returns the context's actual sample rate in hertz.
        int sampleRate();

        /// Attempts to resume playback (and installs user-gesture unlock listeners if suspended).
        void resume();

        /// Suspends hardware playback to save browser CPU and battery.
        void suspend();

        /// Returns `true` when the context is currently running.
        boolean isRunning();

        /// Schedules one block of interleaved float PCM frames (`frames * channels` floats).
        void scheduleInterleavedFloat(float[] samples, int frames, int channels, int sampleRate);

        /// Releases the browser context and removes any unlock listeners.
        @Override
        void close();
    }

    /// Default browser-backed driver instance.
    public static final Driver BROWSER = new Driver() {
        @Override
        public boolean isSupported() {
            try {
                return jsIsSupported();
            } catch (LinkageError | RuntimeException unavailable) {
                return false;
            }
        }

        @Override
        public @Nullable Handle open(int sampleRate, int channels) {
            try {
                @Nullable JSObject ctx = jsCreateContext(sampleRate);
                if (ctx == null) {
                    return null;
                }
                return new BrowserHandle(ctx, channels);
            } catch (LinkageError | RuntimeException unavailable) {
                return null;
            }
        }
    };

    /// Utility class.
    private WebAudioBrowserDriver() {}

    /// Browser handle wrapping a JavaScript `{ctx, nextTime, detachUnlock}` state object.
    @NotNullByDefault
    private static final class BrowserHandle implements Handle {
        /// Opaque JS state object created by [#jsCreateContext(int)].
        private final JSObject state;
        /// Channel count validated for buffer uploads.
        private final int channels;
        /// Prevents duplicate close calls.
        private boolean closed;

        /// Stores the JS audio context wrapper.
        BrowserHandle(JSObject state, int channels) {
            this.state = state;
            this.channels = channels;
        }

        @Override
        public int sampleRate() {
            return closed ? 48_000 : jsSampleRate(state);
        }

        @Override
        public void resume() {
            if (!closed) {
                jsResume(state);
            }
        }

        @Override
        public void suspend() {
            if (!closed) {
                jsSuspend(state);
            }
        }

        @Override
        public boolean isRunning() {
            return !closed && jsIsRunning(state);
        }

        @Override
        public void scheduleInterleavedFloat(float[] samples, int frames, int ch, int sampleRate) {
            if (!closed && frames > 0) {
                jsScheduleBlock(state, samples, frames, ch > 0 ? ch : channels, sampleRate);
            }
        }

        @Override
        public void close() {
            if (!closed) {
                closed = true;
                jsClose(state);
            }
        }
    }

    /// Detects whether `AudioContext` or `webkitAudioContext` is exposed on `globalThis`.
    @JS("return typeof (globalThis.AudioContext || globalThis.webkitAudioContext) === 'function';")
    private static native boolean jsIsSupported();

    /// Creates an `AudioContext` and attaches one-shot user-gesture unlock listeners.
    @JS(args = {"sampleRate"}, value = """
            const Ctor = globalThis.AudioContext || globalThis.webkitAudioContext;
            if (typeof Ctor !== 'function') return null;
            const ctx = new Ctor({sampleRate: sampleRate, latencyHint: 'interactive'});
            const state = {ctx, nextTime: 0, unlocked: ctx.state === 'running', detach: null};
            const unlock = () => {
                if (ctx.state === 'suspended') {
                    ctx.resume().catch(() => {});
                }
                if (ctx.state === 'running' && state.detach) {
                    state.detach();
                    state.detach = null;
                    state.unlocked = true;
                }
            };
            if (typeof globalThis.addEventListener === 'function') {
                const opts = {passive: true};
                globalThis.addEventListener('pointerdown', unlock, opts);
                globalThis.addEventListener('keydown', unlock, opts);
                globalThis.addEventListener('touchstart', unlock, opts);
                state.detach = () => {
                    globalThis.removeEventListener('pointerdown', unlock, opts);
                    globalThis.removeEventListener('keydown', unlock, opts);
                    globalThis.removeEventListener('touchstart', unlock, opts);
                };
            }
            return state;
            """)
    private static native @Nullable JSObject jsCreateContext(int sampleRate);

    /// Returns the context sample rate rounded to an integer.
    @JS(args = {"state"}, value = "return Math.round(state.ctx.sampleRate || 48000);")
    private static native int jsSampleRate(JSObject state);

    /// Requests context resume (completing silently if blocked by autoplay policy until user gesture).
    @JS(args = {"state"}, value = """
            if (state.ctx.state === 'suspended') {
                state.ctx.resume().catch(() => {});
            }
            """)
    private static native void jsResume(JSObject state);

    /// Suspends the context to pause hardware output.
    @JS(args = {"state"}, value = """
            if (state.ctx.state === 'running') {
                state.ctx.suspend().catch(() => {});
            }
            state.nextTime = 0;
            """)
    private static native void jsSuspend(JSObject state);

    /// Returns `true` when the browser reports `ctx.state === 'running'`.
    @JS(args = {"state"}, value = "return state.ctx.state === 'running';")
    private static native boolean jsIsRunning(JSObject state);

    /// Copies interleaved float PCM into a Web Audio `AudioBuffer` and schedules gapless playback.
    @JS(args = {"state", "interleaved", "frames", "channels", "sampleRate"}, value = """
            const ctx = state.ctx;
            if (ctx.state !== 'running') return;
            const buf = ctx.createBuffer(channels, frames, sampleRate);
            for (let ch = 0; ch < channels; ch++) {
                const dst = buf.getChannelData(ch);
                for (let f = 0; f < frames; f++) {
                    dst[f] = interleaved[f * channels + ch];
                }
            }
            const src = ctx.createBufferSource();
            src.buffer = buf;
            src.connect(ctx.destination);
            const now = ctx.currentTime;
            const start = state.nextTime > now + 0.005 ? state.nextTime : now + 0.02;
            src.start(start);
            state.nextTime = start + buf.duration;
            """)
    private static native void jsScheduleBlock(
            JSObject state, float[] interleaved, int frames, int channels, int sampleRate);

    /// Removes unlock listeners and closes the `AudioContext`.
    @JS(args = {"state"}, value = """
            if (state.detach) {
                state.detach();
                state.detach = null;
            }
            if (state.ctx.state !== 'closed') {
                state.ctx.close().catch(() => {});
            }
            """)
    private static native void jsClose(JSObject state);
}
