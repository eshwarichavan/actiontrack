package com.actiontrack.owners;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.model.Item;
import java.util.List;
import org.junit.jupiter.api.Test;

/** TC-U-29..42, TC-C-10..13 (spec §6). */
class OwnerResolutionTest {
    private static final PeopleDirectory DIR = new PeopleDirectory(List.of("Anita Desai", "Karan Joshi", "Lena Fischer",
            "Meera Iyer", "Priya Nair", "Priya Shah", "Rahul Mehta", "Rahul Verma", "Sam Okafor"));

    private static PeopleDirectory.TokenResult resolve(String text, List<String> attendees) {
        return DIR.resolve(OwnerParser.parse(text).tokens().get(0), attendees);
    }

    @Test
    void tcU29_simpleOwner() {
        OwnerParser.Parsed p = OwnerParser.parse("Sam to share the VPN guide");
        assertEquals("Sam", p.tokens().get(0).first());
        assertEquals("share the VPN guide", p.remainder());
    }

    @Test
    void tcU30_initialResolvesSamePriya() {
        List<String> both = List.of("Priya Nair", "Priya Shah");
        assertEquals("Priya Nair", resolve("Priya N. to notify", both).name());
        assertEquals("Priya Shah", resolve("Priya S. to run", both).name());
    }

    @Test
    void tcU31_32_33_handleMultiAndCollaborator() {
        assertEquals("Anita", OwnerParser.parse("@anita: audit colour contrast").tokens().get(0).first());
        assertEquals(2, OwnerParser.parse("Anita & Rahul to agree on the API").tokens().size());
        assertEquals(2, OwnerParser.parse("Anita and Rahul to agree on the API").tokens().size());
        OwnerParser.Parsed p = OwnerParser.parse("Lena (with Priya) to collect user feedback");
        assertEquals("Lena", p.tokens().get(0).first());
        assertEquals(List.of("Priya"), p.collaborators());
    }

    @Test
    void tcU34_35_placeholdersAndMissingOwner() {
        for (String t : List.of("Everyone to review", "Team to decide", "TBD to write", "Someone to update")) {
            assertTrue(OwnerParser.parse(t).unowned(), t);
        }
        assertTrue(OwnerParser.parse("Book the venue").unowned());
    }

    @Test
    void tcU36_37_38_sameFirstName() {
        assertEquals("Priya Nair", resolve("Priya to send", List.of("Priya Nair", "Sam Okafor")).name());
        PeopleDirectory.TokenResult amb = resolve("Priya to sign off", List.of("Priya Nair", "Priya Shah"));
        assertEquals(Item.AMBIGUOUS, amb.state());
        assertEquals(List.of("Priya Nair", "Priya Shah"), amb.candidates());
        assertEquals("Sam Okafor", resolve("Sam to rotate", List.of()).name());
        assertEquals(Item.AMBIGUOUS, resolve("Rahul to rebase", List.of()).state());
    }

    @Test
    void tcU40_unknownName() {
        assertEquals(Item.UNKNOWN, resolve("Bob to fix it", List.of("Sam Okafor")).state());
    }

    @Test
    void tcC10to13_lookup() {
        assertEquals("Karan Joshi", DIR.lookup("karan joshi"));
        assertEquals("Meera Iyer", DIR.lookup("Meera"));
        assertEquals(4, assertThrows(ActionTrackException.class, () -> DIR.lookup("Priya")).exitCode());
        assertEquals(3, assertThrows(ActionTrackException.class, () -> DIR.lookup("Bob")).exitCode());
    }
}
