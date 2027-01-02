package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacOSObjc.*;

/// Process-wide Objective-C classes with per-object routing on the AppKit thread.
@NotNullByDefault
final class MacOSClasses {
    /// Receiver lifetime ends before native release.
    static final Map<Long,MacOSSurface> ROUTES = new HashMap<>();
    /// Screen observers live independently of visible windows.
    static final Map<Long,MacOSPlatformHost> SCREEN_OBSERVERS = new HashMap<>();
    /// Application delegates receiving activation, deep-link, and Open-With callbacks.
    static final Map<Long,MacOSPlatformHost> APP_DELEGATES = new HashMap<>();
    /// Targets retained by their status items.
    /// Live application menu targets indexed by receiver.
    static final Map<Long,MacOSAppMenu> MENUS = new HashMap<>();
    /// Live tray targets.
    static final Map<Long,MacOSTray> TRAYS = new HashMap<>();
    /// Zero-filled fallback for stale aggregate queries.
    private static final MemorySegment ZERO = Arena.global().allocate(32,8);
    /// Class registration is permanent.
    private static boolean installed;
    /// Static registration only.
    private MacOSClasses() {}
    /// Allocates an unregistered Objective-C subclass.
    private static MemorySegment subclass(String base, String name) {
        try (var a = Arena.ofConfined()) {
            var type = (MemorySegment)call("objc_allocateClassPair",cls(base),a.allocateFrom(name),0L);
            if (type.address()==0) throw new IllegalStateException("Cannot allocate " + name);
            return type;
        }
    }
    /// ABI encodings for Objective-C introspection.
    private static String encoding(char type) {
        return switch (type) {
            case 'N' -> "{_NSRange=QQ}";
            case 'P' -> "{CGPoint=dd}";
            case 'R' -> "{CGRect={CGPoint=dd}{CGSize=dd}}";
            case 'p' -> "@";
            case 'l' -> "q";
            case 'b' -> System.getProperty("os.arch").equals("aarch64") ? "B" : "c";
            default -> "v";
        };
    }
    /// Registers methods sharing a signature and a guarded receiver lookup.
    private static void methods(MemorySegment type, String sig, String names) {
        for (String name : names.split(" ")) {
            var imp = stub(sig,args -> {
                @Nullable MacOSSurface surface = null;
                try {
                    long receiver = ((MemorySegment)args[0]).address();
                    if (name.startsWith("controller")) {
                        MacOSControllers.callback(receiver, name.equals("controllerTick:"));
                        return NULL;
                    }
                    if (name.equals("appMenuAction:")) {
                        @Nullable var owner = MENUS.get(receiver);
                        if (owner != null) owner.dispatch((MemorySegment) args[2]);
                        return NULL;
                    }
                    if (name.equals("trayAction:")) {
                        @Nullable var tray = TRAYS.get(receiver);
                        if (tray != null) tray.dispatch((MemorySegment)args[2]);
                        return NULL;
                    }
                    if (name.startsWith("application")) {
                        @Nullable var host = APP_DELEGATES.get(receiver);
                        if (host != null) {
                            try {
                                host.dispatchAppDelegate(name, args);
                            } catch (Throwable error) {
                                host.report(error);
                            }
                        }
                        return NULL;
                    }
                    if (name.equals("screensChanged:") || name.equals("clipboardChanged:")
                            || name.equals("powerChanged:") || name.equals("colorsChanged:")
                            || name.equals("interactionHintsChanged:")) {
                        @Nullable var host = SCREEN_OBSERVERS.get(receiver);
                        if (host != null) {
                            try {
                                if (name.equals("screensChanged:")) host.displays.refresh();
                                else if (name.equals("clipboardChanged:")) host.desktop.checkClipboard();
                                else if (name.equals("colorsChanged:")) host.desktop.refresh();
                                else if (name.equals("interactionHintsChanged:")) host.desktop.refreshInteractionHints();
                                else host.loop.post(host.desktop.power::refresh);
                            }
                            catch (Throwable error) { host.report(error); }
                        }
                        return NULL;
                    }
                    if (name.equals("isFlipped") || name.equals("acceptsFirstResponder"))
                        return (byte)1;
                    if (name.equals("makeBackingLayer")) {
                        var metalLayer = cls("CAMetalLayer");
                        return ptr(metalLayer.address() != 0 ? metalLayer : cls("CALayer"), "layer");
                    }
                    surface = ROUTES.get(receiver);
                    if (surface != null) return surface.dispatch(receiver,name,args);
                } catch (Throwable ex) {
                    if (surface != null) surface.host.report(ex);
                    else MacOSPlatformHost.report(null, ex);
                }
                return switch (sig.charAt(0)) {
                    case 'b' -> (byte)0;
                    case 'l' -> 0L;
                    case 'N','R' -> ZERO;
                    default -> NULL;
                };
            });
            StringBuilder types = new StringBuilder(encoding(sig.charAt(0))).append("@:");
            for (int i=3;i<sig.length();i++) types.append(encoding(sig.charAt(i)));
            if (name.endsWith("actualRange:")) types.replace(types.length()-1,types.length(),"^{_NSRange=QQ}");
            if (name.equals("doCommandBySelector:")) types.setCharAt(types.length()-1,':');
            try (var a = Arena.ofConfined()) {
                if ((byte)call("class_addMethod",type,sel(name),imp,a.allocateFrom(types.toString()))==0)
                    throw new IllegalStateException("Cannot register " + name);
            }
        }
    }
    /// Registers only after the main-thread guard.
    static synchronized void install() {
        if (installed) return;
        var controller = subclass("NSObject", "OrutoControllerObserver");
        methods(controller, "vppp", "controllerConnected: controllerDisconnected: controllerTick:");
        call("objc_registerClassPair", controller);
        var observer = subclass("NSObject","OrutoScreenObserver");
        methods(observer,"vppp","screensChanged: clipboardChanged: powerChanged: colorsChanged: interactionHintsChanged: trayAction: appMenuAction:");
        call("objc_registerClassPair",observer);
        var appDelegate = subclass("NSObject","OrutoApplicationDelegate");
        methods(appDelegate,"vppp","applicationDidBecomeActive: applicationDidResignActive:");
        methods(appDelegate,"vpppp","application:openURLs: application:openFiles:");
        call("objc_registerClassPair",appDelegate);
        var view = subclass("NSView","OrutoContentView");
        call("class_addProtocol",view,lookup("objc_getProtocol","NSTextInputClient"));
        methods(view,"bpp","isFlipped acceptsFirstResponder hasMarkedText");
        methods(view,"ppp","makeBackingLayer validAttributesForMarkedText");
        methods(view,"vpp","unmarkText viewDidChangeEffectiveAppearance");
        methods(view,"vppp","mouseDown: mouseUp: mouseMoved: mouseDragged: rightMouseDown: rightMouseUp: "
                + "rightMouseDragged: otherMouseDown: otherMouseUp: otherMouseDragged: mouseEntered: mouseExited: tabletPoint: tabletProximity: "
                + "scrollWheel: magnifyWithEvent: rotateWithEvent: keyDown: keyUp: flagsChanged: doCommandBySelector: draggingExited: "
                + "copy: cut: paste: selectAll: appearanceChanged:");
        methods(view,"vpppNN","setMarkedText:selectedRange:replacementRange:");
        methods(view,"vpppN","insertText:replacementRange:");
        methods(view,"Npp","markedRange selectedRange");
        methods(view,"RppNp","firstRectForCharacterRange:actualRange:");
        methods(view,"pppNp","attributedSubstringForProposedRange:actualRange:");
        methods(view,"lppP","characterIndexForPoint:");
        methods(view,"lppp","draggingEntered: draggingUpdated:");
        methods(view,"bppp","performDragOperation:");
        boolean accessible = MacOSAccessibility.isSupported();
        if (accessible) {
            methods(view,"bpp","isAccessibilityElement");
            methods(view,"ppp","accessibilityChildren");
            methods(view,"pppP","accessibilityHitTest:");
        }
        call("objc_registerClassPair",view);
        var delegate = subclass("NSObject","OrutoWindowDelegate");
        methods(delegate,"bppp","windowShouldClose:");
        methods(delegate,"vppp","windowDidResize: windowDidChangeBackingProperties: windowDidChangeScreen: "
                + "windowWillStartLiveResize: windowDidEndLiveResize: "
                + "windowDidBecomeKey: windowDidResignKey: windowDidMiniaturize: windowDidDeminiaturize: "
                + "windowWillEnterFullScreen: windowDidEnterFullScreen: windowWillExitFullScreen: windowDidExitFullScreen:");
        call("objc_registerClassPair",delegate);
        if (accessible) installAccessibility();
        installed = true;
    }

    /// Registers semantic elements only when AppKit supplies their superclass.
    private static void installAccessibility() {
        var ax = subclass("NSAccessibilityElement","OrutoAccessible");
        methods(ax,"ppp","accessibilityRole accessibilityLabel accessibilityValue accessibilityChildren accessibilityParent");
        methods(ax,"bpp","accessibilityPerformPress isAccessibilityFocused isAccessibilityEnabled "
                + "isAccessibilitySelected isAccessibilityExpanded isAccessibilityElement");
        methods(ax,"vppb","setAccessibilityFocused:");
        methods(ax,"vppp","setAccessibilityValue:");
        methods(ax,"Rpp","accessibilityFrame");
        methods(ax,"pppl","accessibilityChildAtIndex:");
        methods(ax,"ppppll","accessibilityArrayAttributeValues:index:maxCount:");
        call("objc_registerClassPair",ax);
    }
}
