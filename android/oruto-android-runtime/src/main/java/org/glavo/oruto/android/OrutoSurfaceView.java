package org.glavo.oruto.android;

import android.content.Context;
import android.text.InputType;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;

/// SurfaceView hosting an Oruto native surface and forwarding touch, stylus, mouse, key, gamepad, and IME events.
public final class OrutoSurfaceView extends SurfaceView implements SurfaceHolder.Callback2 {
    private static final int[] GAMEPAD_AXES = {
            MotionEvent.AXIS_X,
            MotionEvent.AXIS_Y,
            MotionEvent.AXIS_Z,
            MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_LTRIGGER,
            MotionEvent.AXIS_RTRIGGER,
            MotionEvent.AXIS_BRAKE,
            MotionEvent.AXIS_GAS,
            MotionEvent.AXIS_HAT_X,
            MotionEvent.AXIS_HAT_Y
    };

    private final OrutoNativeBridge bridge;
    private float insetLeft;
    private float insetTop;
    private float insetRight;
    private float insetBottom;
    private int imeMode;
    private boolean imeMultiline;
    private boolean imeAutocorrect = true;
    private boolean imeAutocapitalize = true;

    public OrutoSurfaceView(Context context, OrutoNativeBridge bridge) {
        super(context);
        this.bridge = bridge;
        setFocusable(true);
        setFocusableInTouchMode(true);
        getHolder().addCallback(this);
    }

    public void updateSafeInsets(float left, float top, float right, float bottom) {
        insetLeft = left;
        insetTop = top;
        insetRight = right;
        insetBottom = bottom;
        bridge.safeInsetsChanged(left, top, right, bottom);
    }

    public void configureIme(int mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
        imeMode = mode;
        imeMultiline = multiline;
        imeAutocorrect = autocorrect;
        imeAutocapitalize = autocapitalize;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        float scale = getResources().getDisplayMetrics().density;
        bridge.surfaceCreated(holder.getSurface(), getWidth(), getHeight(), scale,
                insetLeft, insetTop, insetRight, insetBottom);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        float scale = getResources().getDisplayMetrics().density;
        bridge.surfaceChanged(width, height, scale, insetLeft, insetTop, insetRight, insetBottom);
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        bridge.surfaceDestroyed();
    }

    @Override
    public void surfaceRedrawNeeded(SurfaceHolder holder) {
        if (getWidth() > 0 && getHeight() > 0) {
            float scale = getResources().getDisplayMetrics().density;
            bridge.surfaceChanged(getWidth(), getHeight(), scale, insetLeft, insetTop, insetRight, insetBottom);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        forwardMotion(event);
        return true;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        int source = event.getSource();
        if ((source & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
                && event.getAction() == MotionEvent.ACTION_MOVE) {
            float[] values = new float[GAMEPAD_AXES.length];
            for (int i = 0; i < GAMEPAD_AXES.length; i++) {
                values[i] = event.getAxisValue(GAMEPAD_AXES[i]);
            }
            bridge.gamepadMotion(event.getDeviceId(), GAMEPAD_AXES, values, GAMEPAD_AXES.length,
                    event.getEventTime() * 1_000_000L);
            return true;
        }
        forwardMotion(event);
        return true;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isGamepadKey(event)) {
            bridge.gamepadButton(event.getDeviceId(), event.getAction(), keyCode,
                    event.getEventTime() * 1_000_000L);
            return true;
        }
        bridge.keyEvent(event.getAction(), keyCode, event.getUnicodeChar(),
                event.getMetaState(), event.getRepeatCount(), event.getEventTime() * 1_000_000L);
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (isGamepadKey(event)) {
            bridge.gamepadButton(event.getDeviceId(), event.getAction(), keyCode,
                    event.getEventTime() * 1_000_000L);
            return true;
        }
        bridge.keyEvent(event.getAction(), keyCode, event.getUnicodeChar(),
                event.getMetaState(), event.getRepeatCount(), event.getEventTime() * 1_000_000L);
        return super.onKeyUp(keyCode, event);
    }

    @Override
    public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
        outAttrs.imeOptions = imeMultiline
                ? EditorInfo.IME_FLAG_NO_EXTRACT_UI
                : (EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        int type = switch (imeMode) {
            case 1 -> InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL; // NUMERIC
            case 2 -> InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD; // PASSWORD
            case 3 -> InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS; // EMAIL
            case 4 -> InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI; // URL
            case 5 -> InputType.TYPE_CLASS_TEXT; // SEARCH
            default -> InputType.TYPE_CLASS_TEXT; // TEXT
        };
        if (imeMultiline && imeMode != 2) {
            type |= InputType.TYPE_TEXT_FLAG_MULTI_LINE;
        }
        if (imeMode != 2 && !imeAutocorrect) {
            type |= InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        }
        if (imeMode != 2 && imeAutocapitalize) {
            type |= InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        }
        outAttrs.inputType = type;
        return new OrutoInputConnection(this, bridge);
    }

    private void forwardMotion(MotionEvent event) {
        int count = event.getPointerCount();
        int[] ids = new int[count];
        int[] tools = new int[count];
        float[] xs = new float[count];
        float[] ys = new float[count];
        float[] pressures = new float[count];
        for (int i = 0; i < count; i++) {
            ids[i] = event.getPointerId(i);
            tools[i] = event.getToolType(i);
            xs[i] = event.getX(i);
            ys[i] = event.getY(i);
            pressures[i] = event.getPressure(i);
        }
        float scrollX = event.getAxisValue(MotionEvent.AXIS_HSCROLL);
        float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
        bridge.motionEvent(event.getActionMasked(), event.getActionIndex(), count,
                ids, tools, xs, ys, pressures, scrollX, scrollY,
                event.getButtonState(), event.getMetaState(), event.getEventTime() * 1_000_000L);
    }

    private static boolean isGamepadKey(KeyEvent event) {
        int source = event.getSource();
        return (source & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                || (source & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD;
    }
}
