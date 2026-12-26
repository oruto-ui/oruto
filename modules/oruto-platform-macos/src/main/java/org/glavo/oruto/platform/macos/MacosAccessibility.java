package org.glavo.oruto.platform.macos;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.lang.foreign.*;
import java.util.*;
import static java.lang.foreign.MemorySegment.NULL;
import static org.glavo.oruto.platform.macos.internal.MacosObjc.*;
import static org.glavo.oruto.platform.macos.internal.MacosStructs.*;

/// Native accessibility elements are created only for queried semantic nodes.
@NotNullByDefault
final class MacosAccessibility implements AutoCloseable {
    /// Earlier AppKit releases have no element-based accessibility API.
    static boolean isSupported() { return cls("NSAccessibilityElement").address() != 0; }

    /// Native view backing the tree.
    private final MacosSurface surface;
    /// Projection subscription.
    final MacosA11yBridge bridge;
    /// Stable element handles by semantic id.
    private final Map<Long,MemorySegment> elements = new HashMap<>();
    /// Reverse routing by native identity.
    private final Map<Long,Long> nodes = new HashMap<>();
    /// Parent for each materialized node.
    private final Map<Long,MemorySegment> parents = new HashMap<>();
    /// Aggregate result storage.
    private final MemorySegment frame;
    /// Defers handler subscription until first demand.
    MacosAccessibility(MacosSurface surface) {
        this.surface=surface;
        frame=surface.lifetime.allocate(RECT);
        bridge=new MacosA11yBridge(this::updated);
    }
    /// Retires removed nodes and announces changed geometry.
    private void updated() {
        @Nullable var handler=bridge.query();
        if (handler==null) return;
        for (long id : List.copyOf(elements.keySet())) if (handler.node(id)==null) retire(id);
        call("NSAccessibilityPostNotification",surface.view,str("AXLayoutChanged"));
    }
    /// Wraps an accessible snapshot without retaining application objects.
    private MemorySegment element(@Nullable A11yNodeSnapshot node, @Nullable MemorySegment parent) {
        if (node==null) return NULL;
        if (parent!=null) parents.put(node.id(),parent);
        return elements.computeIfAbsent(node.id(),id -> {
            var object=ptr(cls("OrutoAccessible"),"new");
            nodes.put(object.address(),id);
            MacosClasses.ROUTES.put(object.address(),surface);
            return object;
        });
    }
    /// Converts semantic values to native strings or numbers.
    private static MemorySegment value(A11yNodeSnapshot node) {
        return switch (MacosA11yMapper.value(node)) {
            case Double d -> (MemorySegment)msg("pd",cls("NSNumber"),"numberWithDouble:",d);
            case Long l -> (MemorySegment)msg("pl",cls("NSNumber"),"numberWithLong:",l);
            case String s -> str(s);
            default -> NULL;
        };
    }
    /// Native callbacks run synchronously on the main thread.
    Object dispatch(long receiver,String name,Object[] args) {
        boolean view = receiver==surface.view.address();
        if (name.equals("isAccessibilityElement")) return (byte)(view?0:1);
        @Nullable var handler=bridge.query();
        var array=ptr(cls("NSMutableArray"),"array");
        if (view) {
            if (name.equals("accessibilityChildren")) {
                @Nullable var root=handler==null ? null : handler.root();
                if (root!=null) send(array,"addObject:",element(root,surface.view));
                return array;
            }
            if (handler==null) return NULL;
            try (var a=Arena.ofConfined()) {
                var point = (MemorySegment) args[2];
                var p = responds(surface.window, "convertPointFromScreen:")
                        ? (MemorySegment) msg("PP", surface.window, "convertPointFromScreen:", a, point)
                        : ((MemorySegment) msg("RR", surface.window, "convertRectFromScreen:", a,
                                box(a, at(point, 0), at(point, 1), 0, 0))).asSlice(0, POINT);
                var q=(MemorySegment)msg("PPp",surface.view,"convertPoint:fromView:",a,p,NULL);
                return element(handler.hitTest((float)at(q,0),(float)at(q,1)),null);
            }
        }
        long id=nodes.get(receiver);
        @Nullable var node=handler==null ? null : handler.node(id);
        if (node==null || handler==null) {
            if (name.startsWith("is") || name.equals("accessibilityPerformPress")) return (byte)0;
            if (name.equals("accessibilityFrame")) return frame.fill((byte)0);
            return NULL;
        }
        var self=elements.get(id);
        switch (name) {
            case "accessibilityFrame" -> {
                try (var a=Arena.ofConfined()) { return frame.copyFrom(surface.screen(a,node.logicalBounds())); }
            }
            case "accessibilityRole" -> { return str(MacosA11yMapper.role(node.role())); }
            case "accessibilityLabel" -> { return str(node.name()); }
            case "accessibilityValue" -> { return value(node); }
            case "accessibilityParent" -> { return parents.getOrDefault(id, NULL); }
            case "accessibilityChildren" -> {
                for (long child : node.childIds()) {
                    var object=element(handler.node(child),self);
                    if (object.address()!=0) send(array,"addObject:",object);
                }
                return array;
            }
            case "accessibilityChildAtIndex:" -> { return element(bridge.child(id,(int)(long)args[2]),self); }
            case "accessibilityArrayAttributeValues:index:maxCount:" -> {
                if (!text((MemorySegment)args[2]).equals("AXChildren")) return NULL;
                long start=(long)args[3];
                if (start<0 || start>Integer.MAX_VALUE) return array;
                long limit=Long.compareUnsigned((long)args[4],1024L)>0 ? 1024L : (long)args[4];
                for (long i=0;i<limit && start+i<=Integer.MAX_VALUE;i++) {
                    var object=element(bridge.child(id,(int)(start+i)),self);
                    if (object.address()==0) break;
                    send(array,"addObject:",object);
                }
                return array;
            }
            case "accessibilityPerformPress" -> { return (byte)(handler.invokeDefaultAction(id)?1:0); }
            case "setAccessibilityFocused:" -> { if ((byte)args[2]!=0) handler.setFocus(id); }
            case "setAccessibilityValue:" -> {
                var object=(MemorySegment)args[2];
                if ((byte)msg("bp",object,"isKindOfClass:",cls("NSNumber"))!=0)
                    handler.setNumericValue(id,(double)msg("d",object,"doubleValue"));
                else handler.setTextValue(id,text(object));
            }
            default -> {
                var bit=switch (name) {
                    case "isAccessibilityEnabled" -> A11yFlag.ENABLED;
                    case "isAccessibilitySelected" -> A11yFlag.SELECTED;
                    case "isAccessibilityExpanded" -> A11yFlag.EXPANDED;
                    default -> A11yFlag.FOCUSED;
                };
                return (byte)(MacosA11yMapper.has(node,bit)?1:0);
            }
        }
        return NULL;
    }
    /// Detaches native routing before release.
    private void retire(long id) {
        var object=elements.remove(id);
        MacosClasses.ROUTES.remove(object.address());
        parents.remove(id);
        parents.values().removeIf(p -> p.address() == object.address());
        nodes.remove(object.address());
        send(object,"release");
    }
    /// Detaches the semantic consumer before destroying the view.
    @Override public void close() {
        bridge.close();
        for (long id : List.copyOf(elements.keySet())) retire(id);
    }
}
