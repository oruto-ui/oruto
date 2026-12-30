package org.glavo.oruto.android.entry;

import org.glavo.oruto.platform.android.internal.AndroidNativeSessionManager;
import org.glavo.oruto.platform.android.internal.NativeBridgeCallbacks;
import org.graalvm.nativeimage.IsolateThread;
import org.graalvm.nativeimage.c.function.CEntryPoint;
import org.graalvm.nativeimage.c.type.CCharPointer;
import org.graalvm.nativeimage.c.type.CCharPointerPointer;
import org.graalvm.nativeimage.c.type.CFloatPointer;
import org.graalvm.nativeimage.c.type.CIntPointer;
import org.graalvm.nativeimage.c.type.CTypeConversion;
import org.graalvm.word.PointerBase;
import org.jetbrains.annotations.NotNullByDefault;

/// Exported GraalVM Native Image C ABI entry points matching `oruto_android_bridge.h`.
/// Every entry point catches all [Throwable] instances so exceptions never unwind across C frames.
@NotNullByDefault
public final class AndroidCEntryPoints {
    /// Static native exports only.
    private AndroidCEntryPoints() {}

    /// Creates a new Android host session bound to the supplied `OrutoAndroidCallbacks*` table.
    @CEntryPoint(name = "oruto_android_start")
    public static long start(IsolateThread thread, PointerBase callbacksPtr, CCharPointer appArgsUtf8) {
        try {
            long addr = callbacksPtr.rawValue();
            if (addr == 0L) return 0L;
            var bridge = NativeBridgeCallbacks.fromNativeAddress(addr);
            String rawArgs = appArgsUtf8.isNull() ? "" : CTypeConversion.toJavaString(appArgsUtf8);
            return AndroidNativeSessionManager.start(bridge, AndroidNativeSessionManager.parseAppArgs(rawArgs));
        } catch (Throwable ignored) {
            return 0L;
        }
    }

    /// Forwards `ANativeWindow*` creation and pre-acquires ownership synchronously before returning.
    @CEntryPoint(name = "oruto_android_surface_created")
    public static void surfaceCreated(IsolateThread thread, long handle, PointerBase windowPtr,
                                      int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        try {
            long addr = windowPtr.rawValue();
            if (addr == 0L) return;
            AndroidNativeSessionManager.surfaceCreated(handle, addr, width, height, scale,
                    insetLeft, insetTop, insetRight, insetBottom);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards surface dimension, density scale, and safe inset updates.
    @CEntryPoint(name = "oruto_android_surface_changed")
    public static void surfaceChanged(IsolateThread thread, long handle,
                                      int width, int height, float scale,
                                      float insetLeft, float insetTop, float insetRight, float insetBottom) {
        try {
            AndroidNativeSessionManager.surfaceChanged(handle, width, height, scale,
                    insetLeft, insetTop, insetRight, insetBottom);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Synchronously executes hibernation and `ANativeWindow_release` before returning.
    @CEntryPoint(name = "oruto_android_surface_destroyed")
    public static void surfaceDestroyed(IsolateThread thread, long handle) {
        try {
            AndroidNativeSessionManager.surfaceDestroyed(handle);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards safe area inset updates caused by cutouts, bars, or soft keyboard animations.
    @CEntryPoint(name = "oruto_android_safe_insets_changed")
    public static void safeInsetsChanged(IsolateThread thread, long handle,
                                         float insetLeft, float insetTop, float insetRight, float insetBottom) {
        try {
            AndroidNativeSessionManager.safeInsetsChanged(handle, insetLeft, insetTop, insetRight, insetBottom);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards an Android Activity lifecycle state code.
    @CEntryPoint(name = "oruto_android_lifecycle")
    public static void lifecycle(IsolateThread thread, long handle, int state) {
        try {
            AndroidNativeSessionManager.lifecycle(handle, state);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards an `OrutoAndroidMotionBatch*` pointer to the native session manager.
    @CEntryPoint(name = "oruto_android_motion_event")
    public static void motionEvent(IsolateThread thread, long handle, PointerBase batchPtr) {
        try {
            long addr = batchPtr.rawValue();
            if (addr == 0L) return;
            AndroidNativeSessionManager.motionBatch(handle, addr);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards an Android key event.
    @CEntryPoint(name = "oruto_android_key_event")
    public static void keyEvent(IsolateThread thread, long handle, int action, int keyCode,
                                int unicodeChar, int metaState, int repeatCount, long eventTimeNanos) {
        try {
            AndroidNativeSessionManager.keyEvent(handle, action, keyCode, unicodeChar,
                    metaState, repeatCount, eventTimeNanos);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards a connected gamepad descriptor.
    @CEntryPoint(name = "oruto_android_gamepad_connected")
    public static void gamepadConnected(IsolateThread thread, long handle, long controllerId,
                                        CCharPointer nameUtf8, int vendorId, int productId, int hasRumble) {
        try {
            String name = nameUtf8.isNull() ? "Gamepad" : CTypeConversion.toJavaString(nameUtf8);
            AndroidNativeSessionManager.gamepadConnected(handle, controllerId, name, vendorId, productId, hasRumble != 0);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards a disconnected gamepad notification.
    @CEntryPoint(name = "oruto_android_gamepad_disconnected")
    public static void gamepadDisconnected(IsolateThread thread, long handle, long controllerId) {
        try {
            AndroidNativeSessionManager.gamepadDisconnected(handle, controllerId);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards a gamepad button event.
    @CEntryPoint(name = "oruto_android_gamepad_button")
    public static void gamepadButton(IsolateThread thread, long handle, long controllerId,
                                     int action, int keyCode, long eventTimeNanos) {
        try {
            AndroidNativeSessionManager.gamepadButton(handle, controllerId, action, keyCode, eventTimeNanos);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Copies gamepad axis arrays and forwards them to the session manager.
    @CEntryPoint(name = "oruto_android_gamepad_motion")
    public static void gamepadMotion(IsolateThread thread, long handle, long controllerId,
                                     CIntPointer axesPtr, CFloatPointer valuesPtr, int count, long eventTimeNanos) {
        try {
            if (count <= 0 || axesPtr.isNull() || valuesPtr.isNull()) return;
            int[] axes = new int[count];
            float[] values = new float[count];
            for (int i = 0; i < count; i++) {
                axes[i] = axesPtr.read(i);
                values[i] = valuesPtr.read(i);
            }
            AndroidNativeSessionManager.gamepadMotion(handle, controllerId, axes, values, eventTimeNanos);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards an IME commit, composing, deletion, or finish event.
    @CEntryPoint(name = "oruto_android_ime_event")
    public static void imeEvent(IsolateThread thread, long handle, int kind,
                                CCharPointer utf8, int argA, int argB) {
        try {
            String text = utf8.isNull() ? "" : CTypeConversion.toJavaString(utf8);
            AndroidNativeSessionManager.imeEvent(handle, kind, text, argA, argB);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Forwards system appearance preference updates.
    @CEntryPoint(name = "oruto_android_appearance")
    public static void appearance(IsolateThread thread, long handle,
                                  int colorScheme, int highContrast, int reducedMotion) {
        appearanceWithAccent(thread, handle, colorScheme, highContrast, reducedMotion, 0);
    }

    /// Forwards system appearance preference updates with an optional Material You accent ARGB (`0` = none).
    @CEntryPoint(name = "oruto_android_appearance_with_accent")
    public static void appearanceWithAccent(IsolateThread thread, long handle,
                                            int colorScheme, int highContrast, int reducedMotion, int accentArgb) {
        try {
            AndroidNativeSessionManager.appearance(handle, colorScheme, highContrast != 0,
                    reducedMotion != 0, accentArgb);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Routes committed Back navigation and returns `1` when consumed, else `0`.
    @CEntryPoint(name = "oruto_android_back_pressed")
    public static int backPressed(IsolateThread thread, long handle) {
        try {
            return AndroidNativeSessionManager.backPressed(handle) ? 1 : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /// Completes an asynchronous clipboard text read.
    @CEntryPoint(name = "oruto_android_clipboard_reply")
    public static void clipboardReply(IsolateThread thread, long handle, long reqId, CCharPointer utf8OrNull) {
        try {
            String text = utf8OrNull.isNull() ? null : CTypeConversion.toJavaString(utf8OrNull);
            AndroidNativeSessionManager.clipboardReply(handle, reqId, text);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Completes an asynchronous SAF file dialog selection.
    @CEntryPoint(name = "oruto_android_file_dialog_reply")
    public static void fileDialogReply(IsolateThread thread, long handle, long reqId,
                                       CCharPointerPointer pathsUtf8, int count) {
        try {
            String[] paths = new String[Math.max(0, count)];
            if (!pathsUtf8.isNull()) {
                for (int i = 0; i < paths.length; i++) {
                    var entry = pathsUtf8.read(i);
                    paths[i] = entry.isNull() ? "" : CTypeConversion.toJavaString(entry);
                }
            }
            AndroidNativeSessionManager.fileDialogReply(handle, reqId, paths);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Completes an asynchronous URI launch request.
    @CEntryPoint(name = "oruto_android_open_uri_reply")
    public static void openURIReply(IsolateThread thread, long handle, long reqId, int opened) {
        try {
            AndroidNativeSessionManager.openURIReply(handle, reqId, opened != 0);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }

    /// Destroys the session identified by [handle] while keeping the GraalVM Isolate reusable.
    @CEntryPoint(name = "oruto_android_destroy")
    public static void destroy(IsolateThread thread, long handle) {
        try {
            AndroidNativeSessionManager.destroy(handle);
        } catch (Throwable ignored) {
            // Never unwind across native frames.
        }
    }
}
