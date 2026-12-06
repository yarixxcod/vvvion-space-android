package space.vvvion.app;

import android.webkit.JavascriptInterface;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class BridgeScriptTest {
    /** Every method the page can reach must demand the per-navigation capability as its FIRST String argument. */
    @Test public void everyJavascriptInterfaceMethodTakesTheCapabilityFirst() throws Exception {
        int n = 0;
        for (Method m : Bridge.class.getDeclaredMethods()) {
            if (!m.isAnnotationPresent(JavascriptInterface.class)) continue;
            n++;
            assertTrue(m.getName(), Modifier.isPublic(m.getModifiers()));
            assertTrue(m.getName() + " must take (String capability, ...)", m.getParameterTypes().length >= 1 && m.getParameterTypes()[0] == String.class);
        }
        assertTrue(n >= 40);
    }
    @Test public void scriptTableMatchesTheRealBridge() throws Exception {
        Map<String, Integer> table = BridgeScript.methods();
        Set<String> real = new HashSet<>();
        for (Method m : Bridge.class.getDeclaredMethods()) {
            if (!m.isAnnotationPresent(JavascriptInterface.class)) continue;
            real.add(m.getName());
            Integer arity = table.get(m.getName());
            assertNotNull("method missing from BridgeScript.SPEC: " + m.getName(), arity);
            assertEquals("arity of " + m.getName(), m.getParameterTypes().length - 1, (int) arity);
        }
        for (String name : table.keySet()) assertTrue("SPEC lists a method that Bridge does not have: " + name, real.contains(name));
    }
    @Test public void scriptKeepsTheCapabilityInAClosureOnTheTopFrameOnly() {
        String cap = "a".repeat(64);
        String s = BridgeScript.build(cap, "(function(N){N.info();return true;})");
        assertTrue(s.startsWith("(function(cap){if(window.top!==window||location.origin!=='https://vvvion.space')return;"));
        assertTrue(s.endsWith("})(\"" + cap + "\");"));
        assertEquals("the capability appears exactly once", 1, s.split(cap, -1).length - 1);
        assertFalse(s.contains("window.cap"));
        assertTrue(s.contains("(function(N){N.info();return true;})"));
        assertTrue(s.contains(")(nativeApi)===true"));
        assertFalse("raw bridge is not handed to the site script", s.contains("var N = window.VvvionNative;"));
        assertTrue(s.contains("nativeApi.dlBegin=function(p0,p1,p2){return raw.dlBegin(cap,p0,p1,p2);};"));
    }
    @Test public void aCapabilityWithQuotesCannotBreakOutOfTheScript() {
        String s = BridgeScript.build("x\");alert(1);//", "");
        assertTrue(s.contains("\"x\\\");alert(1);"));          // quote is escaped
        assertFalse(s.contains("(\"x\");alert(1)"));              // never an unescaped break-out
        assertTrue(s.endsWith("\");"));
    }
    /** With the page untrusted (default) every call is refused without touching the Activity: all methods return their neutral default. */
    @Test public void untrustedPageIsRefusedByEveryMethod() throws Exception {
        MainActivity.trustedPage = false;
        Bridge b = new Bridge(null);
        for (Method m : Bridge.class.getDeclaredMethods()) {
            if (!m.isAnnotationPresent(JavascriptInterface.class)) continue;
            Object[] args = new Object[m.getParameterTypes().length];
            for (int i = 0; i < args.length; i++) {
                Class<?> t = m.getParameterTypes()[i];
                Object v = null;
                if (t == String.class) v = i == 0 ? "f".repeat(64) : "{}";
                else if (t == boolean.class) v = Boolean.FALSE;
                else if (t == int.class) v = Integer.valueOf(0);
                else if (t == double.class) v = Double.valueOf(0);
                args[i] = v;
            }
            Object r = m.invoke(b, args);
            if (r instanceof Boolean) assertFalse(m.getName(), (Boolean) r);
            if (r instanceof String) assertTrue(m.getName() + " leaked data: " + r, ((String) r).isEmpty() || "{}".equals(r) || "[]".equals(r));
        }
    }
}
