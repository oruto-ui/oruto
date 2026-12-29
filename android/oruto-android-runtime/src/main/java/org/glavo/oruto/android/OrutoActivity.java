package org.glavo.oruto.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.view.Display;
import android.view.inputmethod.InputMethodManager;
import androidx.activity.ComponentActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/// Drop-in Android Activity shell hosting an Oruto GraalVM Native Image application.
public class OrutoActivity extends ComponentActivity implements OrutoNativeBridge.Listener {
    private static final int LIFECYCLE_CREATED = 0;
    private static final int LIFECYCLE_STARTED = 1;
    private static final int LIFECYCLE_RESUMED = 2;
    private static final int LIFECYCLE_PAUSED = 3;
    private static final int LIFECYCLE_STOPPED = 4;
    private static final int LIFECYCLE_DESTROYED = 5;

    private OrutoNativeBridge bridge;
    private OrutoSurfaceView surfaceView;
    private long pendingFileRequestId;
    private ActivityResultLauncher<String[]> openDocumentsLauncher;
    private ActivityResultLauncher<String> createDocumentLauncher;

    /// Subclasses may override to supply startup arguments separated by newlines.
    protected String appArguments() {
        return "";
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        openDocumentsLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenMultipleDocuments(),
                this::deliverFileDialogUris);
        createDocumentLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("*/*"),
                uri -> deliverFileDialogUris(uri == null ? List.of() : List.of(uri)));

        bridge = new OrutoNativeBridge(this);
        float scale = getResources().getDisplayMetrics().density;
        Display display = getDisplay();
        int refreshHz = display != null ? Math.max(1, Math.round(display.getRefreshRate())) : 60;
        Configuration cfg = getResources().getConfiguration();
        bridge.start(appArguments(), scale, refreshHz,
                colorScheme(cfg), isHighContrast(), isReducedMotion(), accentColorArgb());
        bridge.lifecycle(LIFECYCLE_CREATED);

        surfaceView = new OrutoSurfaceView(this, bridge);
        setContentView(surfaceView);

        ViewCompat.setOnApplyWindowInsetsListener(surfaceView, (view, windowInsets) -> {
            int mask = WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout()
                    | WindowInsetsCompat.Type.ime();
            Insets insets = windowInsets.getInsets(mask);
            float density = getResources().getDisplayMetrics().density;
            float safeScale = density > 0f ? density : 1f;
            surfaceView.updateSafeInsets(
                    insets.left / safeScale,
                    insets.top / safeScale,
                    insets.right / safeScale,
                    insets.bottom / safeScale);
            return windowInsets;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (!bridge.backPressed()) {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                    setEnabled(true);
                }
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        bridge.lifecycle(LIFECYCLE_STARTED);
    }

    @Override
    protected void onResume() {
        super.onResume();
        bridge.appearance(colorScheme(getResources().getConfiguration()), isHighContrast(), isReducedMotion(),
                accentColorArgb());
        bridge.lifecycle(LIFECYCLE_RESUMED);
    }

    @Override
    protected void onPause() {
        bridge.lifecycle(LIFECYCLE_PAUSED);
        super.onPause();
    }

    @Override
    protected void onStop() {
        bridge.lifecycle(LIFECYCLE_STOPPED);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        bridge.lifecycle(LIFECYCLE_DESTROYED);
        bridge.destroy();
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        bridge.appearance(colorScheme(newConfig), isHighContrast(), isReducedMotion(), accentColorArgb());
    }

    @Override
    public void onShowIme(int mode, boolean multiline, boolean autocorrect, boolean autocapitalize) {
        surfaceView.configureIme(mode, multiline, autocorrect, autocapitalize);
        surfaceView.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.restartInput(surfaceView);
            imm.showSoftInput(surfaceView, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    @Override
    public void onHideIme() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(surfaceView.getWindowToken(), 0);
        }
    }

    @Override
    public void onUpdateImeSelection(int start, int end, int compStart, int compEnd) {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.updateSelection(surfaceView, start, end, compStart, compEnd);
        }
    }

    @Override
    public void onReadClipboard(long requestId) {
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        String text = null;
        if (manager != null && manager.hasPrimaryClip()) {
            ClipData clip = manager.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence value = clip.getItemAt(0).coerceToText(this);
                if (value != null) text = value.toString();
            }
        }
        bridge.clipboardReply(requestId, text);
    }

    @Override
    public void onWriteClipboard(String text) {
        ClipboardManager manager = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (manager != null) {
            manager.setPrimaryClip(ClipData.newPlainText("Oruto", text));
        }
    }

    @Override
    public void onOpenUri(long requestId, String uri) {
        boolean opened;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
            opened = true;
        } catch (RuntimeException unavailable) {
            opened = false;
        }
        bridge.openUriReply(requestId, opened);
    }

    @Override
    public void onOpenFileDialog(long requestId, int mode, String title, String defaultName) {
        pendingFileRequestId = requestId;
        if (mode == 2) { // SAVE_FILE
            createDocumentLauncher.launch(defaultName == null ? "document" : defaultName);
        } else {
            openDocumentsLauncher.launch(new String[]{"*/*"});
        }
    }

    @Override
    public void onRequestFinish() {
        finish();
    }

    @Override
    public void onAccessibilityChanged(long commitVersion, long[] changedIds, long focusedNodeId) {
        // Subclasses integrating AccessibilityNodeProvider can hook incremental notifications here.
    }

    private void deliverFileDialogUris(List<Uri> uris) {
        long requestId = pendingFileRequestId;
        pendingFileRequestId = 0L;
        if (requestId == 0L) return;
        List<String> paths = new ArrayList<>(uris.size());
        File stagingDir = new File(getCacheDir(), "oruto-saf");
        stagingDir.mkdirs();
        for (Uri uri : uris) {
            String staged = copyUriToCache(uri, stagingDir);
            if (staged != null) paths.add(staged);
        }
        bridge.fileDialogReply(requestId, paths.toArray(new String[0]));
    }

    private String copyUriToCache(Uri uri, File dir) {
        String name = queryDisplayName(uri);
        File target = new File(dir, System.nanoTime() + "-" + name);
        try (InputStream in = getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(target)) {
            if (in == null) return null;
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) >= 0) {
                out.write(buf, 0, read);
            }
            return target.getAbsolutePath();
        } catch (Exception ignored) {
            return null;
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor cursor = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String value = cursor.getString(0);
                if (value != null && !value.isEmpty()) return value.replace('/', '_');
            }
        } catch (Exception ignored) {
            // Fall through to default file name.
        }
        return "document";
    }

    private int colorScheme(Configuration config) {
        int mode = config.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES ? 1 : 0;
    }

    private boolean isReducedMotion() {
        float scale = Settings.Global.getFloat(
                getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
        return scale == 0f;
    }

    private boolean isHighContrast() {
        return Settings.Secure.getInt(getContentResolver(), "high_text_contrast_enabled", 0) != 0;
    }

    private int accentColorArgb() {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            return getColor(android.R.color.system_accent1_500);
        }
        return 0;
    }
}
