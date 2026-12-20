package com.limelight.nvstream.http;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ComputerDetailsRenameTest {

    @Test
    public void getDisplayNameFallsBackToServerName() {
        ComputerDetails details = new ComputerDetails();
        details.name = "LU-MSI";
        assertEquals("LU-MSI", details.getDisplayName());

        details.customName = "   ";
        assertEquals("LU-MSI", details.getDisplayName());

        details.name = null;
        details.customName = null;
        assertEquals("", details.getDisplayName());
    }

    @Test
    public void getDisplayNameUsesTrimmedCustomName() {
        ComputerDetails details = new ComputerDetails();
        details.name = "LU-MSI";
        details.customName = "  Gaming PC (USB)  ";
        assertEquals("Gaming PC (USB)", details.getDisplayName());
    }

    @Test
    public void updatePreservesCustomNameWhenIncomingIsNull() {
        ComputerDetails existing = new ComputerDetails();
        existing.uuid = "1111-2222";
        existing.name = "LU-MSI";
        existing.customName = "Bed Tablet Host";

        ComputerDetails polled = new ComputerDetails();
        polled.uuid = "1111-2222";
        polled.name = "LU-MSI-NEW";
        polled.customName = null;
        polled.state = ComputerDetails.State.ONLINE;

        existing.update(polled);

        assertEquals("LU-MSI-NEW", existing.name);
        assertEquals("Bed Tablet Host", existing.customName);
        assertEquals("Bed Tablet Host", existing.getDisplayName());
    }

    @Test
    public void updateOverwritesCustomNameWhenIncomingIsBlankOrSet() {
        ComputerDetails existing = new ComputerDetails();
        existing.uuid = "1111-2222";
        existing.name = "LU-MSI";
        existing.customName = "Old Alias";

        ComputerDetails renamed = new ComputerDetails();
        renamed.uuid = "1111-2222";
        renamed.name = "LU-MSI";
        renamed.customName = "  New Alias ";
        existing.update(renamed);
        assertEquals("New Alias", existing.customName);

        ComputerDetails cleared = new ComputerDetails();
        cleared.uuid = "1111-2222";
        cleared.name = "LU-MSI";
        cleared.customName = "   ";
        existing.update(cleared);
        assertNull(existing.customName);
        assertEquals("LU-MSI", existing.getDisplayName());
    }

    @Test
    public void toStringIncludesCustomNameOnlyWhenSet() {
        ComputerDetails details = new ComputerDetails();
        details.name = "LU-MSI";
        assertFalse(details.toString().contains("Custom Name:"));

        details.customName = "My Desktop";
        String text = details.toString();
        assertTrue(text.contains("Name: LU-MSI"));
        assertTrue(text.contains("Custom Name: My Desktop"));
    }
}
