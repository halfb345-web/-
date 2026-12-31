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
}
