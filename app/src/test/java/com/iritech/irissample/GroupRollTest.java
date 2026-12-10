package com.iritech.irissample;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class GroupRollTest {
    @Test public void repeatedPhotosKeepOneRowPerStudent() {
        GroupRoll roll = new GroupRoll();
        roll.see("A", "An", true, null); roll.see("B", "Binh", false, null);
        roll.see("A", "An", true, null); roll.see("C", "Chi", true, null);
        assertEquals(3, roll.entries().size());
    }
    @Test public void withoutARegistrationPhotoNothingIsPreselected() {
        GroupRoll roll = new GroupRoll();
        roll.see("A", "An", true, null); GroupRoll.Entry entry = roll.see("A", "An", true, null);
        assertFalse(entry.sure()); assertTrue(roll.checkedIds().isEmpty());
        entry.choose(true); roll.see("A", "An", true, null);
        assertEquals(Collections.singletonList("A"), roll.checkedIds());
    }
}
