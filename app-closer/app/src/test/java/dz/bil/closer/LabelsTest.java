package dz.bil.closer;

import static org.junit.Assert.*;
import java.util.Arrays;
import org.junit.Test;

public class LabelsTest {
    @Test public void matchesExactTextOnly() {
        assertTrue(Labels.matches(" clear CACHE\u200f", Arrays.asList(Labels.CLEAR_CACHE)));
        assertFalse(Labels.matches("Clear data", Arrays.asList(Labels.CLEAR_CACHE)));
        assertFalse(Labels.matches("مسح البيانات", Arrays.asList(Labels.CLEAR_CACHE)));
        assertFalse(Labels.matches("Clear storage", Arrays.asList(Labels.STORAGE)));
        assertFalse(Labels.matches(null, Arrays.asList(Labels.OK)));
    }
}
