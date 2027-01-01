package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.ime.*;
import org.glavo.oruto.spi.a11y.*;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Text composition and lazy semantic projection.
@NotNullByDefault
class MacOSIMEAndA11yTest {
    /// Offsets count UTF-16 units, including both halves of a supplementary character.
    @Test void composition() {
        var ime=new MacOSIMEState();
        var events=new ArrayList<IMEEvent>();
        ime.setListener(events::add);
        ime.setActive(true,IMEInputMode.TEXT);
        ime.setMarkedText("\u4f60\u597d\ud83d\ude00",2,2,5,3);
        assertEquals(IMEEventKind.START_COMPOSITION,events.getFirst().kind());
        var update=events.getLast();
        assertEquals(IMEEventKind.UPDATE_PREEDIT,update.kind());
        assertEquals(4,update.selectionEndUTF16());
        assertEquals(8,update.replaceEndUTF16());
        assertEquals(9,ime.end);
        ime.insertText(ime.marked,-1,0);
        assertEquals(IMEEventKind.COMMIT,events.getLast().kind());
        ime.setMarkedText("a",0,1,-1,0);
        ime.cancelComposition();
        assertEquals(IMEEventKind.CANCEL,events.getLast().kind());
        ime.setActive(true,IMEInputMode.PASSWORD);
        ime.setMarkedText("secret",0,1,-1,0);
        ime.insertText("secret",-1,0);
        assertEquals(6,events.size());
        assertTrue(ime.marked.isEmpty());
    }
    /// Access is demand-driven and virtual indices remain untruncated.
    @Test void projection() {
        var calls=new ArrayList<String>();
        var snapshot=new A11yNodeSnapshot(1,A11yRole.TEXT_FIELD,"Field","secret",Rect.EMPTY,
                A11yFlag.PASSWORD.mask(),List.of(),null,null,42d);
        assertEquals("",MacOSA11yMapper.value(snapshot));
        assertEquals("AXTextField",MacOSA11yMapper.role(snapshot.role()));
        assertEquals("AXButton",MacOSA11yMapper.role(A11yRole.BUTTON));
        assertEquals("AXLink",MacOSA11yMapper.role(A11yRole.LINK));
        try (var bridge=new MacOSA11yBridge(() -> calls.add("changed"))) {
            bridge.setHandler(new AccessibilityBridgeHandler() {
                public void onClientAttached() { calls.add("attach"); }
                public void onClientDetached() { calls.add("detach"); }
                public A11yNodeSnapshot root() { return snapshot; }
                public A11yNodeSnapshot node(long id) { return snapshot; }
                public A11yNodeSnapshot hitTest(float x,float y) { return snapshot; }
                public Long focusedNodeId() { return 1L; }
                public boolean invokeDefaultAction(long id) { return calls.add("press"); }
                public boolean setFocus(long id) { return calls.add("focus"); }
                public boolean setTextValue(long id,String text) { return calls.add(text); }
                public boolean setNumericValue(long id,double value) { return calls.add("number"); }
                public boolean realizeVirtualItem(long id,int index) { return calls.add("row"+index); }
                public @Nullable A11yNodeSnapshot virtualItem(long id,int index) {
                    return calls.contains("row"+index) ? snapshot : null;
                }
            });
            bridge.notifyTreeUpdated(1,List.of(),null);
            assertTrue(calls.isEmpty());
            var handler=Objects.requireNonNull(bridge.query());
            bridge.query();
            handler.invokeDefaultAction(1);
            handler.setFocus(1);
            handler.setTextValue(1,"edit");
            handler.setNumericValue(1,2);
            assertSame(snapshot,bridge.child(1,50000));
            bridge.notifyTreeUpdated(2,List.of(1L),null);
        }
        assertEquals(List.of("attach","press","focus","edit","number","row50000","changed","detach"),calls);
    }
}
