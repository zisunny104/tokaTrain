package dev.toka.train;

import static org.junit.Assert.*;

import org.junit.Test;

public class EquipmentTest {
    @Test public void theShortcutStowsFromAnyPositionAndTheDeskStepsThroughThem() {
        var state = new Equipment.State();
        state.change("boom", false);
        state.change("boom", false);
        assertEquals(2, state.value("boom"));
        assertFalse(state.toggle("boom", true));
        assertTrue(state.toggle("boom", false));
        assertEquals(0, state.value("boom"));
        assertTrue(state.toggle("boom", false));
        assertEquals(1, state.value("boom"));
    }
}
