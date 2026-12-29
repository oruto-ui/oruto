#ifndef ORUTO_ANDROID_BRIDGE_H
#define ORUTO_ANDROID_BRIDGE_H

#include <stddef.h>
#include <stdint.h>
#include <android/native_window.h>

#ifdef __cplusplus
extern "C" {
#endif

#ifndef __GRAAL_ISOLATE_H
#define __GRAAL_ISOLATE_H
typedef struct __graal_isolate_t graal_isolate_t;
typedef struct __graal_isolatethread_t graal_isolatethread_t;
typedef struct __graal_create_isolate_params_t graal_create_isolate_params_t;

int graal_create_isolate(graal_create_isolate_params_t* params,
                         graal_isolate_t** isolate,
                         graal_isolatethread_t** thread);
int graal_attach_thread(graal_isolate_t* isolate, graal_isolatethread_t** thread);
graal_isolatethread_t* graal_get_current_thread(graal_isolate_t* isolate);
int graal_detach_thread(graal_isolatethread_t* thread);
int graal_tear_down_isolate(graal_isolatethread_t* thread);
#endif

/* Oruto IME event kinds passed to oruto_android_ime_event. */
#define ORUTO_ANDROID_IME_COMMIT_TEXT 1
#define ORUTO_ANDROID_IME_SET_COMPOSING_TEXT 2
#define ORUTO_ANDROID_IME_DELETE_SURROUNDING 3
#define ORUTO_ANDROID_IME_FINISH_COMPOSING 4

/* Oruto Activity lifecycle codes passed to oruto_android_lifecycle. */
#define ORUTO_ANDROID_LIFECYCLE_CREATED 0
#define ORUTO_ANDROID_LIFECYCLE_STARTED 1
#define ORUTO_ANDROID_LIFECYCLE_RESUMED 2
#define ORUTO_ANDROID_LIFECYCLE_PAUSED 3
#define ORUTO_ANDROID_LIFECYCLE_STOPPED 4
#define ORUTO_ANDROID_LIFECYCLE_DESTROYED 5

/* Oruto color scheme codes. */
#define ORUTO_ANDROID_COLOR_SCHEME_LIGHT 0
#define ORUTO_ANDROID_COLOR_SCHEME_DARK 1

/* Oruto file dialog mode codes. */
#define ORUTO_ANDROID_FILE_DIALOG_OPEN_FILE 0
#define ORUTO_ANDROID_FILE_DIALOG_OPEN_MULTIPLE 1
#define ORUTO_ANDROID_FILE_DIALOG_SAVE_FILE 2
#define ORUTO_ANDROID_FILE_DIALOG_SELECT_DIRECTORY 3

/*
 * Outgoing callback table supplied by the Android JNI shell to GraalVM Native Image.
 * Zero implicit padding: LP64 size = 104 bytes, ILP32 size = 64 bytes.
 */
typedef struct OrutoAndroidCallbacks {
    void* user_data;
    void (*show_ime)(void* user_data, int32_t mode, int32_t multiline,
                     int32_t autocorrect, int32_t autocapitalize);
    void (*hide_ime)(void* user_data);
    void (*update_ime_selection)(void* user_data, int32_t start, int32_t end,
                                 int32_t comp_start, int32_t comp_end);
    void (*read_clipboard)(void* user_data, int64_t req_id);
    void (*write_clipboard)(void* user_data, const char* utf8);
    void (*open_uri)(void* user_data, int64_t req_id, const char* utf8);
    void (*open_file_dialog)(void* user_data, int64_t req_id, int32_t mode,
                             const char* title_utf8, const char* default_name_utf8);
    void (*request_finish)(void* user_data);
    void (*notify_a11y_changed)(void* user_data, int64_t commit_version,
                                const int64_t* changed_ids, int32_t changed_count,
                                int64_t focused_node_id);
    float display_scale;
    int32_t refresh_rate_hz;
    int32_t initial_color_scheme;
    int32_t initial_high_contrast;
    int32_t initial_reduced_motion;
    int32_t initial_accent_argb; /* 0 when unavailable; previously reserved0 (offset 100). */
} OrutoAndroidCallbacks;

/*
 * Multi-touch/mouse/scroll batch passed to oruto_android_motion_event.
 * Zero implicit padding: LP64 size = 80 bytes.
 */
typedef struct OrutoAndroidMotionBatch {
    int32_t action_masked;
    int32_t action_index;
    int32_t pointer_count;
    int32_t button_state;
    int32_t meta_state;
    float scroll_x;
    float scroll_y;
    int32_t reserved0;
    int64_t event_time_nanos;
    const int32_t* pointer_ids;
    const int32_t* tool_types;
    const float* xs;
    const float* ys;
    const float* pressures;
} OrutoAndroidMotionBatch;

#if defined(__LP64__)
_Static_assert(sizeof(OrutoAndroidCallbacks) == 104, "OrutoAndroidCallbacks LP64 size mismatch");
_Static_assert(offsetof(OrutoAndroidCallbacks, show_ime) == 8, "show_ime offset mismatch");
_Static_assert(offsetof(OrutoAndroidCallbacks, display_scale) == 80, "display_scale offset mismatch");
_Static_assert(offsetof(OrutoAndroidCallbacks, initial_accent_argb) == 100, "initial_accent_argb offset mismatch");
_Static_assert(sizeof(OrutoAndroidMotionBatch) == 80, "OrutoAndroidMotionBatch LP64 size mismatch");
_Static_assert(offsetof(OrutoAndroidMotionBatch, event_time_nanos) == 32, "event_time_nanos offset mismatch");
_Static_assert(offsetof(OrutoAndroidMotionBatch, pointer_ids) == 40, "pointer_ids offset mismatch");
_Static_assert(offsetof(OrutoAndroidMotionBatch, pressures) == 72, "pressures offset mismatch");
#endif

/* Exported GraalVM Native Image C entry points (implemented by oruto-android-entry). */
int64_t oruto_android_start(graal_isolatethread_t* thread,
                            const OrutoAndroidCallbacks* callbacks,
                            const char* app_args_utf8);

void oruto_android_surface_created(graal_isolatethread_t* thread,
                                   int64_t handle,
                                   ANativeWindow* window,
                                   int32_t width,
                                   int32_t height,
                                   float scale,
                                   float inset_left,
                                   float inset_top,
                                   float inset_right,
                                   float inset_bottom);

void oruto_android_surface_changed(graal_isolatethread_t* thread,
                                   int64_t handle,
                                   int32_t width,
                                   int32_t height,
                                   float scale,
                                   float inset_left,
                                   float inset_top,
                                   float inset_right,
                                   float inset_bottom);

void oruto_android_surface_destroyed(graal_isolatethread_t* thread,
                                     int64_t handle);

void oruto_android_safe_insets_changed(graal_isolatethread_t* thread,
                                       int64_t handle,
                                       float inset_left,
                                       float inset_top,
                                       float inset_right,
                                       float inset_bottom);

void oruto_android_lifecycle(graal_isolatethread_t* thread,
                             int64_t handle,
                             int32_t state);

void oruto_android_motion_event(graal_isolatethread_t* thread,
                                int64_t handle,
                                const OrutoAndroidMotionBatch* batch);

void oruto_android_key_event(graal_isolatethread_t* thread,
                             int64_t handle,
                             int32_t action,
                             int32_t key_code,
                             int32_t unicode_char,
                             int32_t meta_state,
                             int32_t repeat_count,
                             int64_t event_time_nanos);

void oruto_android_gamepad_connected(graal_isolatethread_t* thread,
                                     int64_t handle,
                                     int64_t controller_id,
                                     const char* name_utf8,
                                     int32_t vendor_id,
                                     int32_t product_id,
                                     int32_t has_rumble);

void oruto_android_gamepad_disconnected(graal_isolatethread_t* thread,
                                        int64_t handle,
                                        int64_t controller_id);

void oruto_android_gamepad_button(graal_isolatethread_t* thread,
                                  int64_t handle,
                                  int64_t controller_id,
                                  int32_t action,
                                  int32_t key_code,
                                  int64_t event_time_nanos);

void oruto_android_gamepad_motion(graal_isolatethread_t* thread,
                                  int64_t handle,
                                  int64_t controller_id,
                                  const int32_t* axes,
                                  const float* values,
                                  int32_t count,
                                  int64_t event_time_nanos);

void oruto_android_ime_event(graal_isolatethread_t* thread,
                             int64_t handle,
                             int32_t kind,
                             const char* utf8,
                             int32_t arg_a,
                             int32_t arg_b);

void oruto_android_appearance(graal_isolatethread_t* thread,
                              int64_t handle,
                              int32_t color_scheme,
                              int32_t high_contrast,
                              int32_t reduced_motion);

void oruto_android_appearance_with_accent(graal_isolatethread_t* thread,
                                          int64_t handle,
                                          int32_t color_scheme,
                                          int32_t high_contrast,
                                          int32_t reduced_motion,
                                          int32_t accent_argb);

int32_t oruto_android_back_pressed(graal_isolatethread_t* thread,
                                   int64_t handle);

void oruto_android_clipboard_reply(graal_isolatethread_t* thread,
                                   int64_t handle,
                                   int64_t req_id,
                                   const char* utf8_or_null);

void oruto_android_file_dialog_reply(graal_isolatethread_t* thread,
                                     int64_t handle,
                                     int64_t req_id,
                                     const char* const* paths_utf8,
                                     int32_t count);

void oruto_android_open_uri_reply(graal_isolatethread_t* thread,
                                  int64_t handle,
                                  int64_t req_id,
                                  int32_t opened);

void oruto_android_destroy(graal_isolatethread_t* thread,
                           int64_t handle);

#ifdef __cplusplus
}
#endif

#endif /* ORUTO_ANDROID_BRIDGE_H */
