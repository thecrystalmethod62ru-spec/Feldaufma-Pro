package de.feldaufmass.pro;
import org.junit.Test;
import static org.junit.Assert.*;

public class ArReferenceMapScopeTest {
    @Test public void originalKeyRemainsCompatible(){
        assertEquals("production:demo",ArReferenceMapScope.key("demo",ArReferenceMapScope.ORIGINAL));
        assertFalse(ArReferenceMapScope.provisional(ArReferenceMapScope.ORIGINAL));
    }
    @Test public void eachManualRegistrationHasIndependentDurableMap(){
        String a=ArReferenceMapScope.manual(java.util.UUID.fromString("12345678-0000-0000-0000-000000000001"));
        String b=ArReferenceMapScope.manual(java.util.UUID.fromString("12345678-0000-0000-0000-000000000002"));
        assertTrue(ArReferenceMapScope.provisional(a));
        assertNotEquals(ArReferenceMapScope.key("demo",a),ArReferenceMapScope.key("demo",b));
        assertNotEquals(ArReferenceMapScope.key("demo",a),ArReferenceMapScope.key("demo",""));
        assertNotEquals(ArReferenceMapScope.key("demo",a),ArReferenceMapScope.key("other",a));
        assertEquals(ArReferenceMapScope.key("demo",a),ArReferenceMapScope.key("demo",new String(a)));
    }
    @Test(expected=IllegalArgumentException.class) public void invalidScopeCannotFallBackToOriginal(){
        ArReferenceMapScope.key("demo","invalid");
    }
}
