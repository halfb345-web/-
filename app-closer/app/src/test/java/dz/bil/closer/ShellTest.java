package dz.bil.closer;

import static org.junit.Assert.*;
import org.junit.Test;

public class ShellTest {
    @Test public void findsTheAppOnScreen() {
        String out = "  topResumedActivity=ActivityRecord{1a u0 com.foo.app/.Main t12}\n";
        assertTrue(Shell.onScreen(out, "com.foo.app"));
        assertFalse(Shell.onScreen(out, "com.foo"));
        assertFalse(Shell.onScreen(out, "foo.app"));
        assertFalse(Shell.onScreen(null, "com.foo.app"));
    }

    @Test public void readsTheExitCode() {
        assertEquals("hi\n", Shell.result("hi\n:0\n"));
        assertEquals("", Shell.result(":0\n"));
        assertNull(Shell.result("Error\n:1\n"));
        assertNull(Shell.result(":10\n"));
        assertNull(Shell.result(""));
    }
}
