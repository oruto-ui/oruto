package org.glavo.oruto.platform.sdl3.internal;

import java.lang.foreign.*;
import java.lang.invoke.MethodHandle;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import static java.lang.foreign.ValueLayout.*;

/// SDL 3.2 C entry points. SDLCALL uses the default C ABI on all supported targets.
@NotNullByDefault
final class SDL3Bindings implements AutoCloseable {
    /// Native size_t carrier.
    private static final ValueLayout SIZE_T = ADDRESS.byteSize() == 4 ? JAVA_INT : JAVA_LONG;
    /// Default C linker.
    private static final Linker LINKER = Linker.nativeLinker();
    /// Resolved loader argument used to retain outstanding native dialog workers.
    final String libraryName;
    /// Keeps the library loaded until all calls have ended.
    private final Arena library;
    /// SDL_GetVersion.
    private final MethodHandle getVersion;
    /// SDL_GetError.
    private final MethodHandle getError;
    /// SDL_ClearError.
    private final MethodHandle clearError;
    /// SDL_SetHint.
    private final MethodHandle setHint;
    /// SDL_Init.
    private final MethodHandle init;
    /// SDL_InitSubSystem.
    private final MethodHandle initSubSystem;
    /// SDL_QuitSubSystem.
    private final MethodHandle quitSubSystem;
    /// SDL_Quit.
    private final MethodHandle quit;
    /// SDL_free.
    private final MethodHandle free;
    /// SDL_CreateProperties.
    private final MethodHandle createProperties;
    /// SDL_DestroyProperties.
    private final MethodHandle destroyProperties;
    /// SDL_SetStringProperty.
    private final MethodHandle setStringProperty;
    /// SDL_SetNumberProperty.
    private final MethodHandle setNumberProperty;
    /// SDL_SetBooleanProperty.
    private final MethodHandle setBooleanProperty;
    /// SDL_SetPointerProperty.
    private final MethodHandle setPointerProperty;
    /// SDL_RegisterEvents.
    private final MethodHandle registerEvents;
    /// SDL_PushEvent.
    private final MethodHandle pushEvent;
    /// SDL_PollEvent.
    private final MethodHandle pollEvent;
    /// SDL_WaitEvent.
    private final MethodHandle waitEvent;
    /// SDL_WaitEventTimeout.
    private final MethodHandle waitEventTimeout;
    /// SDL_CreateWindowWithProperties.
    private final MethodHandle createWindowWithProperties;
    /// SDL_CreatePopupWindow.
    private final MethodHandle createPopupWindow;
    /// SDL_DestroyWindow.
    private final MethodHandle destroyWindow;
    /// SDL_GetWindowID.
    private final MethodHandle getWindowID;
    /// SDL_SetWindowTitle.
    private final MethodHandle setWindowTitle;
    /// SDL_ShowWindow.
    private final MethodHandle showWindow;
    /// SDL_HideWindow.
    private final MethodHandle hideWindow;
    /// SDL_SetWindowSize.
    private final MethodHandle setWindowSize;
    /// SDL_GetWindowSize.
    private final MethodHandle getWindowSize;
    /// SDL_GetWindowSizeInPixels.
    private final MethodHandle getWindowSizeInPixels;
    /// SDL_GetWindowDisplayScale.
    private final MethodHandle getWindowDisplayScale;
    /// SDL_GetWindowPixelDensity.
    private final MethodHandle getWindowPixelDensity;
    /// SDL_SetWindowPosition.
    private final MethodHandle setWindowPosition;
    /// SDL_GetWindowPosition.
    private final MethodHandle getWindowPosition;
    /// SDL_SetWindowResizable.
    private final MethodHandle setWindowResizable;
    /// Optional SDL_SetWindowParent.
    private final @Nullable MethodHandle setWindowParent;
    /// Optional SDL_SetWindowModal.
    private final @Nullable MethodHandle setWindowModal;
    /// SDL_SetWindowIcon.
    private final MethodHandle setWindowIcon;
    /// SDL_GetWindowFlags.
    private final MethodHandle getWindowFlags;
    /// SDL_GetDisplayForWindow.
    private final MethodHandle getDisplayForWindow;
    /// SDL_GetDisplayBounds.
    private final MethodHandle getDisplayBounds;
    /// SDL_GetDisplayUsableBounds.
    private final MethodHandle getDisplayUsableBounds;
    /// SDL_GetPrimaryDisplay.
    private final MethodHandle getPrimaryDisplay;
    /// SDL_GetGlobalMouseState.
    private final MethodHandle getGlobalMouseState;
    /// SDL_GetDisplayForPoint.
    private final MethodHandle getDisplayForPoint;
    /// SDL_CreateSurfaceFrom.
    private final MethodHandle createSurfaceFrom;
    /// SDL_DestroySurface.
    private final MethodHandle destroySurface;
    /// SDL_CreateRenderer.
    private final MethodHandle createRenderer;
    /// SDL_DestroyRenderer.
    private final MethodHandle destroyRenderer;
    /// SDL_SetRenderVSync.
    private final MethodHandle setRenderVSync;
    /// SDL_CreateTexture.
    private final MethodHandle createTexture;
    /// SDL_DestroyTexture.
    private final MethodHandle destroyTexture;
    /// SDL_LockTexture.
    private final MethodHandle lockTexture;
    /// SDL_UnlockTexture.
    private final MethodHandle unlockTexture;
    /// SDL_UpdateTexture.
    private final MethodHandle updateTexture;
    /// SDL_RenderClear.
    private final MethodHandle renderClear;
    /// SDL_RenderTexture.
    private final MethodHandle renderTexture;
    /// SDL_RenderPresent.
    private final MethodHandle renderPresent;
    /// SDL_GetWindowSurface.
    private final MethodHandle getWindowSurface;
    /// SDL_UpdateWindowSurface.
    private final MethodHandle updateWindowSurface;
    /// SDL_UpdateWindowSurfaceRects.
    private final MethodHandle updateWindowSurfaceRects;
    /// SDL_DestroyWindowSurface.
    private final MethodHandle destroyWindowSurface;
    /// SDL_ConvertPixels.
    private final MethodHandle convertPixels;
    /// SDL_LockSurface.
    private final MethodHandle lockSurface;
    /// SDL_UnlockSurface.
    private final MethodHandle unlockSurface;
    /// SDL_CreateSystemCursor.
    private final MethodHandle createSystemCursor;
    /// SDL_SetCursor.
    private final MethodHandle setCursor;
    /// SDL_DestroyCursor.
    private final MethodHandle destroyCursor;
    /// SDL_ShowCursor.
    private final MethodHandle showCursor;
    /// SDL_HideCursor.
    private final MethodHandle hideCursor;
    /// SDL_GetDefaultCursor.
    private final MethodHandle getDefaultCursor;
    /// SDL_StartTextInput.
    private final MethodHandle startTextInput;
    /// SDL_StopTextInput.
    private final MethodHandle stopTextInput;
    /// SDL_GetModState.
    private final MethodHandle getModState;
    /// SDL_GetTicksNS.
    private final MethodHandle getTicksNS;
    /// SDL_StartTextInputWithProperties.
    private final MethodHandle startTextInputWithProperties;
    /// SDL_SetTextInputArea.
    private final MethodHandle setTextInputArea;
    /// SDL_SetClipboardData.
    private final MethodHandle setClipboardData;
    /// SDL_ClearClipboardData.
    private final MethodHandle clearClipboardData;
    /// SDL_GetClipboardData.
    private final MethodHandle getClipboardData;
    /// SDL_HasClipboardData.
    private final MethodHandle hasClipboardData;
    /// SDL_GetClipboardMimeTypes.
    private final MethodHandle getClipboardMimeTypes;
    /// SDL_GetClipboardText.
    private final MethodHandle getClipboardText;
    /// SDL_SetClipboardText.
    private final MethodHandle setClipboardText;
    /// SDL_ShowOpenFileDialog.
    private final MethodHandle showOpenFileDialog;
    /// SDL_ShowSaveFileDialog.
    private final MethodHandle showSaveFileDialog;
    /// SDL_ShowOpenFolderDialog.
    private final MethodHandle showOpenFolderDialog;
    /// SDL_CreateTray.
    private final MethodHandle createTray;
    /// SDL_SetTrayIcon.
    private final MethodHandle setTrayIcon;
    /// SDL_SetTrayTooltip.
    private final MethodHandle setTrayTooltip;
    /// SDL_CreateTrayMenu.
    private final MethodHandle createTrayMenu;
    /// SDL_GetTrayMenu.
    private final MethodHandle getTrayMenu;
    /// SDL_InsertTrayEntryAt.
    private final MethodHandle insertTrayEntryAt;
    /// SDL_CreateTraySubmenu.
    private final MethodHandle createTraySubmenu;
    /// SDL_SetTrayEntryCallback.
    private final MethodHandle setTrayEntryCallback;
    /// SDL_RemoveTrayEntry.
    private final MethodHandle removeTrayEntry;
    /// SDL_DestroyTray.
    private final MethodHandle destroyTray;
    /// SDL_SetWindowBordered.
    private final MethodHandle setWindowBordered;
    /// SDL_SetWindowHitTest.
    private final MethodHandle setWindowHitTest;
    /// SDL_SetWindowFullscreen.
    private final MethodHandle setWindowFullscreen;
    /// SDL_SetWindowMinimumSize.
    private final MethodHandle setWindowMinimumSize;
    /// SDL_SetWindowMaximumSize.
    private final MethodHandle setWindowMaximumSize;
    /// SDL_FlashWindow.
    private final MethodHandle flashWindow;
    /// SDL_DisableScreenSaver.
    private final MethodHandle disableScreenSaver;
    /// SDL_EnableScreenSaver.
    private final MethodHandle enableScreenSaver;
    /// SDL_ScreenSaverEnabled.
    private final MethodHandle screenSaverEnabled;
    /// SDL_SetWindowRelativeMouseMode.
    private final MethodHandle setWindowRelativeMouseMode;
    /// SDL_GetWindowRelativeMouseMode.
    private final MethodHandle getWindowRelativeMouseMode;
    /// SDL_MinimizeWindow.
    private final MethodHandle minimizeWindow;
    /// SDL_MaximizeWindow.
    private final MethodHandle maximizeWindow;
    /// SDL_RestoreWindow.
    private final MethodHandle restoreWindow;
    /// SDL_GetDisplays.
    private final MethodHandle getDisplays;
    /// SDL_GetDisplayName.
    private final MethodHandle getDisplayName;
    /// SDL_GetDisplayContentScale.
    private final MethodHandle getDisplayContentScale;
    /// SDL_GetCurrentDisplayMode.
    private final MethodHandle getCurrentDisplayMode;
    /// SDL_GetDisplayProperties.
    private final MethodHandle getDisplayProperties;
    /// SDL_GetWindowProperties.
    private final MethodHandle getWindowProperties;
    /// SDL_GetBooleanProperty.
    private final MethodHandle getBooleanProperty;
    /// SDL_GetFloatProperty.
    private final MethodHandle getFloatProperty;
    /// SDL_GetNumberProperty.
    private final MethodHandle getNumberProperty;
    /// SDL_GetSystemTheme.
    private final MethodHandle getSystemTheme;
    /// SDL_GetPowerInfo.
    private final MethodHandle getPowerInfo;
    /// SDL_OpenURL.
    private final MethodHandle openURL;
    /// SDL_GetGamepads.
    private final MethodHandle getGamepads;
    /// SDL_OpenGamepad.
    private final MethodHandle openGamepad;
    /// SDL_CloseGamepad.
    private final MethodHandle closeGamepad;
    /// SDL_GetGamepadID.
    private final MethodHandle getGamepadID;
    /// SDL_GetGamepadName.
    private final MethodHandle getGamepadName;
    /// SDL_GetGamepadVendor.
    private final MethodHandle getGamepadVendor;
    /// SDL_GetGamepadProduct.
    private final MethodHandle getGamepadProduct;
    /// SDL_GetGamepadType.
    private final MethodHandle getGamepadType;
    /// SDL_RumbleGamepad.
    private final MethodHandle rumbleGamepad;
    /// SDL_RumbleGamepadTriggers.
    private final MethodHandle rumbleGamepadTriggers;
    /// SDL_GetGamepadProperties.
    private final MethodHandle getGamepadProperties;
    /// SDL_SetHintWithPriority.
    private final MethodHandle setHintWithPriority;
    /// SDL_GetCurrentVideoDriver.
    private final MethodHandle getCurrentVideoDriver;

    /// Resolves the full API before initializing any SDL subsystem.
    private SDL3Bindings(String name, Arena arena, SymbolLookup symbols) {
        libraryName = name;
        library = arena;
        getVersion = bind(symbols, "SDL_GetVersion", FunctionDescriptor.of(JAVA_INT));
        getError = bind(symbols, "SDL_GetError", FunctionDescriptor.of(ADDRESS));
        clearError = bind(symbols, "SDL_ClearError", FunctionDescriptor.of(JAVA_BYTE));
        setHint = bind(symbols, "SDL_SetHint", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS));
        init = bind(symbols, "SDL_Init", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT));
        initSubSystem = bind(symbols, "SDL_InitSubSystem", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT));
        quitSubSystem = bind(symbols, "SDL_QuitSubSystem", FunctionDescriptor.ofVoid(JAVA_INT));
        quit = bind(symbols, "SDL_Quit", FunctionDescriptor.ofVoid());
        free = bind(symbols, "SDL_free", FunctionDescriptor.ofVoid(ADDRESS));
        createProperties = bind(symbols, "SDL_CreateProperties", FunctionDescriptor.of(JAVA_INT));
        destroyProperties = bind(symbols, "SDL_DestroyProperties", FunctionDescriptor.ofVoid(JAVA_INT));
        setStringProperty = bind(symbols, "SDL_SetStringProperty", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS, ADDRESS));
        setNumberProperty = bind(symbols, "SDL_SetNumberProperty", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS, JAVA_LONG));
        setBooleanProperty = bind(symbols, "SDL_SetBooleanProperty", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS, JAVA_BYTE));
        setPointerProperty = bind(symbols, "SDL_SetPointerProperty", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS, ADDRESS));
        registerEvents = bind(symbols, "SDL_RegisterEvents", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        pushEvent = bind(symbols, "SDL_PushEvent", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        pollEvent = bind(symbols, "SDL_PollEvent", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        waitEvent = bind(symbols, "SDL_WaitEvent", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        waitEventTimeout = bind(symbols, "SDL_WaitEventTimeout", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT));
        createWindowWithProperties = bind(symbols, "SDL_CreateWindowWithProperties", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        createPopupWindow = bind(symbols, "SDL_CreatePopupWindow", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG));
        destroyWindow = bind(symbols, "SDL_DestroyWindow", FunctionDescriptor.ofVoid(ADDRESS));
        getWindowID = bind(symbols, "SDL_GetWindowID", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        setWindowTitle = bind(symbols, "SDL_SetWindowTitle", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS));
        showWindow = bind(symbols, "SDL_ShowWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        hideWindow = bind(symbols, "SDL_HideWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        setWindowSize = bind(symbols, "SDL_SetWindowSize", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT));
        getWindowSize = bind(symbols, "SDL_GetWindowSize", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS));
        getWindowSizeInPixels = bind(symbols, "SDL_GetWindowSizeInPixels", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS));
        getWindowDisplayScale = bind(symbols, "SDL_GetWindowDisplayScale", FunctionDescriptor.of(JAVA_FLOAT, ADDRESS));
        getWindowPixelDensity = bind(symbols, "SDL_GetWindowPixelDensity", FunctionDescriptor.of(JAVA_FLOAT, ADDRESS));
        setWindowPosition = bind(symbols, "SDL_SetWindowPosition", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT));
        getWindowPosition = bind(symbols, "SDL_GetWindowPosition", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS));
        setWindowResizable = bind(symbols, "SDL_SetWindowResizable", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE));
        setWindowParent = symbols.find("SDL_SetWindowParent")
                .map(addr -> LINKER.downcallHandle(addr, FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS)))
                .orElse(null);
        setWindowModal = symbols.find("SDL_SetWindowModal")
                .map(addr -> LINKER.downcallHandle(addr, FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE)))
                .orElse(null);
        setWindowIcon = bind(symbols, "SDL_SetWindowIcon", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS));
        getWindowFlags = bind(symbols, "SDL_GetWindowFlags", FunctionDescriptor.of(JAVA_LONG, ADDRESS));
        getDisplayForWindow = bind(symbols, "SDL_GetDisplayForWindow", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getDisplayBounds = bind(symbols, "SDL_GetDisplayBounds", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS));
        getDisplayUsableBounds = bind(symbols, "SDL_GetDisplayUsableBounds", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS));
        getPrimaryDisplay = bind(symbols, "SDL_GetPrimaryDisplay", FunctionDescriptor.of(JAVA_INT));
        getGlobalMouseState = bind(symbols, "SDL_GetGlobalMouseState", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        getDisplayForPoint = bind(symbols, "SDL_GetDisplayForPoint", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        createSurfaceFrom = bind(symbols, "SDL_CreateSurfaceFrom", FunctionDescriptor.of(ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
        destroySurface = bind(symbols, "SDL_DestroySurface", FunctionDescriptor.ofVoid(ADDRESS));
        createRenderer = bind(symbols, "SDL_CreateRenderer", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        destroyRenderer = bind(symbols, "SDL_DestroyRenderer", FunctionDescriptor.ofVoid(ADDRESS));
        setRenderVSync = bind(symbols, "SDL_SetRenderVSync", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT));
        createTexture = bind(symbols, "SDL_CreateTexture", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
        destroyTexture = bind(symbols, "SDL_DestroyTexture", FunctionDescriptor.ofVoid(ADDRESS));
        lockTexture = bind(symbols, "SDL_LockTexture", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        unlockTexture = bind(symbols, "SDL_UnlockTexture", FunctionDescriptor.ofVoid(ADDRESS));
        updateTexture = bind(symbols, "SDL_UpdateTexture", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS, JAVA_INT));
        renderClear = bind(symbols, "SDL_RenderClear", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        renderTexture = bind(symbols, "SDL_RenderTexture", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS, ADDRESS));
        renderPresent = bind(symbols, "SDL_RenderPresent", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        getWindowSurface = bind(symbols, "SDL_GetWindowSurface", FunctionDescriptor.of(ADDRESS, ADDRESS));
        updateWindowSurface = bind(symbols, "SDL_UpdateWindowSurface", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        updateWindowSurfaceRects = bind(symbols, "SDL_UpdateWindowSurfaceRects", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_INT));
        destroyWindowSurface = bind(symbols, "SDL_DestroyWindowSurface", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        convertPixels = bind(symbols, "SDL_ConvertPixels", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT, JAVA_INT, ADDRESS, JAVA_INT));
        lockSurface = bind(symbols, "SDL_LockSurface", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        unlockSurface = bind(symbols, "SDL_UnlockSurface", FunctionDescriptor.ofVoid(ADDRESS));
        createSystemCursor = bind(symbols, "SDL_CreateSystemCursor", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        setCursor = bind(symbols, "SDL_SetCursor", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        destroyCursor = bind(symbols, "SDL_DestroyCursor", FunctionDescriptor.ofVoid(ADDRESS));
        showCursor = bind(symbols, "SDL_ShowCursor", FunctionDescriptor.of(JAVA_BYTE));
        hideCursor = bind(symbols, "SDL_HideCursor", FunctionDescriptor.of(JAVA_BYTE));
        getDefaultCursor = bind(symbols, "SDL_GetDefaultCursor", FunctionDescriptor.of(ADDRESS));
        startTextInput = bind(symbols, "SDL_StartTextInput", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        stopTextInput = bind(symbols, "SDL_StopTextInput", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        getModState = bind(symbols, "SDL_GetModState", FunctionDescriptor.of(JAVA_SHORT));
        getTicksNS = bind(symbols, "SDL_GetTicksNS", FunctionDescriptor.of(JAVA_LONG));
        startTextInputWithProperties = bind(symbols, "SDL_StartTextInputWithProperties", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT));
        setTextInputArea = bind(symbols, "SDL_SetTextInputArea", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_INT));
        setClipboardData = bind(symbols, "SDL_SetClipboardData", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS, ADDRESS, SIZE_T));
        clearClipboardData = bind(symbols, "SDL_ClearClipboardData", FunctionDescriptor.of(JAVA_BYTE));
        getClipboardData = bind(symbols, "SDL_GetClipboardData", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        hasClipboardData = bind(symbols, "SDL_HasClipboardData", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        getClipboardMimeTypes = bind(symbols, "SDL_GetClipboardMimeTypes", FunctionDescriptor.of(ADDRESS, ADDRESS));
        getClipboardText = bind(symbols, "SDL_GetClipboardText", FunctionDescriptor.of(ADDRESS));
        setClipboardText = bind(symbols, "SDL_SetClipboardText", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        showOpenFileDialog = bind(symbols, "SDL_ShowOpenFileDialog", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_BYTE));
        showSaveFileDialog = bind(symbols, "SDL_ShowSaveFileDialog", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_INT, ADDRESS));
        showOpenFolderDialog = bind(symbols, "SDL_ShowOpenFolderDialog", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS, ADDRESS, JAVA_BYTE));
        createTray = bind(symbols, "SDL_CreateTray", FunctionDescriptor.of(ADDRESS, ADDRESS, ADDRESS));
        setTrayIcon = bind(symbols, "SDL_SetTrayIcon", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        setTrayTooltip = bind(symbols, "SDL_SetTrayTooltip", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS));
        createTrayMenu = bind(symbols, "SDL_CreateTrayMenu", FunctionDescriptor.of(ADDRESS, ADDRESS));
        getTrayMenu = bind(symbols, "SDL_GetTrayMenu", FunctionDescriptor.of(ADDRESS, ADDRESS));
        insertTrayEntryAt = bind(symbols, "SDL_InsertTrayEntryAt", FunctionDescriptor.of(ADDRESS, ADDRESS, JAVA_INT, ADDRESS, JAVA_INT));
        createTraySubmenu = bind(symbols, "SDL_CreateTraySubmenu", FunctionDescriptor.of(ADDRESS, ADDRESS));
        setTrayEntryCallback = bind(symbols, "SDL_SetTrayEntryCallback", FunctionDescriptor.ofVoid(ADDRESS, ADDRESS, ADDRESS));
        removeTrayEntry = bind(symbols, "SDL_RemoveTrayEntry", FunctionDescriptor.ofVoid(ADDRESS));
        destroyTray = bind(symbols, "SDL_DestroyTray", FunctionDescriptor.ofVoid(ADDRESS));
        setWindowBordered = bind(symbols, "SDL_SetWindowBordered", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE));
        setWindowHitTest = bind(symbols, "SDL_SetWindowHitTest", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, ADDRESS));
        setWindowFullscreen = bind(symbols, "SDL_SetWindowFullscreen", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE));
        setWindowMinimumSize = bind(symbols, "SDL_SetWindowMinimumSize", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT));
        setWindowMaximumSize = bind(symbols, "SDL_SetWindowMaximumSize", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT, JAVA_INT));
        flashWindow = bind(symbols, "SDL_FlashWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_INT));
        disableScreenSaver = bind(symbols, "SDL_DisableScreenSaver", FunctionDescriptor.of(JAVA_BYTE));
        enableScreenSaver = bind(symbols, "SDL_EnableScreenSaver", FunctionDescriptor.of(JAVA_BYTE));
        screenSaverEnabled = bind(symbols, "SDL_ScreenSaverEnabled", FunctionDescriptor.of(JAVA_BYTE));
        setWindowRelativeMouseMode = bind(symbols, "SDL_SetWindowRelativeMouseMode", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_BYTE));
        getWindowRelativeMouseMode = bind(symbols, "SDL_GetWindowRelativeMouseMode", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        minimizeWindow = bind(symbols, "SDL_MinimizeWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        maximizeWindow = bind(symbols, "SDL_MaximizeWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        restoreWindow = bind(symbols, "SDL_RestoreWindow", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        getDisplays = bind(symbols, "SDL_GetDisplays", FunctionDescriptor.of(ADDRESS, ADDRESS));
        getDisplayName = bind(symbols, "SDL_GetDisplayName", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        getDisplayContentScale = bind(symbols, "SDL_GetDisplayContentScale", FunctionDescriptor.of(JAVA_FLOAT, JAVA_INT));
        getCurrentDisplayMode = bind(symbols, "SDL_GetCurrentDisplayMode", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        getDisplayProperties = bind(symbols, "SDL_GetDisplayProperties", FunctionDescriptor.of(JAVA_INT, JAVA_INT));
        getWindowProperties = bind(symbols, "SDL_GetWindowProperties", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getBooleanProperty = bind(symbols, "SDL_GetBooleanProperty", FunctionDescriptor.of(JAVA_BYTE, JAVA_INT, ADDRESS, JAVA_BYTE));
        getFloatProperty = bind(symbols, "SDL_GetFloatProperty", FunctionDescriptor.of(JAVA_FLOAT, JAVA_INT, ADDRESS, JAVA_FLOAT));
        getNumberProperty = bind(symbols, "SDL_GetNumberProperty", FunctionDescriptor.of(JAVA_LONG, JAVA_INT, ADDRESS, JAVA_LONG));
        getSystemTheme = bind(symbols, "SDL_GetSystemTheme", FunctionDescriptor.of(JAVA_INT));
        getPowerInfo = bind(symbols, "SDL_GetPowerInfo", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        openURL = bind(symbols, "SDL_OpenURL", FunctionDescriptor.of(JAVA_BYTE, ADDRESS));
        getGamepads = bind(symbols, "SDL_GetGamepads", FunctionDescriptor.of(ADDRESS, ADDRESS));
        openGamepad = bind(symbols, "SDL_OpenGamepad", FunctionDescriptor.of(ADDRESS, JAVA_INT));
        closeGamepad = bind(symbols, "SDL_CloseGamepad", FunctionDescriptor.ofVoid(ADDRESS));
        getGamepadID = bind(symbols, "SDL_GetGamepadID", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        getGamepadName = bind(symbols, "SDL_GetGamepadName", FunctionDescriptor.of(ADDRESS, ADDRESS));
        getGamepadVendor = bind(symbols, "SDL_GetGamepadVendor", FunctionDescriptor.of(JAVA_SHORT, ADDRESS));
        getGamepadProduct = bind(symbols, "SDL_GetGamepadProduct", FunctionDescriptor.of(JAVA_SHORT, ADDRESS));
        getGamepadType = bind(symbols, "SDL_GetGamepadType", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        rumbleGamepad = bind(symbols, "SDL_RumbleGamepad", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_SHORT, JAVA_SHORT, JAVA_INT));
        rumbleGamepadTriggers = bind(symbols, "SDL_RumbleGamepadTriggers", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, JAVA_SHORT, JAVA_SHORT, JAVA_INT));
        getGamepadProperties = bind(symbols, "SDL_GetGamepadProperties", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        setHintWithPriority = bind(symbols, "SDL_SetHintWithPriority", FunctionDescriptor.of(JAVA_BYTE, ADDRESS, ADDRESS, JAVA_INT));
        getCurrentVideoDriver = bind(symbols, "SDL_GetCurrentVideoDriver", FunctionDescriptor.of(ADDRESS));
    }

    /// Loads the first compatible candidate, closing unsuccessful lookups.
    static SDL3Bindings open(@Nullable String option) {
        var error = new IllegalStateException("No compatible SDL 3.2+ library found");
        for (String name : SDL3LibraryResolver.current(option)) {
            var arena = Arena.ofShared();
            try {
                var bindings = new SDL3Bindings(name, arena, SymbolLookup.libraryLookup(name, arena));
                int version = bindings.getVersion();
                if (version < 3_002_000 || version >= 4_000_000) {
                    throw new IllegalStateException("Unsupported SDL version: " + version);
                }
                return bindings;
            } catch (RuntimeException | LinkageError ex) {
                arena.close();
                error.addSuppressed(ex);
            }
        }
        throw error;
    }

    /// Binds an exported name once.
    private static MethodHandle bind(SymbolLookup symbols, String name, FunctionDescriptor type) {
        return LINKER.downcallHandle(symbols.find(name).orElseThrow(() -> new UnsatisfiedLinkError(name)), type);
    }

    /// Preserves VM errors and identifies failed invocations.
    private static RuntimeException failed(String function, Throwable failure) {
        if (failure instanceof Error error) throw error;
        return new IllegalStateException(function, failure);
    }

    /// Copies a borrowed, null-terminated SDL string.
    static String string(MemorySegment pointer) {
        return pointer.address() == 0 ? "" : pointer.reinterpret(Integer.MAX_VALUE).getString(0);
    }

    /// Reports SDL errors on the calling thread.
    void check(boolean success) {
        if (!success) throw new IllegalStateException("SDL: " + string(getError()));
    }

    /// Requires a non-null result from a creation API.
    MemorySegment require(MemorySegment pointer) {
        check(pointer.address() != 0);
        return pointer;
    }

    /// Releases the shared library handle.
    @Override public void close() { library.close(); }

    /// Calls SDL_GetVersion with its native C signature.
    int getVersion() {
        try {
            return (int) getVersion.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetVersion", failure);
        }
    }

    /// Calls SDL_GetError with its native C signature.
    MemorySegment getError() {
        try {
            return (MemorySegment) getError.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetError", failure);
        }
    }

    /// Calls SDL_ClearError with its native C signature.
    boolean clearError() {
        try {
            return (byte) clearError.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ClearError", failure);
        }
    }

    /// Calls SDL_SetHint with its native C signature.
    boolean setHint(MemorySegment name, MemorySegment value) {
        try {
            return (byte) setHint.invokeExact(name, value) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetHint", failure);
        }
    }

    /// Calls SDL_Init with its native C signature.
    boolean init(int flags) {
        try {
            return (byte) init.invokeExact(flags) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_Init", failure);
        }
    }

    /// Calls SDL_InitSubSystem with its native C signature.
    boolean initSubSystem(int flags) {
        try {
            return (byte) initSubSystem.invokeExact(flags) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_InitSubSystem", failure);
        }
    }

    /// Calls SDL_QuitSubSystem with its native C signature.
    void quitSubSystem(int flags) {
        try {
            quitSubSystem.invokeExact(flags);
        } catch (Throwable failure) {
            throw failed("SDL_QuitSubSystem", failure);
        }
    }

    /// Calls SDL_Quit with its native C signature.
    void quit() {
        try {
            quit.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_Quit", failure);
        }
    }

    /// Calls SDL_free with its native C signature.
    void free(MemorySegment mem) {
        try {
            free.invokeExact(mem);
        } catch (Throwable failure) {
            throw failed("SDL_free", failure);
        }
    }

    /// Calls SDL_CreateProperties with its native C signature.
    int createProperties() {
        try {
            return (int) createProperties.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_CreateProperties", failure);
        }
    }

    /// Calls SDL_DestroyProperties with its native C signature.
    void destroyProperties(int props) {
        try {
            destroyProperties.invokeExact(props);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyProperties", failure);
        }
    }

    /// Calls SDL_SetStringProperty with its native C signature.
    boolean setStringProperty(int props, MemorySegment name, MemorySegment value) {
        try {
            return (byte) setStringProperty.invokeExact(props, name, value) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetStringProperty", failure);
        }
    }

    /// Calls SDL_SetNumberProperty with its native C signature.
    boolean setNumberProperty(int props, MemorySegment name, long value) {
        try {
            return (byte) setNumberProperty.invokeExact(props, name, value) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetNumberProperty", failure);
        }
    }

    /// Calls SDL_SetBooleanProperty with its native C signature.
    boolean setBooleanProperty(int props, MemorySegment name, boolean value) {
        try {
            return (byte) setBooleanProperty.invokeExact(props, name, (byte) (value ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetBooleanProperty", failure);
        }
    }

    /// Calls SDL_SetPointerProperty with its native C signature.
    boolean setPointerProperty(int props, MemorySegment name, MemorySegment value) {
        try {
            return (byte) setPointerProperty.invokeExact(props, name, value) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetPointerProperty", failure);
        }
    }

    /// Calls SDL_RegisterEvents with its native C signature.
    int registerEvents(int numevents) {
        try {
            return (int) registerEvents.invokeExact(numevents);
        } catch (Throwable failure) {
            throw failed("SDL_RegisterEvents", failure);
        }
    }

    /// Calls SDL_PushEvent with its native C signature.
    boolean pushEvent(MemorySegment event) {
        try {
            return (byte) pushEvent.invokeExact(event) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_PushEvent", failure);
        }
    }

    /// Calls SDL_PollEvent with its native C signature.
    boolean pollEvent(MemorySegment event) {
        try {
            return (byte) pollEvent.invokeExact(event) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_PollEvent", failure);
        }
    }

    /// Calls SDL_WaitEvent with its native C signature.
    boolean waitEvent(MemorySegment event) {
        try {
            return (byte) waitEvent.invokeExact(event) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_WaitEvent", failure);
        }
    }

    /// Calls SDL_WaitEventTimeout with its native C signature.
    boolean waitEventTimeout(MemorySegment event, int timeoutMS) {
        try {
            return (byte) waitEventTimeout.invokeExact(event, timeoutMS) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_WaitEventTimeout", failure);
        }
    }

    /// Calls SDL_CreateWindowWithProperties with its native C signature.
    MemorySegment createWindowWithProperties(int props) {
        try {
            return (MemorySegment) createWindowWithProperties.invokeExact(props);
        } catch (Throwable failure) {
            throw failed("SDL_CreateWindowWithProperties", failure);
        }
    }

    /// Calls SDL_CreatePopupWindow with its native C signature.
    MemorySegment createPopupWindow(MemorySegment parent, int offset_x, int offset_y, int w, int h, long flags) {
        try {
            return (MemorySegment) createPopupWindow.invokeExact(parent, offset_x, offset_y, w, h, flags);
        } catch (Throwable failure) {
            throw failed("SDL_CreatePopupWindow", failure);
        }
    }

    /// Calls SDL_DestroyWindow with its native C signature.
    void destroyWindow(MemorySegment window) {
        try {
            destroyWindow.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyWindow", failure);
        }
    }

    /// Calls SDL_GetWindowID with its native C signature.
    int getWindowID(MemorySegment window) {
        try {
            return (int) getWindowID.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowID", failure);
        }
    }

    /// Calls SDL_SetWindowTitle with its native C signature.
    boolean setWindowTitle(MemorySegment window, MemorySegment title) {
        try {
            return (byte) setWindowTitle.invokeExact(window, title) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowTitle", failure);
        }
    }

    /// Calls SDL_ShowWindow with its native C signature.
    boolean showWindow(MemorySegment window) {
        try {
            return (byte) showWindow.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ShowWindow", failure);
        }
    }

    /// Calls SDL_HideWindow with its native C signature.
    boolean hideWindow(MemorySegment window) {
        try {
            return (byte) hideWindow.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_HideWindow", failure);
        }
    }

    /// Calls SDL_SetWindowSize with its native C signature.
    boolean setWindowSize(MemorySegment window, int w, int h) {
        try {
            return (byte) setWindowSize.invokeExact(window, w, h) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowSize", failure);
        }
    }

    /// Calls SDL_GetWindowSize with its native C signature.
    boolean getWindowSize(MemorySegment window, MemorySegment w, MemorySegment h) {
        try {
            return (byte) getWindowSize.invokeExact(window, w, h) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowSize", failure);
        }
    }

    /// Calls SDL_GetWindowSizeInPixels with its native C signature.
    boolean getWindowSizeInPixels(MemorySegment window, MemorySegment w, MemorySegment h) {
        try {
            return (byte) getWindowSizeInPixels.invokeExact(window, w, h) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowSizeInPixels", failure);
        }
    }

    /// Calls SDL_GetWindowDisplayScale with its native C signature.
    float getWindowDisplayScale(MemorySegment window) {
        try {
            return (float) getWindowDisplayScale.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowDisplayScale", failure);
        }
    }

    /// Calls SDL_GetWindowPixelDensity with its native C signature.
    float getWindowPixelDensity(MemorySegment window) {
        try {
            return (float) getWindowPixelDensity.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowPixelDensity", failure);
        }
    }

    /// Calls SDL_SetWindowPosition with its native C signature.
    boolean setWindowPosition(MemorySegment window, int x, int y) {
        try {
            return (byte) setWindowPosition.invokeExact(window, x, y) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowPosition", failure);
        }
    }

    /// Calls SDL_GetWindowPosition with its native C signature.
    boolean getWindowPosition(MemorySegment window, MemorySegment x, MemorySegment y) {
        try {
            return (byte) getWindowPosition.invokeExact(window, x, y) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowPosition", failure);
        }
    }

    /// Calls SDL_SetWindowResizable with its native C signature.
    boolean setWindowResizable(MemorySegment window, boolean resizable) {
        try {
            return (byte) setWindowResizable.invokeExact(window, (byte) (resizable ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowResizable", failure);
        }
    }

    /// Calls optional SDL_SetWindowParent when exported by the loaded SDL3 library.
    boolean setWindowParent(MemorySegment window, MemorySegment parent) {
        if (setWindowParent == null) return false;
        try {
            return (byte) setWindowParent.invokeExact(window, parent) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowParent", failure);
        }
    }

    /// Calls optional SDL_SetWindowModal when exported by the loaded SDL3 library.
    boolean setWindowModal(MemorySegment window, boolean modal) {
        if (setWindowModal == null) return false;
        try {
            return (byte) setWindowModal.invokeExact(window, (byte) (modal ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowModal", failure);
        }
    }

    /// Calls SDL_SetWindowIcon with its native C signature.
    boolean setWindowIcon(MemorySegment window, MemorySegment icon) {
        try {
            return (byte) setWindowIcon.invokeExact(window, icon) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowIcon", failure);
        }
    }

    /// Calls SDL_GetWindowFlags with its native C signature.
    long getWindowFlags(MemorySegment window) {
        try {
            return (long) getWindowFlags.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowFlags", failure);
        }
    }

    /// Calls SDL_GetDisplayForWindow with its native C signature.
    int getDisplayForWindow(MemorySegment window) {
        try {
            return (int) getDisplayForWindow.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayForWindow", failure);
        }
    }

    /// Calls SDL_GetDisplayBounds with its native C signature.
    boolean getDisplayBounds(int displayID, MemorySegment rect) {
        try {
            return (byte) getDisplayBounds.invokeExact(displayID, rect) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayBounds", failure);
        }
    }

    /// Calls SDL_GetDisplayUsableBounds with its native C signature.
    boolean getDisplayUsableBounds(int displayID, MemorySegment rect) {
        try {
            return (byte) getDisplayUsableBounds.invokeExact(displayID, rect) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayUsableBounds", failure);
        }
    }

    /// Calls SDL_GetPrimaryDisplay with its native C signature.
    int getPrimaryDisplay() {
        try {
            return (int) getPrimaryDisplay.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetPrimaryDisplay", failure);
        }
    }

    /// Calls SDL_GetGlobalMouseState with its native C signature.
    int getGlobalMouseState(MemorySegment x, MemorySegment y) {
        try {
            return (int) getGlobalMouseState.invokeExact(x, y);
        } catch (Throwable failure) {
            throw failed("SDL_GetGlobalMouseState", failure);
        }
    }

    /// Calls SDL_GetDisplayForPoint with its native C signature.
    int getDisplayForPoint(MemorySegment point) {
        try {
            return (int) getDisplayForPoint.invokeExact(point);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayForPoint", failure);
        }
    }

    /// Calls SDL_CreateSurfaceFrom with its native C signature.
    MemorySegment createSurfaceFrom(int width, int height, int format, MemorySegment pixels, int pitch) {
        try {
            return (MemorySegment) createSurfaceFrom.invokeExact(width, height, format, pixels, pitch);
        } catch (Throwable failure) {
            throw failed("SDL_CreateSurfaceFrom", failure);
        }
    }

    /// Calls SDL_DestroySurface with its native C signature.
    void destroySurface(MemorySegment surface) {
        try {
            destroySurface.invokeExact(surface);
        } catch (Throwable failure) {
            throw failed("SDL_DestroySurface", failure);
        }
    }

    /// Calls SDL_CreateRenderer with its native C signature.
    MemorySegment createRenderer(MemorySegment window, MemorySegment name) {
        try {
            return (MemorySegment) createRenderer.invokeExact(window, name);
        } catch (Throwable failure) {
            throw failed("SDL_CreateRenderer", failure);
        }
    }

    /// Calls SDL_DestroyRenderer with its native C signature.
    void destroyRenderer(MemorySegment renderer) {
        try {
            destroyRenderer.invokeExact(renderer);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyRenderer", failure);
        }
    }

    /// Calls SDL_SetRenderVSync with its native C signature.
    boolean setRenderVSync(MemorySegment renderer, int vsync) {
        try {
            return (byte) setRenderVSync.invokeExact(renderer, vsync) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetRenderVSync", failure);
        }
    }

    /// Calls SDL_CreateTexture with its native C signature.
    MemorySegment createTexture(MemorySegment renderer, int format, int access, int w, int h) {
        try {
            return (MemorySegment) createTexture.invokeExact(renderer, format, access, w, h);
        } catch (Throwable failure) {
            throw failed("SDL_CreateTexture", failure);
        }
    }

    /// Calls SDL_DestroyTexture with its native C signature.
    void destroyTexture(MemorySegment texture) {
        try {
            destroyTexture.invokeExact(texture);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyTexture", failure);
        }
    }

    /// Calls SDL_LockTexture with its native C signature.
    boolean lockTexture(MemorySegment texture, MemorySegment rect, MemorySegment pixels, MemorySegment pitch) {
        try {
            return (byte) lockTexture.invokeExact(texture, rect, pixels, pitch) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_LockTexture", failure);
        }
    }

    /// Calls SDL_UnlockTexture with its native C signature.
    void unlockTexture(MemorySegment texture) {
        try {
            unlockTexture.invokeExact(texture);
        } catch (Throwable failure) {
            throw failed("SDL_UnlockTexture", failure);
        }
    }

    /// Calls SDL_UpdateTexture with its native C signature.
    boolean updateTexture(MemorySegment texture, MemorySegment rect, MemorySegment pixels, int pitch) {
        try {
            return (byte) updateTexture.invokeExact(texture, rect, pixels, pitch) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_UpdateTexture", failure);
        }
    }

    /// Calls SDL_RenderClear with its native C signature.
    boolean renderClear(MemorySegment renderer) {
        try {
            return (byte) renderClear.invokeExact(renderer) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RenderClear", failure);
        }
    }

    /// Calls SDL_RenderTexture with its native C signature.
    boolean renderTexture(MemorySegment renderer, MemorySegment texture, MemorySegment srcrect, MemorySegment dstrect) {
        try {
            return (byte) renderTexture.invokeExact(renderer, texture, srcrect, dstrect) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RenderTexture", failure);
        }
    }

    /// Calls SDL_RenderPresent with its native C signature.
    boolean renderPresent(MemorySegment renderer) {
        try {
            return (byte) renderPresent.invokeExact(renderer) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RenderPresent", failure);
        }
    }

    /// Calls SDL_GetWindowSurface with its native C signature.
    MemorySegment getWindowSurface(MemorySegment window) {
        try {
            return (MemorySegment) getWindowSurface.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowSurface", failure);
        }
    }

    /// Calls SDL_UpdateWindowSurface with its native C signature.
    boolean updateWindowSurface(MemorySegment window) {
        try {
            return (byte) updateWindowSurface.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_UpdateWindowSurface", failure);
        }
    }

    /// Calls SDL_UpdateWindowSurfaceRects with its native C signature.
    boolean updateWindowSurfaceRects(MemorySegment window, MemorySegment rects, int numrects) {
        try {
            return (byte) updateWindowSurfaceRects.invokeExact(window, rects, numrects) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_UpdateWindowSurfaceRects", failure);
        }
    }

    /// Calls SDL_DestroyWindowSurface with its native C signature.
    boolean destroyWindowSurface(MemorySegment window) {
        try {
            return (byte) destroyWindowSurface.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_DestroyWindowSurface", failure);
        }
    }

    /// Calls SDL_ConvertPixels with its native C signature.
    boolean convertPixels(int width, int height, int src_format, MemorySegment src, int src_pitch, int dst_format, MemorySegment dst, int dst_pitch) {
        try {
            return (byte) convertPixels.invokeExact(width, height, src_format, src, src_pitch, dst_format, dst, dst_pitch) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ConvertPixels", failure);
        }
    }

    /// Calls SDL_LockSurface with its native C signature.
    boolean lockSurface(MemorySegment surface) {
        try {
            return (byte) lockSurface.invokeExact(surface) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_LockSurface", failure);
        }
    }

    /// Calls SDL_UnlockSurface with its native C signature.
    void unlockSurface(MemorySegment surface) {
        try {
            unlockSurface.invokeExact(surface);
        } catch (Throwable failure) {
            throw failed("SDL_UnlockSurface", failure);
        }
    }

    /// Calls SDL_CreateSystemCursor with its native C signature.
    MemorySegment createSystemCursor(int id) {
        try {
            return (MemorySegment) createSystemCursor.invokeExact(id);
        } catch (Throwable failure) {
            throw failed("SDL_CreateSystemCursor", failure);
        }
    }

    /// Calls SDL_SetCursor with its native C signature.
    boolean setCursor(MemorySegment cursor) {
        try {
            return (byte) setCursor.invokeExact(cursor) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetCursor", failure);
        }
    }

    /// Calls SDL_DestroyCursor with its native C signature.
    void destroyCursor(MemorySegment cursor) {
        try {
            destroyCursor.invokeExact(cursor);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyCursor", failure);
        }
    }

    /// Calls SDL_ShowCursor with its native C signature.
    boolean showCursor() {
        try {
            return (byte) showCursor.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ShowCursor", failure);
        }
    }

    /// Calls SDL_HideCursor with its native C signature.
    boolean hideCursor() {
        try {
            return (byte) hideCursor.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_HideCursor", failure);
        }
    }

    /// Calls SDL_GetDefaultCursor with its native C signature.
    MemorySegment getDefaultCursor() {
        try {
            return (MemorySegment) getDefaultCursor.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetDefaultCursor", failure);
        }
    }

    /// Calls SDL_StartTextInput with its native C signature.
    boolean startTextInput(MemorySegment window) {
        try {
            return (byte) startTextInput.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_StartTextInput", failure);
        }
    }

    /// Calls SDL_StopTextInput with its native C signature.
    boolean stopTextInput(MemorySegment window) {
        try {
            return (byte) stopTextInput.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_StopTextInput", failure);
        }
    }

    /// Calls SDL_GetModState with its native C signature.
    short getModState() {
        try {
            return (short) getModState.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetModState", failure);
        }
    }

    /// Calls SDL_GetTicksNS with its native C signature.
    long getTicksNS() {
        try {
            return (long) getTicksNS.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetTicksNS", failure);
        }
    }

    /// Calls SDL_StartTextInputWithProperties with its native C signature.
    boolean startTextInputWithProperties(MemorySegment window, int props) {
        try {
            return (byte) startTextInputWithProperties.invokeExact(window, props) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_StartTextInputWithProperties", failure);
        }
    }

    /// Calls SDL_SetTextInputArea with its native C signature.
    boolean setTextInputArea(MemorySegment window, MemorySegment rect, int cursor) {
        try {
            return (byte) setTextInputArea.invokeExact(window, rect, cursor) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetTextInputArea", failure);
        }
    }

    /// Calls SDL_SetClipboardData with its native C signature.
    boolean setClipboardData(MemorySegment callback, MemorySegment cleanup, MemorySegment userdata, MemorySegment mime_types, int num_mime_types) {
        try {
            if (SIZE_T == JAVA_LONG) return (byte) setClipboardData.invokeExact(callback, cleanup, userdata, mime_types, (long) num_mime_types) != 0;
            return (byte) setClipboardData.invokeExact(callback, cleanup, userdata, mime_types, num_mime_types) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetClipboardData", failure);
        }
    }

    /// Calls SDL_ClearClipboardData with its native C signature.
    boolean clearClipboardData() {
        try {
            return (byte) clearClipboardData.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ClearClipboardData", failure);
        }
    }

    /// Calls SDL_GetClipboardData with its native C signature.
    MemorySegment getClipboardData(MemorySegment mime_type, MemorySegment size) {
        try {
            return (MemorySegment) getClipboardData.invokeExact(mime_type, size);
        } catch (Throwable failure) {
            throw failed("SDL_GetClipboardData", failure);
        }
    }

    /// Calls SDL_HasClipboardData with its native C signature.
    boolean hasClipboardData(MemorySegment mime_type) {
        try {
            return (byte) hasClipboardData.invokeExact(mime_type) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_HasClipboardData", failure);
        }
    }

    /// Calls SDL_GetClipboardMimeTypes with its native C signature.
    MemorySegment getClipboardMimeTypes(MemorySegment num_mime_types) {
        try {
            return (MemorySegment) getClipboardMimeTypes.invokeExact(num_mime_types);
        } catch (Throwable failure) {
            throw failed("SDL_GetClipboardMimeTypes", failure);
        }
    }

    /// Calls SDL_GetClipboardText with its native C signature.
    MemorySegment getClipboardText() {
        try {
            return (MemorySegment) getClipboardText.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetClipboardText", failure);
        }
    }

    /// Calls SDL_SetClipboardText with its native C signature.
    boolean setClipboardText(MemorySegment text) {
        try {
            return (byte) setClipboardText.invokeExact(text) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetClipboardText", failure);
        }
    }

    /// Calls SDL_ShowOpenFileDialog with its native C signature.
    void showOpenFileDialog(MemorySegment callback, MemorySegment userdata, MemorySegment window, MemorySegment filters, int nfilters, MemorySegment default_location, boolean allow_many) {
        try {
            showOpenFileDialog.invokeExact(callback, userdata, window, filters, nfilters, default_location, (byte) (allow_many ? 1 : 0));
        } catch (Throwable failure) {
            throw failed("SDL_ShowOpenFileDialog", failure);
        }
    }

    /// Calls SDL_ShowSaveFileDialog with its native C signature.
    void showSaveFileDialog(MemorySegment callback, MemorySegment userdata, MemorySegment window, MemorySegment filters, int nfilters, MemorySegment default_location) {
        try {
            showSaveFileDialog.invokeExact(callback, userdata, window, filters, nfilters, default_location);
        } catch (Throwable failure) {
            throw failed("SDL_ShowSaveFileDialog", failure);
        }
    }

    /// Calls SDL_ShowOpenFolderDialog with its native C signature.
    void showOpenFolderDialog(MemorySegment callback, MemorySegment userdata, MemorySegment window, MemorySegment default_location, boolean allow_many) {
        try {
            showOpenFolderDialog.invokeExact(callback, userdata, window, default_location, (byte) (allow_many ? 1 : 0));
        } catch (Throwable failure) {
            throw failed("SDL_ShowOpenFolderDialog", failure);
        }
    }

    /// Calls SDL_CreateTray with its native C signature.
    MemorySegment createTray(MemorySegment icon, MemorySegment tooltip) {
        try {
            return (MemorySegment) createTray.invokeExact(icon, tooltip);
        } catch (Throwable failure) {
            throw failed("SDL_CreateTray", failure);
        }
    }

    /// Calls SDL_SetTrayIcon with its native C signature.
    void setTrayIcon(MemorySegment tray, MemorySegment icon) {
        try {
            setTrayIcon.invokeExact(tray, icon);
        } catch (Throwable failure) {
            throw failed("SDL_SetTrayIcon", failure);
        }
    }

    /// Calls SDL_SetTrayTooltip with its native C signature.
    void setTrayTooltip(MemorySegment tray, MemorySegment tooltip) {
        try {
            setTrayTooltip.invokeExact(tray, tooltip);
        } catch (Throwable failure) {
            throw failed("SDL_SetTrayTooltip", failure);
        }
    }

    /// Calls SDL_CreateTrayMenu with its native C signature.
    MemorySegment createTrayMenu(MemorySegment tray) {
        try {
            return (MemorySegment) createTrayMenu.invokeExact(tray);
        } catch (Throwable failure) {
            throw failed("SDL_CreateTrayMenu", failure);
        }
    }

    /// Calls SDL_GetTrayMenu with its native C signature.
    MemorySegment getTrayMenu(MemorySegment tray) {
        try {
            return (MemorySegment) getTrayMenu.invokeExact(tray);
        } catch (Throwable failure) {
            throw failed("SDL_GetTrayMenu", failure);
        }
    }

    /// Calls SDL_InsertTrayEntryAt with its native C signature.
    MemorySegment insertTrayEntryAt(MemorySegment menu, int pos, MemorySegment label, int flags) {
        try {
            return (MemorySegment) insertTrayEntryAt.invokeExact(menu, pos, label, flags);
        } catch (Throwable failure) {
            throw failed("SDL_InsertTrayEntryAt", failure);
        }
    }

    /// Calls SDL_CreateTraySubmenu with its native C signature.
    MemorySegment createTraySubmenu(MemorySegment entry) {
        try {
            return (MemorySegment) createTraySubmenu.invokeExact(entry);
        } catch (Throwable failure) {
            throw failed("SDL_CreateTraySubmenu", failure);
        }
    }

    /// Calls SDL_SetTrayEntryCallback with its native C signature.
    void setTrayEntryCallback(MemorySegment entry, MemorySegment callback, MemorySegment userdata) {
        try {
            setTrayEntryCallback.invokeExact(entry, callback, userdata);
        } catch (Throwable failure) {
            throw failed("SDL_SetTrayEntryCallback", failure);
        }
    }

    /// Calls SDL_RemoveTrayEntry with its native C signature.
    void removeTrayEntry(MemorySegment entry) {
        try {
            removeTrayEntry.invokeExact(entry);
        } catch (Throwable failure) {
            throw failed("SDL_RemoveTrayEntry", failure);
        }
    }

    /// Calls SDL_DestroyTray with its native C signature.
    void destroyTray(MemorySegment tray) {
        try {
            destroyTray.invokeExact(tray);
        } catch (Throwable failure) {
            throw failed("SDL_DestroyTray", failure);
        }
    }

    /// Calls SDL_SetWindowBordered with its native C signature.
    boolean setWindowBordered(MemorySegment window, boolean bordered) {
        try {
            return (byte) setWindowBordered.invokeExact(window, (byte) (bordered ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowBordered", failure);
        }
    }

    /// Calls SDL_SetWindowHitTest with its native C signature.
    boolean setWindowHitTest(MemorySegment window, MemorySegment callback, MemorySegment callback_data) {
        try {
            return (byte) setWindowHitTest.invokeExact(window, callback, callback_data) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowHitTest", failure);
        }
    }

    /// Calls SDL_MinimizeWindow with its native C signature.
    boolean minimizeWindow(MemorySegment window) {
        try {
            return (byte) minimizeWindow.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_MinimizeWindow", failure);
        }
    }

    /// Calls SDL_MaximizeWindow with its native C signature.
    boolean maximizeWindow(MemorySegment window) {
        try {
            return (byte) maximizeWindow.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_MaximizeWindow", failure);
        }
    }

    /// Calls SDL_RestoreWindow with its native C signature.
    boolean restoreWindow(MemorySegment window) {
        try {
            return (byte) restoreWindow.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RestoreWindow", failure);
        }
    }

    /// Calls SDL_GetDisplays with its native C signature.
    MemorySegment getDisplays(MemorySegment count) {
        try {
            return (MemorySegment) getDisplays.invokeExact(count);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplays", failure);
        }
    }

    /// Calls SDL_GetDisplayName with its native C signature.
    MemorySegment getDisplayName(int displayID) {
        try {
            return (MemorySegment) getDisplayName.invokeExact(displayID);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayName", failure);
        }
    }

    /// Calls SDL_GetDisplayContentScale with its native C signature.
    float getDisplayContentScale(int displayID) {
        try {
            return (float) getDisplayContentScale.invokeExact(displayID);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayContentScale", failure);
        }
    }

    /// Calls SDL_GetCurrentDisplayMode with its native C signature.
    MemorySegment getCurrentDisplayMode(int displayID) {
        try {
            return (MemorySegment) getCurrentDisplayMode.invokeExact(displayID);
        } catch (Throwable failure) {
            throw failed("SDL_GetCurrentDisplayMode", failure);
        }
    }

    /// Calls SDL_GetDisplayProperties with its native C signature.
    int getDisplayProperties(int displayID) {
        try {
            return (int) getDisplayProperties.invokeExact(displayID);
        } catch (Throwable failure) {
            throw failed("SDL_GetDisplayProperties", failure);
        }
    }

    /// Calls SDL_GetWindowProperties with its native C signature.
    int getWindowProperties(MemorySegment window) {
        try {
            return (int) getWindowProperties.invokeExact(window);
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowProperties", failure);
        }
    }

    /// Calls SDL_GetBooleanProperty with its native C signature.
    boolean getBooleanProperty(int props, MemorySegment name, boolean default_value) {
        try {
            return (byte) getBooleanProperty.invokeExact(props, name, (byte) (default_value ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetBooleanProperty", failure);
        }
    }

    /// Calls SDL_GetFloatProperty with its native C signature.
    float getFloatProperty(int props, MemorySegment name, float default_value) {
        try {
            return (float) getFloatProperty.invokeExact(props, name, default_value);
        } catch (Throwable failure) {
            throw failed("SDL_GetFloatProperty", failure);
        }
    }

    /// Calls SDL_GetNumberProperty with its native C signature.
    long getNumberProperty(int props, MemorySegment name, long default_value) {
        try {
            return (long) getNumberProperty.invokeExact(props, name, default_value);
        } catch (Throwable failure) {
            throw failed("SDL_GetNumberProperty", failure);
        }
    }

    /// Calls SDL_GetSystemTheme with its native C signature.
    int getSystemTheme() {
        try {
            return (int) getSystemTheme.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetSystemTheme", failure);
        }
    }

    /// Calls SDL_GetPowerInfo with its native C signature.
    int getPowerInfo(MemorySegment seconds, MemorySegment percent) {
        try {
            return (int) getPowerInfo.invokeExact(seconds, percent);
        } catch (Throwable failure) {
            throw failed("SDL_GetPowerInfo", failure);
        }
    }

    /// Calls SDL_OpenURL with its native C signature.
    boolean openURL(MemorySegment url) {
        try {
            return (byte) openURL.invokeExact(url) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_OpenURL", failure);
        }
    }

    /// Calls SDL_GetGamepads with its native C signature.
    MemorySegment getGamepads(MemorySegment count) {
        try {
            return (MemorySegment) getGamepads.invokeExact(count);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepads", failure);
        }
    }

    /// Calls SDL_OpenGamepad with its native C signature.
    MemorySegment openGamepad(int instance_id) {
        try {
            return (MemorySegment) openGamepad.invokeExact(instance_id);
        } catch (Throwable failure) {
            throw failed("SDL_OpenGamepad", failure);
        }
    }

    /// Calls SDL_CloseGamepad with its native C signature.
    void closeGamepad(MemorySegment gamepad) {
        try {
            closeGamepad.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_CloseGamepad", failure);
        }
    }

    /// Calls SDL_GetGamepadID with its native C signature.
    int getGamepadID(MemorySegment gamepad) {
        try {
            return (int) getGamepadID.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadID", failure);
        }
    }

    /// Calls SDL_GetGamepadName with its native C signature.
    MemorySegment getGamepadName(MemorySegment gamepad) {
        try {
            return (MemorySegment) getGamepadName.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadName", failure);
        }
    }

    /// Calls SDL_GetGamepadVendor with its native C signature.
    short getGamepadVendor(MemorySegment gamepad) {
        try {
            return (short) getGamepadVendor.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadVendor", failure);
        }
    }

    /// Calls SDL_GetGamepadProduct with its native C signature.
    short getGamepadProduct(MemorySegment gamepad) {
        try {
            return (short) getGamepadProduct.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadProduct", failure);
        }
    }

    /// Calls SDL_GetGamepadType with its native C signature.
    int getGamepadType(MemorySegment gamepad) {
        try {
            return (int) getGamepadType.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadType", failure);
        }
    }

    /// Calls SDL_RumbleGamepad with its native C signature.
    boolean rumbleGamepad(MemorySegment gamepad, short low_frequency_rumble, short high_frequency_rumble, int duration_ms) {
        try {
            return (byte) rumbleGamepad.invokeExact(gamepad, low_frequency_rumble, high_frequency_rumble, duration_ms) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RumbleGamepad", failure);
        }
    }

    /// Calls SDL_RumbleGamepadTriggers with its native C signature.
    boolean rumbleGamepadTriggers(MemorySegment gamepad, short left_rumble, short right_rumble, int duration_ms) {
        try {
            return (byte) rumbleGamepadTriggers.invokeExact(gamepad, left_rumble, right_rumble, duration_ms) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_RumbleGamepadTriggers", failure);
        }
    }

    /// Calls SDL_GetGamepadProperties with its native C signature.
    int getGamepadProperties(MemorySegment gamepad) {
        try {
            return (int) getGamepadProperties.invokeExact(gamepad);
        } catch (Throwable failure) {
            throw failed("SDL_GetGamepadProperties", failure);
        }
    }

    /// Calls SDL_SetHintWithPriority with its native C signature.
    boolean setHintWithPriority(MemorySegment name, MemorySegment value, int priority) {
        try {
            return (byte) setHintWithPriority.invokeExact(name, value, priority) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetHintWithPriority", failure);
        }
    }

    /// Calls SDL_GetCurrentVideoDriver with its native C signature.
    MemorySegment getCurrentVideoDriver() {
        try {
            return (MemorySegment) getCurrentVideoDriver.invokeExact();
        } catch (Throwable failure) {
            throw failed("SDL_GetCurrentVideoDriver", failure);
        }
    }

    /// Calls SDL_SetWindowFullscreen.
    boolean setWindowFullscreen(MemorySegment window, boolean value) {
        try {
            return (byte) setWindowFullscreen.invokeExact(window, (byte) (value ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowFullscreen", failure);
        }
    }

    /// Calls SDL_SetWindowMinimumSize.
    boolean setWindowMinimumSize(MemorySegment window, int value, int height) {
        try {
            return (byte) setWindowMinimumSize.invokeExact(window, value, height) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowMinimumSize", failure);
        }
    }

    /// Calls SDL_SetWindowMaximumSize.
    boolean setWindowMaximumSize(MemorySegment window, int value, int height) {
        try {
            return (byte) setWindowMaximumSize.invokeExact(window, value, height) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowMaximumSize", failure);
        }
    }

    /// Calls SDL_FlashWindow.
    boolean flashWindow(MemorySegment window, int value) {
        try {
            return (byte) flashWindow.invokeExact(window, value) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_FlashWindow", failure);
        }
    }

    /// Calls SDL_DisableScreenSaver.
    boolean disableScreenSaver() {
        try {
            return (byte) disableScreenSaver.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_DisableScreenSaver", failure);
        }
    }

    /// Calls SDL_EnableScreenSaver.
    boolean enableScreenSaver() {
        try {
            return (byte) enableScreenSaver.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_EnableScreenSaver", failure);
        }
    }

    /// Calls SDL_ScreenSaverEnabled.
    boolean screenSaverEnabled() {
        try {
            return (byte) screenSaverEnabled.invokeExact() != 0;
        } catch (Throwable failure) {
            throw failed("SDL_ScreenSaverEnabled", failure);
        }
    }

    /// Calls SDL_SetWindowRelativeMouseMode.
    boolean setWindowRelativeMouseMode(MemorySegment window, boolean value) {
        try {
            return (byte) setWindowRelativeMouseMode.invokeExact(window, (byte) (value ? 1 : 0)) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_SetWindowRelativeMouseMode", failure);
        }
    }

    /// Calls SDL_GetWindowRelativeMouseMode.
    boolean getWindowRelativeMouseMode(MemorySegment window) {
        try {
            return (byte) getWindowRelativeMouseMode.invokeExact(window) != 0;
        } catch (Throwable failure) {
            throw failed("SDL_GetWindowRelativeMouseMode", failure);
        }
    }
}
