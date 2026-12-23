package com.example.campuslostfound;

import static org.junit.Assert.*;
import org.junit.Test;

public class StatusTest {
    private static Item item(String type, String status) { Item i = new Item(); i.type = type; i.status = status; return i; }

    @Test public void showsLostNoticesInOwnWords() {
        assertEquals("尋找中", Status.display(item(Status.LOST, Status.WAIT)));
        assertEquals("已找回", Status.display(item(Status.LOST, Status.DONE)));
        assertEquals(Status.WITHDRAWN, Status.display(item(Status.LOST, Status.WITHDRAWN)));
        assertEquals(Status.READY, Status.display(item(Status.FOUND, Status.READY)));
    }
    @Test public void acceptsClaimsOnlyForOpenFoundItems() {
        assertTrue(Status.accepting(item(Status.FOUND, Status.WAIT)));
        assertTrue(Status.accepting(item(Status.FOUND, Status.REVIEW)));
        for (String s : new String[]{Status.READY, Status.DONE, Status.WITHDRAWN}) assertFalse(s, Status.accepting(item(Status.FOUND, s)));
        assertFalse(Status.accepting(item(Status.LOST, Status.WAIT)));
        assertFalse(Status.accepting(null));
    }
}
