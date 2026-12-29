package dz.bil.syscleaner

import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    @Test fun rejectsShellInjection() {
        assertNull(Rules.command(Action.UNINSTALL, "a.b; reboot", 0))
        assertNull(Rules.command(Action.UNINSTALL, "\$(id)", 0))
    }
    @Test fun buildsCommands() {
        assertEquals("pm uninstall --user 0 com.miui.analytics", Rules.command(Action.UNINSTALL, "com.miui.analytics", 0))
        assertEquals("cmd package install-existing --user 10 a.b", Rules.command(Action.RESTORE, "a.b", 10))
    }
    @Test fun detectsFailure() {
        assertTrue(Rules.succeeded(0, "Success"))
        assertFalse(Rules.succeeded(0, "Failure [not installed for 0]"))
        assertFalse(Rules.succeeded(1, ""))
    }
    @Test fun coreAppsAreCritical() {
        assertTrue("com.android.systemui" in Rules.critical)
        assertFalse(Rules.isBloat("com.android.systemui"))
    }
}
