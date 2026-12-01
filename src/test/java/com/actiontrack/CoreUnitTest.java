package com.actiontrack;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.actiontrack.dedupe.StatusRules;
import com.actiontrack.error.ActionTrackException;
import com.actiontrack.error.MalformedNoteException;
import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import com.actiontrack.model.Records.Note;
import com.actiontrack.parser.NoteParser;
import com.actiontrack.parser.NoteReader;
import com.actiontrack.store.JsonStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Unit gaps from the code review (M-8): reader, parser state machine, store, status rules. */
class CoreUnitTest {
    @TempDir
    Path tmp;

    private static final String HEADER = "# Meeting: T\nDate: 2026-10-01\nAttendees: Sam Okafor\n\n";

    private String reason(byte[] bytes) throws Exception {
        Path f = Files.write(tmp.resolve("n.md"), bytes);
        return assertThrows(MalformedNoteException.class, () -> NoteReader.readText(f)).reason();
    }

    @Test
    void tcU03to06_readerRejectsEmptyWhitespaceBinaryInvalidUtf8() throws Exception {
        assertEquals("empty file", reason(new byte[0]));
        assertEquals("empty file", reason(" \r\n\t\n".getBytes()));
        assertEquals("not text / binary", reason(new byte[] {'#', 0, 'x'}));
        assertEquals("not text / binary", reason(new byte[] {'C', 'a', 'f', (byte) 0xE9}));
    }

    @Test
    void tcU07_08_bomAndCrlfNormalised() throws Exception {
        String lf = HEADER + "- [ ] Sam to send x by Friday\n";
        Path a = Files.writeString(tmp.resolve("a.md"), "﻿" + lf.replace("\n", "\r\n"));
        Note crlf = NoteParser.parse("a.md", NoteReader.readText(a));
        Note plain = NoteParser.parse("a.md", lf);
        assertEquals(plain.title(), crlf.title());
        assertEquals(plain.items(), crlf.items());
    }

    @Test
    void tcU09_sizeCap() throws Exception {
        byte[] big = new byte[(int) NoteReader.MAX_BYTES + 1];
        java.util.Arrays.fill(big, (byte) 'a');
        assertEquals("file too large", reason(big));
    }

    @Test
    void tcU21to27_stateMachine() {
        String body = HEADER
                + "```\n- [ ] Owner to remediate\n```\n"
                + "~~~\n- [ ] Owner to remediate\n~~~\n"
                + "<!-- - [ ] Sam to buy tokens -->\n"
                + "<!--\n- [ ] Sam to hidden\n-->\n"
                + "> - [ ] Karan to refund\n"
                + "-[ ] a\n- [] b\n- [y] c\n1. [ ] d\n"
                + "* [ ] Sam to star\n+ [X] Sam to plus\n  - [ ] Sam to nested\n";
        Note n = NoteParser.parse("s.md", body);
        assertEquals(3, n.items().size(), n.items().toString());
    }

    @Test
    void tcU85_corruptAndUnknownSchemaStoreUntouched() throws Exception {
        Path bad = Files.writeString(tmp.resolve("bad.json"), "{bad");
        assertEquals(1, assertThrows(ActionTrackException.class, () -> new JsonStore(bad).load()).exitCode());
        assertArrayEquals("{bad".getBytes(), Files.readAllBytes(bad));
        Path v99 = Files.writeString(tmp.resolve("v99.json"), "{\"schema_version\": 99}");
        assertThrows(ActionTrackException.class, () -> new JsonStore(v99).load());
    }

    @Test
    void tcU78_81_overdueBoundaryAndManualDoneReopen() {
        Item i = new Item();
        i.notesStatus = Item.OPEN;
        i.due = "2026-10-16";
        i.mentions.add(mention("2026-10-09", false));
        assertEquals("open", StatusRules.effectiveStatus(i, LocalDate.parse("2026-10-16")));
        assertEquals("overdue", StatusRules.effectiveStatus(i, LocalDate.parse("2026-10-17")));

        i.manualDoneOn = "2026-10-15";
        assertEquals("done", StatusRules.storedStatus(i));
        i.mentions.add(mention("2026-10-15", false));
        assertEquals("done", StatusRules.storedStatus(i), "same-day mention does not reopen");
        i.mentions.add(mention("2026-10-16", false));
        assertEquals("open", StatusRules.storedStatus(i), "newer open mention reopens (D-04)");
    }

    private static Mention mention(String date, boolean checked) {
        Mention m = new Mention();
        m.meetingDate = date;
        m.checked = checked;
        return m;
    }
}
