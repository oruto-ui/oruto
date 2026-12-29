package org.glavo.oruto.android;

import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

/// Thin JNI bridge between Android's Activity/View layer and GraalVM Native Image (`liboruto_android_jni.so`).
/// Outgoing callbacks from Native Image are always posted asynchronously onto Android's Main thread.
public final class OrutoNativeBridge {
    static {
        System.loadLibrary("oruto_app");
        System.loadLibrary("oruto_android_jni");
    }

    /// Activity callback target receiving main-thread bridge commands.
    public interface Listener {
        void onShowIme(int mode, boolean multiline, boolean autocorrect, boolean autocapitalize);
        void onHideIme();
        void onUpdateImeSelection(int start, int end, int compStart, int compEnd);
        void onReadClipboard(long requestId);
        void onWriteClipboard(String text);
        void onOpenUri(long requestId, String uri);
        void onOpenFileDialog(long requestId, int mode, String title, String defaultName);
        void onRequestFinish();
        void onAccessibilityChanged(long commitVersion, long[] changedIds, long focusedNodeId);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private long handle;

    public OrutoNativeBridge(Listener listener) {
        this.listener = listener;
    }

    public void start(String appArgs, float displayScale, int refreshRateHz,
                      int colorScheme, boolean highContrast, boolean reducedMotion) {
        start(appArgs, displayScale, refreshRateHz, colorScheme, highContrast, reducedMotion, 0);
    }

    public void start(String appArgs, float displayScale, int refreshRateHz,
                      int colorScheme, boolean highContrast, boolean reducedMotion, int accentArgb) {
        if (handle != 0L) return;
        handle = nativeStart(appArgs, displayScale, refreshRateHz,
                colorScheme, highContrast, reducedMotion, accentArgb);
    }

    public boolean isRunning() {
        return handle != 0L;
    }

    public void surfaceCreated(Surface surface, int width, int height, float scale,
                               float insetL, float insetT, float insetR, float insetB) {
        if (handle != 0L) {
            nativeSurfaceCreated(handle, surface, width, height, scale, insetL, insetT, insetR, insetB);
        }
    }

    public void surfaceChanged(int width, int height, float scale,
                               float insetL, float insetT, float insetR, float insetB) {
        if (handle != 0L) {
            nativeSurfaceChanged(handle, width, height, scale, insetL, insetT, insetR, insetB);
        }
    }

    public void surfaceDestroyed() {
        if (handle != 0L) nativeSurfaceDestroyed(handle);
    }

    public void safeInsetsChanged(float insetL, float insetT, float insetR, float insetB) {
        if (handle != 0L) nativeSafeInsetsChanged(handle, insetL, insetT, insetR, insetB);
    }

    public void lifecycle(int state) {
        if (handle != 0L) nativeLifecycle(handle, state);
    }

    public void motionEvent(int actionMasked, int actionIndex, int pointerCount,
                            int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
                            float scrollX, float scrollY, int buttonState, int metaState, long eventTimeNanos) {
        if (handle != 0L) {
            nativeMotionEvent(handle, actionMasked, actionIndex, pointerCount,
                    pointerIds, toolTypes, xs, ys, pressures,
                    scrollX, scrollY, buttonState, metaState, eventTimeNanos);
        }
    }

    public void keyEvent(int action, int keyCode, int unicodeChar, int metaState,
                         int repeatCount, long eventTimeNanos) {
        if (handle != 0L) {
            nativeKeyEvent(handle, action, keyCode, unicodeChar, metaState, repeatCount, eventTimeNanos);
        }
    }

    public void gamepadConnected(long controllerId, String name, int vendorId, int productId, boolean hasRumble) {
        if (handle != 0L) nativeGamepadConnected(handle, controllerId, name, vendorId, productId, hasRumble);
    }

    public void gamepadDisconnected(long controllerId) {
        if (handle != 0L) nativeGamepadDisconnected(handle, controllerId);
    }

    public void gamepadButton(long controllerId, int action, int keyCode, long eventTimeNanos) {
        if (handle != 0L) nativeGamepadButton(handle, controllerId, action, keyCode, eventTimeNanos);
    }

    public void gamepadMotion(long controllerId, int[] axes, float[] values, int count, long eventTimeNanos) {
        if (handle != 0L) nativeGamepadMotion(handle, controllerId, axes, values, count, eventTimeNanos);
    }

    public void imeEvent(int kind, String text, int argA, int argB) {
        if (handle != 0L) nativeImeEvent(handle, kind, text, argA, argB);
    }

    public void appearance(int colorScheme, boolean highContrast, boolean reducedMotion) {
        appearance(colorScheme, highContrast, reducedMotion, 0);
    }

    public void appearance(int colorScheme, boolean highContrast, boolean reducedMotion, int accentArgb) {
        if (handle != 0L) nativeAppearance(handle, colorScheme, highContrast, reducedMotion, accentArgb);
    }

    public boolean backPressed() {
        return handle != 0L && nativeBackPressed(handle);
    }

    public void clipboardReply(long requestId, String textOrNull) {
        if (handle != 0L) nativeClipboardReply(handle, requestId, textOrNull);
    }

    public void fileDialogReply(long requestId, String[] paths) {
        if (handle != 0L) nativeFileDialogReply(handle, requestId, paths);
    }

    public void openUriReply(long requestId, boolean opened) {
        if (handle != 0L) nativeOpenUriReply(handle, requestId, opened);
    }

    public void destroy() {
        long current = handle;
        handle = 0L;
        if (current != 0L) nativeDestroy(current);
    }

    /* --- Upcall receivers invoked by oruto_android_jni.c --- */

    void onShowIme(int mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
        mainHandler.post(() -> listener.onShowIme(mode, multiline, autocorrect, autocapitalize));
    }

    void onHideIme() {
        mainHandler.post(listener::onHideIme);
    }

    void onUpdateImeSelection(int start, int end, int compStart, int compEnd) {
        mainHandler.post(() -> listener.onUpdateImeSelection(start, end, compStart, compEnd));
    }

    void onReadClipboard(long requestId) {
        mainHandler.post(() -> listener.onReadClipboard(requestId));
    }

    void onWriteClipboard(String text) {
        mainHandler.post(() -> listener.onWriteClipboard(text));
    }

    void onOpenUri(long requestId, String uri) {
        mainHandler.post(() -> listener.onOpenUri(requestId, uri));
    }

    void onOpenFileDialog(long requestId, int mode, String title, String defaultName) {
        mainHandler.post(() -> listener.onOpenFileDialog(requestId, mode, title, defaultName));
    }

    void onRequestFinish() {
        mainHandler.post(listener::onRequestFinish);
    }

    void onAccessibilityChanged(long commitVersion, long[] changedIds, long focusedNodeId) {
        mainHandler.post(() -> listener.onAccessibilityChanged(commitVersion, changedIds, focusedNodeId));
    }

    private native long nativeStart(String appArgs, float displayScale, int refreshRateHz,
                                    int colorScheme, boolean highContrast, boolean reducedMotion, int accentArgb);
    private native void nativeSurfaceCreated(long handle, Surface surface, int width, int height, float scale,
                                             float insetL, float insetT, float insetR, float insetB);
    private native void nativeSurfaceChanged(long handle, int width, int height, float scale,
                                             float insetL, float insetT, float insetR, float insetB);
    private native void nativeSurfaceDestroyed(long handle);
    private native void nativeSafeInsetsChanged(long handle, float insetL, float insetT, float insetR, float insetB);
    private native void nativeLifecycle(long handle, int state);
    private native void nativeMotionEvent(long handle, int actionMasked, int actionIndex, int pointerCount,
                                          int[] pointerIds, int[] toolTypes, float[] xs, float[] ys, float[] pressures,
                                          float scrollX, float scrollY, int buttonState, int metaState, long eventTimeNanos);
    private native void nativeKeyEvent(long handle, int action, int keyCode, int unicodeChar,
                                       int metaState, int repeatCount, long eventTimeNanos);
    private native void nativeGamepadConnected(long handle, long controllerId, String name,
                                               int vendorId, int productId, boolean hasRumble);
    private native void nativeGamepadDisconnected(long handle, long controllerId);
    private native void nativeGamepadButton(long handle, long controllerId, int action, int keyCode, long eventTimeNanos);
    private native void nativeGamepadMotion(long handle, long controllerId, int[] axes, float[] values,
                                            int count, long eventTimeNanos);
    private native void nativeImeEvent(long handle, int kind, String text, int argA, int argB);
    private native void nativeAppearance(long handle, int colorScheme, boolean highContrast,
                                         boolean reducedMotion, int accentArgb);
    private native boolean nativeBackPressed(long handle);
    private native void nativeClipboardReply(long handle, long reqId, String textOrNull);
    private native void nativeFileDialogReply(long handle, long reqId, String[] paths);
    private native void nativeOpenUriReply(long handle, long reqId, boolean opened);
    private native void nativeDestroy(long handle);
}
