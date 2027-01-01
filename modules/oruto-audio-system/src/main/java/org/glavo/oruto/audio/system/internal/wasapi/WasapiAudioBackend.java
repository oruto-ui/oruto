package org.glavo.oruto.audio.system.internal.wasapi;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.glavo.oruto.audio.AudioFormat;
import org.glavo.oruto.audio.AudioLatencyMode;
import org.glavo.oruto.audio.AudioSampleFormat;
import org.glavo.oruto.audio.AudioShareMode;
import org.glavo.oruto.audio.spi.AudioOutputSession;
import org.glavo.oruto.audio.spi.AudioRenderCallback;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static java.lang.foreign.MemorySegment.NULL;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.audio.system.internal.AudioCalls.*;

/// Windows WASAPI event-driven push output backend with `IAudioClient3` low-latency shared mode,
/// exclusive mode, and MMCSS `"Pro Audio"` thread boosting.
@NotNullByDefault
@SuppressWarnings("restricted")
public final class WasapiAudioBackend {
    /// COM apartment initialization mode.
    private static final int COINIT_MULTITHREADED = 0;
    /// HRESULT returned when the thread already initialized COM in another apartment model.
    private static final int RPC_E_CHANGED_MODE = 0x80010106;
    /// Class context matching `CLSCTX_ALL`.
    private static final int CLSCTX_ALL = 23;
    /// Render data flow (`eRender`).
    private static final int E_RENDER = 0;
    /// Console endpoint role (`eConsole`).
    private static final int E_CONSOLE = 0;
    /// Active endpoint mask (`DEVICE_STATE_ACTIVE`).
    private static final int DEVICE_STATE_ACTIVE = 1;
    /// Read-only property store mode (`STGM_READ`).
    private static final int STGM_READ = 0;
    /// `VT_LPWSTR` variant tag.
    private static final short VT_LPWSTR = 31;
    /// WASAPI share modes.
    private static final int AUDCLNT_SHAREMODE_SHARED = 0;
    private static final int AUDCLNT_SHAREMODE_EXCLUSIVE = 1;
    /// Event-driven callback stream flag.
    private static final int AUDCLNT_STREAMFLAGS_EVENTCALLBACK = 0x00040000;
    /// Silent output release flag.
    private static final int AUDCLNT_BUFFERFLAGS_SILENT = 2;
    /// Exclusive buffer alignment retry status.
    private static final int AUDCLNT_E_BUFFER_SIZE_NOT_ALIGNED = 0x88890019;
    /// Device invalidated status.
    private static final int AUDCLNT_E_DEVICE_INVALIDATED = 0x88890004;
    /// `WaitForSingleObject` return codes.
    private static final int WAIT_OBJECT_0 = 0;
    private static final int WAIT_TIMEOUT = 0x102;
    /// Wave format tags.
    private static final int WAVE_FORMAT_PCM = 0x0001;
    private static final int WAVE_FORMAT_IEEE_FLOAT = 0x0003;
    private static final int WAVE_FORMAT_EXTENSIBLE = 0xFFFE;
    /// Reference-time ticks (100 ns) per second.
    private static final double HNS_PER_SECOND = 10_000_000.0;
    /// Size of `PROPVARIANT` on 64-bit Windows.
    private static final long PROPVARIANT_SIZE = 24L;
    /// `ole32.dll` lookup.
    private static final @Nullable SymbolLookup OLE32 = loadOptional("ole32.dll");
    /// `kernel32.dll` lookup.
    private static final @Nullable SymbolLookup KERNEL32 = loadOptional("kernel32.dll");
    /// `avrt.dll` lookup.
    private static final @Nullable SymbolLookup AVRT = loadOptional("avrt.dll");
    /// Cached symbols initialized lazily once available.
    private static final MemorySegment CO_INITIALIZE_EX = find(OLE32, "CoInitializeEx");
    private static final MemorySegment CO_UNINITIALIZE = find(OLE32, "CoUninitialize");
    private static final MemorySegment CO_CREATE_INSTANCE = find(OLE32, "CoCreateInstance");
    private static final MemorySegment CO_TASK_MEM_FREE = find(OLE32, "CoTaskMemFree");
    private static final MemorySegment PROP_VARIANT_CLEAR = find(OLE32, "PropVariantClear");
    private static final MemorySegment CREATE_EVENT_W = find(KERNEL32, "CreateEventW");
    private static final MemorySegment WAIT_FOR_SINGLE_OBJECT = find(KERNEL32, "WaitForSingleObject");
    private static final MemorySegment CLOSE_HANDLE = find(KERNEL32, "CloseHandle");
    private static final MemorySegment AV_SET_MM_THREAD = find(AVRT, "AvSetMmThreadCharacteristicsW");
    private static final MemorySegment AV_REVERT_MM_THREAD = find(AVRT, "AvRevertMmThreadCharacteristics");

    /// Static GUID and property-key constants stored in global arena.
    private static final Arena GUID_ARENA = Arena.global();
    private static final MemorySegment CLSID_MM_DEVICE_ENUMERATOR = guid(0xBCDE0395, 0xE52F, 0x467C,
            0x8E, 0x3D, 0xC4, 0x57, 0x92, 0x91, 0x69, 0x2E);
    private static final MemorySegment IID_IMM_DEVICE_ENUMERATOR = guid(0xA95664D2, 0x9614, 0x4F35,
            0xA7, 0x46, 0xDE, 0x8D, 0xB6, 0x36, 0x17, 0xE6);
    private static final MemorySegment IID_IAUDIO_CLIENT = guid(0x1CB9AD4C, 0xDBFA, 0x4C32,
            0xB1, 0x78, 0xC2, 0xF5, 0x68, 0xA7, 0x03, 0xB2);
    private static final MemorySegment IID_IAUDIO_CLIENT3 = guid(0x7ED4EE07, 0x8E67, 0x4CD4,
            0x8C, 0x1A, 0x2B, 0x7A, 0x59, 0x87, 0xAD, 0x42);
    private static final MemorySegment IID_IAUDIO_RENDER_CLIENT = guid(0xF294ACFC, 0x3146, 0x4483,
            0xA7, 0xBF, 0xAD, 0xDC, 0xA7, 0xC2, 0x60, 0xE2);
    private static final MemorySegment SUBTYPE_PCM = guid(0x00000001, 0x0000, 0x0010,
            0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71);
    private static final MemorySegment SUBTYPE_IEEE_FLOAT = guid(0x00000003, 0x0000, 0x0010,
            0x80, 0x00, 0x00, 0xAA, 0x00, 0x38, 0x9B, 0x71);
    private static final MemorySegment PKEY_DEVICE_FRIENDLY_NAME = propertyKey(0xA45C254E, 0xDF1C, 0x4EFD,
            0x80, 0x20, 0x67, 0xD1, 0x46, 0xA8, 0x50, 0xE0, 14);
    private static final MemorySegment PRO_AUDIO_TASK = utf16("Pro Audio", GUID_ARENA);

    /// Utility class.
    private WasapiAudioBackend() {}

    /// Checks whether required Windows COM and wait symbols are present.
    public static boolean isAvailable() {
        return !CO_INITIALIZE_EX.equals(NULL)
                && !CO_CREATE_INSTANCE.equals(NULL)
                && !CREATE_EVENT_W.equals(NULL)
                && !WAIT_FOR_SINGLE_OBJECT.equals(NULL)
                && !CLOSE_HANDLE.equals(NULL);
    }

    /// Enumerates active WASAPI render endpoints safely without opening an audio stream.
    public static @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices() {
        if (!isAvailable()) {
            return List.of();
        }
        try (Arena arena = Arena.ofConfined()) {
            int initHr = callIPI(CO_INITIALIZE_EX, NULL, COINIT_MULTITHREADED);
            boolean uninit = initHr == 0 || initHr == 1;
            MemorySegment enumerator = NULL;
            MemorySegment defaultDevice = NULL;
            MemorySegment collection = NULL;
            try {
                MemorySegment outPtr = arena.allocate(ADDRESS);
                int hr = callIPPIPP(CO_CREATE_INSTANCE, CLSID_MM_DEVICE_ENUMERATOR, NULL,
                        CLSCTX_ALL, IID_IMM_DEVICE_ENUMERATOR, outPtr);
                if (hr < 0) {
                    return List.of();
                }
                enumerator = outPtr.get(ADDRESS, 0);

                @Nullable String defaultId = null;
                if (callIPIIP(vtableSlot(enumerator, 4), enumerator, E_RENDER, E_CONSOLE, outPtr) >= 0) {
                    defaultDevice = outPtr.get(ADDRESS, 0);
                    defaultId = readDeviceId(defaultDevice, arena);
                }

                if (callIPIIP(vtableSlot(enumerator, 3), enumerator, E_RENDER, DEVICE_STATE_ACTIVE, outPtr) < 0) {
                    return List.of();
                }
                collection = outPtr.get(ADDRESS, 0);
                MemorySegment countBuf = arena.allocate(JAVA_INT);
                if (callIPP(vtableSlot(collection, 3), collection, countBuf) < 0) {
                    return List.of();
                }
                int count = countBuf.get(JAVA_INT, 0);
                var devices = new ArrayList<AudioDeviceInfo>(count);
                for (int i = 0; i < count; i++) {
                    if (callIPIP(vtableSlot(collection, 4), collection, i, outPtr) < 0) {
                        continue;
                    }
                    MemorySegment device = outPtr.get(ADDRESS, 0);
                    try {
                        @Nullable String id = readDeviceId(device, arena);
                        if (id == null || id.isBlank()) {
                            continue;
                        }
                        String name = readFriendlyName(device, arena, id);
                        AudioFormat preferred = probeMixFormat(device, arena);
                        devices.add(new AudioDeviceInfo(
                                id,
                                name,
                                id.equals(defaultId),
                                preferred,
                                64,
                                4096,
                                true
                        ));
                    } finally {
                        release(device);
                    }
                }
                return List.copyOf(devices);
            } finally {
                release(collection);
                release(defaultDevice);
                release(enumerator);
                if (uninit) {
                    callV(CO_UNINITIALIZE);
                }
            }
        }
    }

    /// Opens an event-driven WASAPI push output session.
    public static AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException {
        Arena arena = Arena.ofShared();
        int initHr = callIPI(CO_INITIALIZE_EX, NULL, COINIT_MULTITHREADED);
        boolean callerNeedsUninit = initHr == 0 || initHr == 1;
        MemorySegment enumerator = NULL;
        MemorySegment device = NULL;
        MemorySegment client = NULL;
        MemorySegment renderClient = NULL;
        MemorySegment eventHandle = NULL;
        MemorySegment mixFormatPtr = NULL;
        boolean success = false;
        try {
            MemorySegment outPtr = arena.allocate(ADDRESS);
            checkHr(callIPPIPP(CO_CREATE_INSTANCE, CLSID_MM_DEVICE_ENUMERATOR, NULL,
                    CLSCTX_ALL, IID_IMM_DEVICE_ENUMERATOR, outPtr), "CoCreateInstance(MMDeviceEnumerator)");
            enumerator = outPtr.get(ADDRESS, 0);

            @Nullable String deviceId = config.deviceId();
            if (deviceId == null) {
                checkHr(callIPIIP(vtableSlot(enumerator, 4), enumerator, E_RENDER, E_CONSOLE, outPtr),
                        "GetDefaultAudioEndpoint");
            } else {
                MemorySegment wideId = utf16(deviceId, arena);
                checkHr(callIPPP(vtableSlot(enumerator, 5), enumerator, wideId, outPtr), "GetDevice");
            }
            device = outPtr.get(ADDRESS, 0);

            boolean wantLowLatencyShared = config.shareMode() == AudioShareMode.SHARED
                    && (config.latencyMode() == AudioLatencyMode.ULTRA_LOW
                    || config.latencyMode() == AudioLatencyMode.LOW_LATENCY);
            boolean usingClient3 = false;
            if (wantLowLatencyShared && callIPPIPP(vtableSlot(device, 3), device, IID_IAUDIO_CLIENT3,
                    CLSCTX_ALL, NULL, outPtr) >= 0) {
                client = outPtr.get(ADDRESS, 0);
                usingClient3 = true;
            } else {
                checkHr(callIPPIPP(vtableSlot(device, 3), device, IID_IAUDIO_CLIENT,
                        CLSCTX_ALL, NULL, outPtr), "IMMDevice::Activate(IAudioClient)");
                client = outPtr.get(ADDRESS, 0);
            }

            checkHr(callIPP(vtableSlot(client, 8), client, outPtr), "IAudioClient::GetMixFormat");
            mixFormatPtr = outPtr.get(ADDRESS, 0);
            AudioFormat mixFormat = parseWaveFormat(mixFormatPtr);

            AudioShareMode actualShareMode = config.shareMode();
            AudioFormat actualFormat = mixFormat;
            int requestedFrames = config.resolvedBufferFrames(mixFormat.sampleRate());
            boolean initialized = false;

            if (actualShareMode == AudioShareMode.EXCLUSIVE) {
                MemorySegment exclusiveFmt = buildWaveFormatExtensible(config.preferredFormat(), arena);
                long hns = Math.round(config.resolvedBufferFrames(config.preferredFormat().sampleRate())
                        * HNS_PER_SECOND / config.preferredFormat().sampleRate());
                int hr = callIPIILLPP(vtableSlot(client, 3), client, AUDCLNT_SHAREMODE_EXCLUSIVE,
                        AUDCLNT_STREAMFLAGS_EVENTCALLBACK, hns, hns, exclusiveFmt, NULL);
                if (hr == AUDCLNT_E_BUFFER_SIZE_NOT_ALIGNED) {
                    MemorySegment framesBuf = arena.allocate(JAVA_INT);
                    checkHr(callIPP(vtableSlot(client, 4), client, framesBuf), "IAudioClient::GetBufferSize");
                    int aligned = Math.max(1, framesBuf.get(JAVA_INT, 0));
                    long alignedHns = Math.round((aligned * HNS_PER_SECOND) / config.preferredFormat().sampleRate());
                    release(client);
                    client = NULL;
                    checkHr(callIPPIPP(vtableSlot(device, 3), device, IID_IAUDIO_CLIENT,
                            CLSCTX_ALL, NULL, outPtr), "IMMDevice::Activate(IAudioClient retry)");
                    client = outPtr.get(ADDRESS, 0);
                    hr = callIPIILLPP(vtableSlot(client, 3), client, AUDCLNT_SHAREMODE_EXCLUSIVE,
                            AUDCLNT_STREAMFLAGS_EVENTCALLBACK, alignedHns, alignedHns, exclusiveFmt, NULL);
                }
                if (hr >= 0) {
                    actualFormat = config.preferredFormat();
                    initialized = true;
                } else {
                    // Degrade gracefully when exclusive mode is rejected by the hardware driver.
                    actualShareMode = AudioShareMode.SHARED;
                }
            }

            if (!initialized && usingClient3) {
                MemorySegment defP = arena.allocate(JAVA_INT);
                MemorySegment fundP = arena.allocate(JAVA_INT);
                MemorySegment minP = arena.allocate(JAVA_INT);
                MemorySegment maxP = arena.allocate(JAVA_INT);
                int periodHr = callIPPPPPP(vtableSlot(client, 18), client, mixFormatPtr, defP, fundP, minP, maxP);
                if (periodHr >= 0) {
                    int fundamental = Math.max(1, fundP.get(JAVA_INT, 0));
                    int minPeriod = Math.max(fundamental, minP.get(JAVA_INT, 0));
                    int maxPeriod = Math.max(minPeriod, maxP.get(JAVA_INT, 0));
                    int target = Math.max(minPeriod, Math.min(maxPeriod, requestedFrames));
                    int aligned = minPeriod + ((target - minPeriod) / fundamental) * fundamental;
                    int init3Hr = callIPIIPP(vtableSlot(client, 20), client,
                            AUDCLNT_STREAMFLAGS_EVENTCALLBACK, aligned, mixFormatPtr, NULL);
                    if (init3Hr >= 0) {
                        initialized = true;
                    }
                }
            }

            if (!initialized) {
                long hns = Math.round(requestedFrames * HNS_PER_SECOND / mixFormat.sampleRate());
                checkHr(callIPIILLPP(vtableSlot(client, 3), client, AUDCLNT_SHAREMODE_SHARED,
                        AUDCLNT_STREAMFLAGS_EVENTCALLBACK, hns, 0L, mixFormatPtr, NULL),
                        "IAudioClient::Initialize(SHARED)");
            }

            eventHandle = callPPIIP(CREATE_EVENT_W, NULL, 0, 0, NULL);
            if (eventHandle.equals(NULL)) {
                throw new IOException("CreateEventW failed for WASAPI session");
            }
            checkHr(callIPP(vtableSlot(client, 13), client, eventHandle), "IAudioClient::SetEventHandle");

            MemorySegment bufferFramesBuf = arena.allocate(JAVA_INT);
            checkHr(callIPP(vtableSlot(client, 4), client, bufferFramesBuf), "IAudioClient::GetBufferSize");
            int actualBufferFrames = bufferFramesBuf.get(JAVA_INT, 0);

            MemorySegment latencyBuf = arena.allocate(JAVA_LONG);
            long latencyNanos;
            if (callIPP(vtableSlot(client, 5), client, latencyBuf) >= 0 && latencyBuf.get(JAVA_LONG, 0) > 0L) {
                latencyNanos = latencyBuf.get(JAVA_LONG, 0) * 100L;
            } else {
                latencyNanos = Math.round((double) actualBufferFrames * 1_000_000_000.0 / actualFormat.sampleRate());
            }

            checkHr(callIPPP(vtableSlot(client, 14), client, IID_IAUDIO_RENDER_CLIENT, outPtr),
                    "IAudioClient::GetService(IAudioRenderClient)");
            renderClient = outPtr.get(ADDRESS, 0);

            // Prime initial buffer with silence before starting playback.
            MemorySegment primeDataPtr = arena.allocate(ADDRESS);
            if (callIPIP(vtableSlot(renderClient, 3), renderClient, actualBufferFrames, primeDataPtr) >= 0) {
                callIPII(vtableSlot(renderClient, 4), renderClient, actualBufferFrames, AUDCLNT_BUFFERFLAGS_SILENT);
            }

            if (!mixFormatPtr.equals(NULL)) {
                callVP(CO_TASK_MEM_FREE, mixFormatPtr);
                mixFormatPtr = NULL;
            }
            release(device);
            device = NULL;
            release(enumerator);
            enumerator = NULL;

            success = true;
            return new WasapiSession(
                    arena,
                    client,
                    renderClient,
                    eventHandle,
                    actualFormat,
                    actualBufferFrames,
                    actualShareMode,
                    latencyNanos,
                    callback,
                    callerNeedsUninit
            );
        } finally {
            if (!success) {
                if (!mixFormatPtr.equals(NULL)) {
                    callVP(CO_TASK_MEM_FREE, mixFormatPtr);
                }
                if (!eventHandle.equals(NULL)) {
                    callIP(CLOSE_HANDLE, eventHandle);
                }
                release(renderClient);
                release(client);
                release(device);
                release(enumerator);
                arena.close();
                if (callerNeedsUninit) {
                    callV(CO_UNINITIALIZE);
                }
            }
        }
    }

    /// Reads an endpoint's wide-character device id.
    private static @Nullable String readDeviceId(MemorySegment device, Arena arena) {
        MemorySegment strPtrOut = arena.allocate(ADDRESS);
        if (callIPP(vtableSlot(device, 5), device, strPtrOut) < 0) {
            return null;
        }
        MemorySegment widePtr = strPtrOut.get(ADDRESS, 0);
        if (widePtr.equals(NULL)) {
            return null;
        }
        try {
            return readWideString(widePtr);
        } finally {
            callVP(CO_TASK_MEM_FREE, widePtr);
        }
    }

    /// Reads `PKEY_Device_FriendlyName` from an endpoint's property store.
    private static String readFriendlyName(MemorySegment device, Arena arena, String fallback) {
        MemorySegment storeOut = arena.allocate(ADDRESS);
        if (callIPIP(vtableSlot(device, 4), device, STGM_READ, storeOut) < 0) {
            return fallback;
        }
        MemorySegment store = storeOut.get(ADDRESS, 0);
        MemorySegment variant = arena.allocate(PROPVARIANT_SIZE, 8);
        try {
            if (callIPPP(vtableSlot(store, 5), store, PKEY_DEVICE_FRIENDLY_NAME, variant) < 0) {
                return fallback;
            }
            if (variant.get(JAVA_SHORT, 0) != VT_LPWSTR) {
                return fallback;
            }
            MemorySegment strPtr = variant.get(ADDRESS, 8);
            return strPtr.equals(NULL) ? fallback : readWideString(strPtr);
        } finally {
            callIP(PROP_VARIANT_CLEAR, variant);
            release(store);
        }
    }

    /// Queries an endpoint's mix format without initializing a stream.
    private static AudioFormat probeMixFormat(MemorySegment device, Arena arena) {
        MemorySegment outPtr = arena.allocate(ADDRESS);
        if (callIPPIPP(vtableSlot(device, 3), device, IID_IAUDIO_CLIENT, CLSCTX_ALL, NULL, outPtr) < 0) {
            return AudioFormat.STEREO_48K_FLOAT;
        }
        MemorySegment client = outPtr.get(ADDRESS, 0);
        MemorySegment fmtPtr = NULL;
        try {
            if (callIPP(vtableSlot(client, 8), client, outPtr) < 0) {
                return AudioFormat.STEREO_48K_FLOAT;
            }
            fmtPtr = outPtr.get(ADDRESS, 0);
            return parseWaveFormat(fmtPtr);
        } catch (IOException ignored) {
            return AudioFormat.STEREO_48K_FLOAT;
        } finally {
            if (!fmtPtr.equals(NULL)) {
                callVP(CO_TASK_MEM_FREE, fmtPtr);
            }
            release(client);
        }
    }

    /// Parses a `WAVEFORMATEX` or `WAVEFORMATEXTENSIBLE` pointer returned by WASAPI.
    private static AudioFormat parseWaveFormat(MemorySegment ptr) throws IOException {
        MemorySegment seg = ptr.reinterpret(40);
        int tag = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 0));
        int channels = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 2));
        int sampleRate = seg.get(JAVA_INT_UNALIGNED, 4);
        int bitsPerSample = Short.toUnsignedInt(seg.get(JAVA_SHORT_UNALIGNED, 14));
        int effectiveTag = tag;
        if (tag == WAVE_FORMAT_EXTENSIBLE) {
            int subTag = seg.get(JAVA_INT_UNALIGNED, 24);
            effectiveTag = subTag;
        }
        AudioSampleFormat sampleFormat = switch (effectiveTag) {
            case WAVE_FORMAT_IEEE_FLOAT -> {
                if (bitsPerSample != 32) {
                    throw new IOException("Unsupported WASAPI float bit depth: " + bitsPerSample);
                }
                yield AudioSampleFormat.FLOAT32;
            }
            case WAVE_FORMAT_PCM -> switch (bitsPerSample) {
                case 16 -> AudioSampleFormat.INT16;
                case 24 -> AudioSampleFormat.INT24_PACKED;
                case 32 -> AudioSampleFormat.INT32;
                default -> throw new IOException("Unsupported WASAPI PCM bit depth: " + bitsPerSample);
            };
            default -> throw new IOException("Unsupported WASAPI wave format tag: 0x" + Integer.toHexString(effectiveTag));
        };
        if (channels < AudioFormat.MIN_CHANNELS || channels > AudioFormat.MAX_CHANNELS
                || sampleRate < AudioFormat.MIN_SAMPLE_RATE || sampleRate > AudioFormat.MAX_SAMPLE_RATE) {
            throw new IOException("Unsupported WASAPI mix format: " + sampleRate + " Hz, " + channels + " ch");
        }
        return new AudioFormat(sampleRate, channels, sampleFormat);
    }

    /// Builds a 40-byte `WAVEFORMATEXTENSIBLE` descriptor for exclusive hardware requests.
    private static MemorySegment buildWaveFormatExtensible(AudioFormat format, Arena arena) {
        MemorySegment seg = arena.allocate(40, 4);
        int bits = format.sampleFormat().bytesPerSample() * 8;
        int blockAlign = format.bytesPerFrame();
        int channelMask = switch (format.channels()) {
            case 1 -> 0x4;
            case 2 -> 0x3;
            case 4 -> 0x33;
            case 6 -> 0x3F;
            case 8 -> 0x63F;
            default -> (1 << format.channels()) - 1;
        };
        seg.set(JAVA_SHORT, 0, (short) WAVE_FORMAT_EXTENSIBLE);
        seg.set(JAVA_SHORT, 2, (short) format.channels());
        seg.set(JAVA_INT, 4, format.sampleRate());
        seg.set(JAVA_INT, 8, format.sampleRate() * blockAlign);
        seg.set(JAVA_SHORT, 12, (short) blockAlign);
        seg.set(JAVA_SHORT, 14, (short) bits);
        seg.set(JAVA_SHORT, 16, (short) 22);
        seg.set(JAVA_SHORT, 18, (short) bits);
        seg.set(JAVA_INT, 20, channelMask);
        MemorySegment sub = format.sampleFormat().isFloatingPoint() ? SUBTYPE_IEEE_FLOAT : SUBTYPE_PCM;
        MemorySegment.copy(sub, 0L, seg, 24L, 16L);
        return seg;
    }

    /// Reads a null-terminated UTF-16LE string from native memory.
    private static String readWideString(MemorySegment ptr) {
        MemorySegment view = ptr.reinterpret(4096L);
        int len = 0;
        while (len < 2047 && view.get(JAVA_SHORT_UNALIGNED, len * 2L) != 0) {
            len++;
        }
        byte[] bytes = new byte[len * 2];
        MemorySegment.copy(view, JAVA_BYTE, 0L, bytes, 0, bytes.length);
        return new String(bytes, StandardCharsets.UTF_16LE);
    }

    /// Encodes a null-terminated UTF-16LE string into `arena`.
    private static MemorySegment utf16(String text, Arena arena) {
        byte[] raw = text.getBytes(StandardCharsets.UTF_16LE);
        MemorySegment seg = arena.allocate(raw.length + 2L, 2);
        MemorySegment.copy(raw, 0, seg, JAVA_BYTE, 0L, raw.length);
        seg.set(JAVA_SHORT, raw.length, (short) 0);
        return seg;
    }

    /// Allocates a 16-byte Windows GUID in the global arena.
    private static MemorySegment guid(int d1, int d2, int d3, int b0, int b1, int b2, int b3, int b4, int b5, int b6, int b7) {
        MemorySegment seg = GUID_ARENA.allocate(16, 4);
        seg.set(JAVA_INT, 0, d1);
        seg.set(JAVA_SHORT, 4, (short) d2);
        seg.set(JAVA_SHORT, 6, (short) d3);
        seg.set(JAVA_BYTE, 8, (byte) b0);
        seg.set(JAVA_BYTE, 9, (byte) b1);
        seg.set(JAVA_BYTE, 10, (byte) b2);
        seg.set(JAVA_BYTE, 11, (byte) b3);
        seg.set(JAVA_BYTE, 12, (byte) b4);
        seg.set(JAVA_BYTE, 13, (byte) b5);
        seg.set(JAVA_BYTE, 14, (byte) b6);
        seg.set(JAVA_BYTE, 15, (byte) b7);
        return seg;
    }

    /// Allocates a 20-byte Windows `PROPERTYKEY` in the global arena.
    private static MemorySegment propertyKey(
            int d1, int d2, int d3, int b0, int b1, int b2, int b3, int b4, int b5, int b6, int b7, int pid) {
        MemorySegment seg = GUID_ARENA.allocate(20, 4);
        seg.set(JAVA_INT, 0, d1);
        seg.set(JAVA_SHORT, 4, (short) d2);
        seg.set(JAVA_SHORT, 6, (short) d3);
        seg.set(JAVA_BYTE, 8, (byte) b0);
        seg.set(JAVA_BYTE, 9, (byte) b1);
        seg.set(JAVA_BYTE, 10, (byte) b2);
        seg.set(JAVA_BYTE, 11, (byte) b3);
        seg.set(JAVA_BYTE, 12, (byte) b4);
        seg.set(JAVA_BYTE, 13, (byte) b5);
        seg.set(JAVA_BYTE, 14, (byte) b6);
        seg.set(JAVA_BYTE, 15, (byte) b7);
        seg.set(JAVA_INT, 16, pid);
        return seg;
    }

    /// Releases a non-null COM object via `IUnknown::Release`.
    private static void release(MemorySegment obj) {
        if (!obj.equals(NULL)) {
            callIP(vtableSlot(obj, 2), obj);
        }
    }

    /// Throws [IOException] for failing HRESULT values.
    private static void checkHr(int hr, String op) throws IOException {
        if (hr < 0) {
            throw new IOException(op + " failed with HRESULT 0x" + Integer.toHexString(hr));
        }
    }

    /// Loads an optional DLL without throwing when running on another OS.
    private static @Nullable SymbolLookup loadOptional(String name) {
        try {
            return tryLoad(name, Arena.global());
        } catch (IllegalArgumentException | UnsatisfiedLinkError ignored) {
            return null;
        }
    }

    /// Finds an optional symbol address or returns [MemorySegment#NULL].
    private static MemorySegment find(@Nullable SymbolLookup lookup, String name) {
        if (lookup == null) {
            return NULL;
        }
        return lookup.find(name).orElse(NULL);
    }

    /// Event-driven WASAPI push output session.
    @NotNullByDefault
    private static final class WasapiSession implements AudioOutputSession {
        /// Shared arena holding scratch slots for zero-allocation pump calls.
        private final Arena arena;
        /// `IAudioClient` COM pointer.
        private final MemorySegment client;
        /// `IAudioRenderClient` COM pointer.
        private final MemorySegment renderClient;
        /// Win32 auto-reset event handle.
        private final MemorySegment eventHandle;
        /// Pre-allocated scratch slot for `GetCurrentPadding`.
        private final MemorySegment paddingBuf;
        /// Pre-allocated scratch slot for `GetBuffer`.
        private final MemorySegment dataPtrBuf;
        /// Pre-allocated scratch slot for MMCSS task index.
        private final MemorySegment taskIndexBuf;
        /// Negotiated output format.
        private final AudioFormat actualFormat;
        /// Negotiated buffer period in frames.
        private final int actualBufferFrames;
        /// Negotiated share mode.
        private final AudioShareMode actualShareMode;
        /// Estimated output latency in nanoseconds.
        private final long estimatedLatencyNanos;
        /// Mixer render callback.
        private final AudioRenderCallback callback;
        /// Running state flag.
        private final AtomicBoolean running = new AtomicBoolean();
        /// Closed state flag.
        private final AtomicBoolean closed = new AtomicBoolean();
        /// Observed glitch/discontinuity count.
        private final AtomicLong xrunCount = new AtomicLong();
        /// Active MMCSS thread boost handle, or [MemorySegment#NULL].
        private MemorySegment avrtHandle = NULL;
        /// Thread that called `openOutput` (for balancing `CoUninitialize` safely).
        private final Thread creatorThread = Thread.currentThread();
        /// Whether `openOutput` incremented COM initialization refcount on `creatorThread`.
        private final boolean creatorNeedsUninit;
        /// Whether the audio thread incremented COM initialization refcount.
        private boolean audioThreadNeedsUninit;
        /// Whether COM was initialized on the current pump thread.
        private boolean audioThreadComChecked;

        /// Stores already-initialized WASAPI resources and pre-allocates pump scratch memory.
        WasapiSession(
                Arena arena,
                MemorySegment client,
                MemorySegment renderClient,
                MemorySegment eventHandle,
                AudioFormat actualFormat,
                int actualBufferFrames,
                AudioShareMode actualShareMode,
                long estimatedLatencyNanos,
                AudioRenderCallback callback,
                boolean creatorNeedsUninit
        ) {
            this.arena = arena;
            this.client = client;
            this.renderClient = renderClient;
            this.eventHandle = eventHandle;
            this.paddingBuf = arena.allocate(JAVA_INT);
            this.dataPtrBuf = arena.allocate(ADDRESS);
            this.taskIndexBuf = arena.allocate(JAVA_INT);
            this.actualFormat = actualFormat;
            this.actualBufferFrames = actualBufferFrames;
            this.actualShareMode = actualShareMode;
            this.estimatedLatencyNanos = estimatedLatencyNanos;
            this.callback = callback;
            this.creatorNeedsUninit = creatorNeedsUninit;
        }

        @Override
        public AudioFormat actualFormat() {
            return actualFormat;
        }

        @Override
        public int actualBufferFrames() {
            return actualBufferFrames;
        }

        @Override
        public AudioShareMode actualShareMode() {
            return actualShareMode;
        }

        @Override
        public long estimatedLatencyNanos() {
            return estimatedLatencyNanos;
        }

        @Override
        public boolean isExternallyDriven() {
            return true;
        }

        @Override
        public void start() {
            if (closed.get() || running.get()) {
                return;
            }
            if (!audioThreadComChecked && Thread.currentThread() != creatorThread) {
                audioThreadComChecked = true;
                int hr = callIPI(CO_INITIALIZE_EX, NULL, COINIT_MULTITHREADED);
                audioThreadNeedsUninit = hr == 0 || hr == 1;
            }
            if (!AV_SET_MM_THREAD.equals(NULL) && avrtHandle.equals(NULL)) {
                taskIndexBuf.set(JAVA_INT, 0, 0);
                avrtHandle = callPPP(AV_SET_MM_THREAD, PRO_AUDIO_TASK, taskIndexBuf);
            }
            if (callIP(vtableSlot(client, 10), client) >= 0) {
                running.set(true);
            }
        }

        @Override
        public void stop() {
            if (closed.get() || !running.getAndSet(false)) {
                return;
            }
            callIP(vtableSlot(client, 11), client);
            callIP(vtableSlot(client, 12), client);
            if (!avrtHandle.equals(NULL) && !AV_REVERT_MM_THREAD.equals(NULL)) {
                callIP(AV_REVERT_MM_THREAD, avrtHandle);
                avrtHandle = NULL;
            }
        }

        @Override
        public void pump() throws IOException {
            if (closed.get() || !running.get()) {
                return;
            }
            int waitResult = callIPI(WAIT_FOR_SINGLE_OBJECT, eventHandle, 50);
            if (waitResult == WAIT_TIMEOUT || !running.get() || closed.get()) {
                return;
            }
            if (waitResult != WAIT_OBJECT_0) {
                throw new IOException("WASAPI event wait failed: " + waitResult);
            }
            int paddingHr = callIPP(vtableSlot(client, 6), client, paddingBuf);
            if (paddingHr == AUDCLNT_E_DEVICE_INVALIDATED) {
                throw new IOException("WASAPI audio endpoint was invalidated");
            }
            if (paddingHr < 0) {
                xrunCount.incrementAndGet();
                return;
            }
            int available = actualBufferFrames - paddingBuf.get(JAVA_INT, 0);
            if (available <= 0) {
                return;
            }
            int getHr = callIPIP(vtableSlot(renderClient, 3), renderClient, available, dataPtrBuf);
            if (getHr < 0) {
                if (getHr == AUDCLNT_E_DEVICE_INVALIDATED) {
                    throw new IOException("WASAPI audio endpoint was invalidated");
                }
                xrunCount.incrementAndGet();
                return;
            }
            MemorySegment dataPtr = dataPtrBuf.get(ADDRESS, 0);
            long byteLen = (long) available * actualFormat.bytesPerFrame();
            MemorySegment output = dataPtr.reinterpret(byteLen);
            int rendered = callback.render(output, available, actualFormat);
            int flags = 0;
            if (rendered <= 0) {
                flags = AUDCLNT_BUFFERFLAGS_SILENT;
            } else if (rendered < available) {
                long writtenBytes = (long) rendered * actualFormat.bytesPerFrame();
                output.asSlice(writtenBytes, byteLen - writtenBytes).fill((byte) 0);
            }
            int relHr = callIPII(vtableSlot(renderClient, 4), renderClient, available, flags);
            if (relHr < 0) {
                xrunCount.incrementAndGet();
            }
        }

        @Override
        public boolean isRunning() {
            return running.get() && !closed.get();
        }

        @Override
        public long xrunCount() {
            return xrunCount.get();
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            running.set(false);
            callIP(vtableSlot(client, 11), client);
            if (!avrtHandle.equals(NULL) && !AV_REVERT_MM_THREAD.equals(NULL)) {
                callIP(AV_REVERT_MM_THREAD, avrtHandle);
                avrtHandle = NULL;
            }
            release(renderClient);
            release(client);
            callIP(CLOSE_HANDLE, eventHandle);
            arena.close();
            if (Thread.currentThread() == creatorThread && creatorNeedsUninit) {
                callV(CO_UNINITIALIZE);
            } else if (audioThreadNeedsUninit) {
                audioThreadNeedsUninit = false;
                callV(CO_UNINITIALIZE);
            }
        }
    }
}
