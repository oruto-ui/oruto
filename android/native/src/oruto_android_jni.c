#include "oruto_android_bridge.h"

#include <android/log.h>
#include <android/native_window_jni.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>

#ifdef ORUTO_ENABLE_NATIVE_ACTIVITY
#include <android/native_activity.h>
#endif

#define LOG_TAG "OrutoAndroidJni"

typedef struct OrutoBridgeCtx {
    jobject bridge_global;
    OrutoAndroidCallbacks callbacks;
    int64_t session_handle;
} OrutoBridgeCtx;

static JavaVM* g_vm = NULL;
static jclass g_bridge_class = NULL;
static jmethodID g_mid_show_ime = NULL;
static jmethodID g_mid_hide_ime = NULL;
static jmethodID g_mid_update_ime_selection = NULL;
static jmethodID g_mid_read_clipboard = NULL;
static jmethodID g_mid_write_clipboard = NULL;
static jmethodID g_mid_open_uri = NULL;
static jmethodID g_mid_open_file_dialog = NULL;
static jmethodID g_mid_request_finish = NULL;
static jmethodID g_mid_a11y_changed = NULL;

static pthread_mutex_t g_isolate_mutex = PTHREAD_MUTEX_INITIALIZER;
static graal_isolate_t* g_isolate = NULL;
static pthread_key_t g_graal_thread_key;
static pthread_key_t g_jni_thread_key;
static pthread_once_t g_keys_once = PTHREAD_ONCE_INIT;

static void detach_graal_thread_cb(void* value) {
    if (value != NULL) {
        graal_detach_thread((graal_isolatethread_t*)value);
    }
}

static void detach_jni_thread_cb(void* value) {
    if (value != NULL && g_vm != NULL) {
        (*g_vm)->DetachCurrentThread(g_vm);
    }
}

static void init_tls_keys(void) {
    pthread_key_create(&g_graal_thread_key, detach_graal_thread_cb);
    pthread_key_create(&g_jni_thread_key, detach_jni_thread_cb);
}

static void log_and_clear_jni_exception(JNIEnv* env, const char* context) {
    if ((*env)->ExceptionCheck(env)) {
        __android_log_write(ANDROID_LOG_ERROR, LOG_TAG, context);
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

static graal_isolatethread_t* acquire_graal_thread(void) {
    pthread_once(&g_keys_once, init_tls_keys);
    pthread_mutex_lock(&g_isolate_mutex);
    if (g_isolate == NULL) {
        graal_isolatethread_t* initial = NULL;
        int rc = graal_create_isolate(NULL, &g_isolate, &initial);
        if (rc != 0 || g_isolate == NULL || initial == NULL) {
            pthread_mutex_unlock(&g_isolate_mutex);
            __android_log_write(ANDROID_LOG_ERROR, LOG_TAG, "graal_create_isolate failed");
            return NULL;
        }
        pthread_setspecific(g_graal_thread_key, initial);
        pthread_mutex_unlock(&g_isolate_mutex);
        return initial;
    }
    graal_isolatethread_t* thread = graal_get_current_thread(g_isolate);
    if (thread == NULL) {
        if (graal_attach_thread(g_isolate, &thread) != 0 || thread == NULL) {
            pthread_mutex_unlock(&g_isolate_mutex);
            __android_log_write(ANDROID_LOG_ERROR, LOG_TAG, "graal_attach_thread failed");
            return NULL;
        }
        pthread_setspecific(g_graal_thread_key, thread);
    }
    pthread_mutex_unlock(&g_isolate_mutex);
    return thread;
}

static JNIEnv* acquire_jni_env(void) {
    pthread_once(&g_keys_once, init_tls_keys);
    if (g_vm == NULL) return NULL;
    JNIEnv* env = NULL;
    jint status = (*g_vm)->GetEnv(g_vm, (void**)&env, JNI_VERSION_1_6);
    if (status == JNI_OK) return env;
    if (status == JNI_EDETACHED) {
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
            __android_log_write(ANDROID_LOG_ERROR, LOG_TAG, "AttachCurrentThread failed");
            return NULL;
        }
        pthread_setspecific(g_jni_thread_key, (void*)1);
        return env;
    }
    return NULL;
}

/* --- Outgoing C callbacks marshaled asynchronously into OrutoNativeBridge --- */

static void cb_show_ime(void* user_data, int32_t mode, int32_t multiline,
                        int32_t autocorrect, int32_t autocapitalize) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_show_ime,
                           mode, multiline != 0, autocorrect != 0, autocapitalize != 0);
    log_and_clear_jni_exception(env, "Exception in onShowIme");
}

static void cb_hide_ime(void* user_data) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_hide_ime);
    log_and_clear_jni_exception(env, "Exception in onHideIme");
}

static void cb_update_ime_selection(void* user_data, int32_t start, int32_t end,
                                    int32_t comp_start, int32_t comp_end) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_update_ime_selection,
                           start, end, comp_start, comp_end);
    log_and_clear_jni_exception(env, "Exception in onUpdateImeSelection");
}

static void cb_read_clipboard(void* user_data, int64_t req_id) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_read_clipboard, (jlong)req_id);
    log_and_clear_jni_exception(env, "Exception in onReadClipboard");
}

static void cb_write_clipboard(void* user_data, const char* utf8) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    jstring text = (*env)->NewStringUTF(env, utf8 != NULL ? utf8 : "");
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_write_clipboard, text);
    log_and_clear_jni_exception(env, "Exception in onWriteClipboard");
    if (text != NULL) (*env)->DeleteLocalRef(env, text);
}

static void cb_open_uri(void* user_data, int64_t req_id, const char* utf8) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    jstring uri = (*env)->NewStringUTF(env, utf8 != NULL ? utf8 : "");
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_open_uri, (jlong)req_id, uri);
    log_and_clear_jni_exception(env, "Exception in onOpenUri");
    if (uri != NULL) (*env)->DeleteLocalRef(env, uri);
}

static void cb_open_file_dialog(void* user_data, int64_t req_id, int32_t mode,
                                const char* title_utf8, const char* default_name_utf8) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    jstring title = (*env)->NewStringUTF(env, title_utf8 != NULL ? title_utf8 : "");
    jstring name = default_name_utf8 != NULL ? (*env)->NewStringUTF(env, default_name_utf8) : NULL;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_open_file_dialog,
                           (jlong)req_id, mode, title, name);
    log_and_clear_jni_exception(env, "Exception in onOpenFileDialog");
    if (title != NULL) (*env)->DeleteLocalRef(env, title);
    if (name != NULL) (*env)->DeleteLocalRef(env, name);
}

static void cb_request_finish(void* user_data) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_request_finish);
    log_and_clear_jni_exception(env, "Exception in onRequestFinish");
}

static void cb_notify_a11y_changed(void* user_data, int64_t commit_version,
                                   const int64_t* changed_ids, int32_t changed_count,
                                   int64_t focused_node_id) {
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)user_data;
    JNIEnv* env = acquire_jni_env();
    if (env == NULL || ctx == NULL || ctx->bridge_global == NULL) return;
    jlongArray ids = (*env)->NewLongArray(env, changed_count > 0 ? changed_count : 0);
    if (ids != NULL && changed_count > 0 && changed_ids != NULL) {
        (*env)->SetLongArrayRegion(env, ids, 0, changed_count, (const jlong*)changed_ids);
    }
    (*env)->CallVoidMethod(env, ctx->bridge_global, g_mid_a11y_changed,
                           (jlong)commit_version, ids, (jlong)focused_node_id);
    log_and_clear_jni_exception(env, "Exception in onAccessibilityChanged");
    if (ids != NULL) (*env)->DeleteLocalRef(env, ids);
}

/* --- JNI lifecycle --- */

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void* reserved) {
    (void)reserved;
    g_vm = vm;
    JNIEnv* env = NULL;
    if ((*vm)->GetEnv(vm, (void**)&env, JNI_VERSION_1_6) != JNI_OK) {
        return JNI_ERR;
    }
    jclass cls = (*env)->FindClass(env, "org/glavo/oruto/android/OrutoNativeBridge");
    if (cls == NULL) {
        log_and_clear_jni_exception(env, "Cannot find OrutoNativeBridge");
        return JNI_ERR;
    }
    g_bridge_class = (jclass)(*env)->NewGlobalRef(env, cls);
    (*env)->DeleteLocalRef(env, cls);

    g_mid_show_ime = (*env)->GetMethodID(env, g_bridge_class, "onShowIme", "(IZZZ)V");
    g_mid_hide_ime = (*env)->GetMethodID(env, g_bridge_class, "onHideIme", "()V");
    g_mid_update_ime_selection = (*env)->GetMethodID(env, g_bridge_class, "onUpdateImeSelection", "(IIII)V");
    g_mid_read_clipboard = (*env)->GetMethodID(env, g_bridge_class, "onReadClipboard", "(J)V");
    g_mid_write_clipboard = (*env)->GetMethodID(env, g_bridge_class, "onWriteClipboard", "(Ljava/lang/String;)V");
    g_mid_open_uri = (*env)->GetMethodID(env, g_bridge_class, "onOpenUri", "(JLjava/lang/String;)V");
    g_mid_open_file_dialog = (*env)->GetMethodID(env, g_bridge_class, "onOpenFileDialog",
                                                 "(JILjava/lang/String;Ljava/lang/String;)V");
    g_mid_request_finish = (*env)->GetMethodID(env, g_bridge_class, "onRequestFinish", "()V");
    g_mid_a11y_changed = (*env)->GetMethodID(env, g_bridge_class, "onAccessibilityChanged", "(J[JJ)V");

    if (g_mid_show_ime == NULL || g_mid_hide_ime == NULL || g_mid_update_ime_selection == NULL
            || g_mid_read_clipboard == NULL || g_mid_write_clipboard == NULL
            || g_mid_open_uri == NULL || g_mid_open_file_dialog == NULL
            || g_mid_request_finish == NULL || g_mid_a11y_changed == NULL) {
        log_and_clear_jni_exception(env, "Missing callback method on OrutoNativeBridge");
        return JNI_ERR;
    }
    return JNI_VERSION_1_6;
}

/* --- Native entry points called by OrutoNativeBridge --- */

JNIEXPORT jlong JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeStart(
        JNIEnv* env, jobject thiz, jstring app_args, jfloat display_scale,
        jint refresh_rate_hz, jint color_scheme, jboolean high_contrast,
        jboolean reduced_motion, jint accent_argb) {
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return 0;

    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)calloc(1, sizeof(OrutoBridgeCtx));
    if (ctx == NULL) return 0;

    ctx->bridge_global = (*env)->NewGlobalRef(env, thiz);
    ctx->callbacks.user_data = ctx;
    ctx->callbacks.show_ime = cb_show_ime;
    ctx->callbacks.hide_ime = cb_hide_ime;
    ctx->callbacks.update_ime_selection = cb_update_ime_selection;
    ctx->callbacks.read_clipboard = cb_read_clipboard;
    ctx->callbacks.write_clipboard = cb_write_clipboard;
    ctx->callbacks.open_uri = cb_open_uri;
    ctx->callbacks.open_file_dialog = cb_open_file_dialog;
    ctx->callbacks.request_finish = cb_request_finish;
    ctx->callbacks.notify_a11y_changed = cb_notify_a11y_changed;
    ctx->callbacks.display_scale = display_scale;
    ctx->callbacks.refresh_rate_hz = refresh_rate_hz;
    ctx->callbacks.initial_color_scheme = color_scheme;
    ctx->callbacks.initial_high_contrast = high_contrast ? 1 : 0;
    ctx->callbacks.initial_reduced_motion = reduced_motion ? 1 : 0;
    ctx->callbacks.initial_accent_argb = accent_argb;

    const char* args_c = app_args != NULL ? (*env)->GetStringUTFChars(env, app_args, NULL) : "";
    ctx->session_handle = oruto_android_start(thread, &ctx->callbacks, args_c != NULL ? args_c : "");
    if (app_args != NULL && args_c != NULL) {
        (*env)->ReleaseStringUTFChars(env, app_args, args_c);
    }
    if (ctx->session_handle == 0) {
        (*env)->DeleteGlobalRef(env, ctx->bridge_global);
        free(ctx);
        return 0;
    }
    return (jlong)(intptr_t)ctx;
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeSurfaceCreated(
        JNIEnv* env, jobject thiz, jlong handle, jobject surface,
        jint width, jint height, jfloat scale,
        jfloat inset_l, jfloat inset_t, jfloat inset_r, jfloat inset_b) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL || surface == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    ANativeWindow* window = ANativeWindow_fromSurface(env, surface);
    if (window == NULL) return;
    oruto_android_surface_created(thread, ctx->session_handle, window, width, height, scale,
                                  inset_l, inset_t, inset_r, inset_b);
    /* oruto_android_surface_created synchronously acquires its own ref before returning. */
    ANativeWindow_release(window);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeSurfaceChanged(
        JNIEnv* env, jobject thiz, jlong handle,
        jint width, jint height, jfloat scale,
        jfloat inset_l, jfloat inset_t, jfloat inset_r, jfloat inset_b) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_surface_changed(thread, ctx->session_handle, width, height, scale,
                                  inset_l, inset_t, inset_r, inset_b);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeSurfaceDestroyed(
        JNIEnv* env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_surface_destroyed(thread, ctx->session_handle);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeSafeInsetsChanged(
        JNIEnv* env, jobject thiz, jlong handle,
        jfloat inset_l, jfloat inset_t, jfloat inset_r, jfloat inset_b) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_safe_insets_changed(thread, ctx->session_handle, inset_l, inset_t, inset_r, inset_b);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeLifecycle(
        JNIEnv* env, jobject thiz, jlong handle, jint state) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_lifecycle(thread, ctx->session_handle, state);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeMotionEvent(
        JNIEnv* env, jobject thiz, jlong handle,
        jint action_masked, jint action_index, jint pointer_count,
        jintArray pointer_ids, jintArray tool_types,
        jfloatArray xs, jfloatArray ys, jfloatArray pressures,
        jfloat scroll_x, jfloat scroll_y, jint button_state, jint meta_state, jlong event_time_nanos) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL || pointer_count <= 0) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;

    jint* ids_ptr = (*env)->GetIntArrayElements(env, pointer_ids, NULL);
    jint* tools_ptr = (*env)->GetIntArrayElements(env, tool_types, NULL);
    jfloat* xs_ptr = (*env)->GetFloatArrayElements(env, xs, NULL);
    jfloat* ys_ptr = (*env)->GetFloatArrayElements(env, ys, NULL);
    jfloat* ps_ptr = (*env)->GetFloatArrayElements(env, pressures, NULL);

    OrutoAndroidMotionBatch batch;
    memset(&batch, 0, sizeof(batch));
    batch.action_masked = action_masked;
    batch.action_index = action_index;
    batch.pointer_count = pointer_count;
    batch.button_state = button_state;
    batch.meta_state = meta_state;
    batch.scroll_x = scroll_x;
    batch.scroll_y = scroll_y;
    batch.event_time_nanos = event_time_nanos;
    batch.pointer_ids = ids_ptr;
    batch.tool_types = tools_ptr;
    batch.xs = xs_ptr;
    batch.ys = ys_ptr;
    batch.pressures = ps_ptr;

    oruto_android_motion_event(thread, ctx->session_handle, &batch);

    if (ids_ptr != NULL) (*env)->ReleaseIntArrayElements(env, pointer_ids, ids_ptr, JNI_ABORT);
    if (tools_ptr != NULL) (*env)->ReleaseIntArrayElements(env, tool_types, tools_ptr, JNI_ABORT);
    if (xs_ptr != NULL) (*env)->ReleaseFloatArrayElements(env, xs, xs_ptr, JNI_ABORT);
    if (ys_ptr != NULL) (*env)->ReleaseFloatArrayElements(env, ys, ys_ptr, JNI_ABORT);
    if (ps_ptr != NULL) (*env)->ReleaseFloatArrayElements(env, pressures, ps_ptr, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeKeyEvent(
        JNIEnv* env, jobject thiz, jlong handle,
        jint action, jint key_code, jint unicode_char, jint meta_state, jint repeat_count, jlong event_time_nanos) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_key_event(thread, ctx->session_handle, action, key_code, unicode_char,
                            meta_state, repeat_count, event_time_nanos);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeGamepadConnected(
        JNIEnv* env, jobject thiz, jlong handle,
        jlong controller_id, jstring name, jint vendor_id, jint product_id, jboolean has_rumble) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    const char* name_c = name != NULL ? (*env)->GetStringUTFChars(env, name, NULL) : "Gamepad";
    oruto_android_gamepad_connected(thread, ctx->session_handle, controller_id,
                                    name_c != NULL ? name_c : "Gamepad",
                                    vendor_id, product_id, has_rumble ? 1 : 0);
    if (name != NULL && name_c != NULL) (*env)->ReleaseStringUTFChars(env, name, name_c);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeGamepadDisconnected(
        JNIEnv* env, jobject thiz, jlong handle, jlong controller_id) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_gamepad_disconnected(thread, ctx->session_handle, controller_id);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeGamepadButton(
        JNIEnv* env, jobject thiz, jlong handle,
        jlong controller_id, jint action, jint key_code, jlong event_time_nanos) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_gamepad_button(thread, ctx->session_handle, controller_id, action, key_code, event_time_nanos);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeGamepadMotion(
        JNIEnv* env, jobject thiz, jlong handle,
        jlong controller_id, jintArray axes, jfloatArray values, jint count, jlong event_time_nanos) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL || count <= 0) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    jint* axes_ptr = (*env)->GetIntArrayElements(env, axes, NULL);
    jfloat* vals_ptr = (*env)->GetFloatArrayElements(env, values, NULL);
    oruto_android_gamepad_motion(thread, ctx->session_handle, controller_id,
                                 axes_ptr, vals_ptr, count, event_time_nanos);
    if (axes_ptr != NULL) (*env)->ReleaseIntArrayElements(env, axes, axes_ptr, JNI_ABORT);
    if (vals_ptr != NULL) (*env)->ReleaseFloatArrayElements(env, values, vals_ptr, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeImeEvent(
        JNIEnv* env, jobject thiz, jlong handle,
        jint kind, jstring text, jint arg_a, jint arg_b) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    const char* text_c = text != NULL ? (*env)->GetStringUTFChars(env, text, NULL) : "";
    oruto_android_ime_event(thread, ctx->session_handle, kind, text_c != NULL ? text_c : "", arg_a, arg_b);
    if (text != NULL && text_c != NULL) (*env)->ReleaseStringUTFChars(env, text, text_c);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeAppearance(
        JNIEnv* env, jobject thiz, jlong handle,
        jint color_scheme, jboolean high_contrast, jboolean reduced_motion, jint accent_argb) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_appearance_with_accent(thread, ctx->session_handle, color_scheme,
                                         high_contrast ? 1 : 0, reduced_motion ? 1 : 0, accent_argb);
}

JNIEXPORT jboolean JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeBackPressed(
        JNIEnv* env, jobject thiz, jlong handle) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return JNI_FALSE;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return JNI_FALSE;
    return oruto_android_back_pressed(thread, ctx->session_handle) != 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeClipboardReply(
        JNIEnv* env, jobject thiz, jlong handle, jlong req_id, jstring text_or_null) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    const char* text_c = text_or_null != NULL ? (*env)->GetStringUTFChars(env, text_or_null, NULL) : NULL;
    oruto_android_clipboard_reply(thread, ctx->session_handle, req_id, text_c);
    if (text_or_null != NULL && text_c != NULL) (*env)->ReleaseStringUTFChars(env, text_or_null, text_c);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeFileDialogReply(
        JNIEnv* env, jobject thiz, jlong handle, jlong req_id, jobjectArray paths_array) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    jsize count = paths_array != NULL ? (*env)->GetArrayLength(env, paths_array) : 0;
    const char** c_paths = count > 0 ? (const char**)calloc((size_t)count, sizeof(const char*)) : NULL;
    jstring* j_strings = count > 0 ? (jstring*)calloc((size_t)count, sizeof(jstring)) : NULL;
    for (jsize i = 0; i < count; i++) {
        j_strings[i] = (jstring)(*env)->GetObjectArrayElement(env, paths_array, i);
        c_paths[i] = j_strings[i] != NULL ? (*env)->GetStringUTFChars(env, j_strings[i], NULL) : NULL;
    }
    oruto_android_file_dialog_reply(thread, ctx->session_handle, req_id, c_paths, count);
    for (jsize i = 0; i < count; i++) {
        if (j_strings[i] != NULL && c_paths[i] != NULL) {
            (*env)->ReleaseStringUTFChars(env, j_strings[i], c_paths[i]);
        }
        if (j_strings[i] != NULL) {
            (*env)->DeleteLocalRef(env, j_strings[i]);
        }
    }
    free((void*)c_paths);
    free(j_strings);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeOpenUriReply(
        JNIEnv* env, jobject thiz, jlong handle, jlong req_id, jboolean opened) {
    (void)env;
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    oruto_android_open_uri_reply(thread, ctx->session_handle, req_id, opened ? 1 : 0);
}

JNIEXPORT void JNICALL
Java_org_glavo_oruto_android_OrutoNativeBridge_nativeDestroy(
        JNIEnv* env, jobject thiz, jlong handle) {
    (void)thiz;
    OrutoBridgeCtx* ctx = (OrutoBridgeCtx*)(intptr_t)handle;
    if (ctx == NULL) return;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL) {
        oruto_android_destroy(thread, ctx->session_handle);
    }
    if (ctx->bridge_global != NULL) {
        (*env)->DeleteGlobalRef(env, ctx->bridge_global);
    }
    free(ctx);
}

#ifdef ORUTO_ENABLE_NATIVE_ACTIVITY
static void na_window_created(ANativeActivity* activity, ANativeWindow* window) {
    int64_t handle = (int64_t)(intptr_t)activity->instance;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL || handle == 0) return;
    oruto_android_surface_created(thread, handle, window,
                                  ANativeWindow_getWidth(window), ANativeWindow_getHeight(window),
                                  1.0f, 0.0f, 0.0f, 0.0f, 0.0f);
}

static void na_window_destroyed(ANativeActivity* activity, ANativeWindow* window) {
    (void)window;
    int64_t handle = (int64_t)(intptr_t)activity->instance;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL || handle == 0) return;
    oruto_android_surface_destroyed(thread, handle);
}

static void na_start(ANativeActivity* activity) {
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL) oruto_android_lifecycle(thread, (int64_t)(intptr_t)activity->instance, ORUTO_ANDROID_LIFECYCLE_STARTED);
}

static void na_resume(ANativeActivity* activity) {
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL) oruto_android_lifecycle(thread, (int64_t)(intptr_t)activity->instance, ORUTO_ANDROID_LIFECYCLE_RESUMED);
}

static void na_pause(ANativeActivity* activity) {
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL) oruto_android_lifecycle(thread, (int64_t)(intptr_t)activity->instance, ORUTO_ANDROID_LIFECYCLE_PAUSED);
}

static void na_stop(ANativeActivity* activity) {
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL) oruto_android_lifecycle(thread, (int64_t)(intptr_t)activity->instance, ORUTO_ANDROID_LIFECYCLE_STOPPED);
}

static void na_destroy(ANativeActivity* activity) {
    int64_t handle = (int64_t)(intptr_t)activity->instance;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread != NULL && handle != 0) oruto_android_destroy(thread, handle);
    activity->instance = NULL;
}

JNIEXPORT void ANativeActivity_onCreate(ANativeActivity* activity, void* saved_state, size_t saved_state_size) {
    (void)saved_state;
    (void)saved_state_size;
    graal_isolatethread_t* thread = acquire_graal_thread();
    if (thread == NULL) return;
    OrutoAndroidCallbacks cb;
    memset(&cb, 0, sizeof(cb));
    cb.display_scale = 1.0f;
    cb.refresh_rate_hz = 60;
    int64_t handle = oruto_android_start(thread, &cb, "");
    activity->instance = (void*)(intptr_t)handle;
    activity->callbacks->onNativeWindowCreated = na_window_created;
    activity->callbacks->onNativeWindowDestroyed = na_window_destroyed;
    activity->callbacks->onStart = na_start;
    activity->callbacks->onResume = na_resume;
    activity->callbacks->onPause = na_pause;
    activity->callbacks->onStop = na_stop;
    activity->callbacks->onDestroy = na_destroy;
}
#endif
