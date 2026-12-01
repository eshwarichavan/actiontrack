package com.actiontrack;

import static com.actiontrack.TestSupport.cli;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.actiontrack.TestSupport.Run;
import com.actiontrack.store.JsonStore;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end acceptance criteria on the sample notes/ (requirements §13). */
@Tag("ac")
class AcceptanceTest {
    @TempDir
    Path tmp;
    Path notes;
    Run ingest;

    @BeforeEach
    void setUp() throws Exception {
        notes = TestSupport.copyNotes(tmp);
        ingest = cli(tmp, "ingest", notes.toString());
    }

    private JsonNode items(String... filters) throws Exception {
        List<String> args = new ArrayList<>(List.of("list", "--json"));
        args.addAll(List.of(filters));
        Run r = cli(tmp, args.toArray(new String[0]));
        assertEquals(0, r.code(), r.err());
        return JsonStore.MAPPER.readTree(r.out()).get("items");
    }

    private JsonNode find(JsonNode items, String taskPart) {
        for (JsonNode i : items) {
            if (i.get("task").asText().contains(taskPart)) {
                return i;
            }
        }
        return null;
    }

    @Test
    void ac01to04_ingestReport() {
        assertEquals(0, ingest.code(), ingest.err());
        String out = ingest.out();
        assertTrue(out.contains("2026-09-09-notes-final-v2.md") && out.contains("empty file"));
        assertTrue(out.contains("scratch.md") && out.contains("not text / binary"));
        assertTrue(out.contains("untitled.md") && out.contains("missing meeting header"));
        assertTrue(out.contains("2026-10-03-sales-pipeline.md") && out.contains("missing or unparseable date"));
        assertTrue(out.contains("2026-09-19-offsite-draft.txt") && out.contains("not a .md file"));
        assertTrue(out.contains("notes ingested : 31"));
        assertTrue(cli(tmp, "-v", "ingest", notes.toString()).out().contains("2026-09-23-standup.md") );
    }

    @Test
    void ac05_fakeTasksNotImported() throws Exception {
        JsonNode all = items();
        assertEquals(null, find(all, "remediate finding"));
        assertEquals(null, find(all, "hardware tokens"));
        assertEquals(null, find(all, "brand kit"));
        assertEquals(null, find(all, "chase the vendor"));
        assertEquals(1, find(all, "refund affected customers").get("mention_count").asInt());
    }

    @Test
    void ac06_bulletVariantsAndNested() throws Exception {
        JsonNode all = items();
        assertEquals("2026-10-05", find(all, "validate targets").get("due").asText());
        assertEquals("2026-10-15", find(all, "customer survey").get("due").asText());
        assertEquals("2026-10-09", find(all, "cut cloud costs").get("due").asText());
    }

    @Test
    void ac07_reingestIsIdempotent() throws Exception {
        byte[] before = Files.readAllBytes(tmp.resolve("store.json"));
        Run again = cli(tmp, "ingest", notes.toString());
        assertTrue(again.out().contains("0 created"), again.out());
        assertTrue(again.out().contains("0 status changes"), again.out());
        assertEquals(new String(before), new String(Files.readAllBytes(tmp.resolve("store.json"))));
    }

    @Test
    void ac08to12_duplicatesAndOwners() throws Exception {
        JsonNode quote = find(items("--owner", "Priya Nair"), "revised quote to Acme");
        assertEquals("done", quote.get("status").asText());
        assertEquals(3, quote.get("mention_count").asInt());
        assertEquals("2026-09-11", quote.get("due").asText());
        JsonNode schema = find(items("--owner", "Rahul Verma"), "schema mapping");
        assertEquals("2026-09-07", schema.get("due").asText());
        assertEquals(2, schema.get("mention_count").asInt());
        assertTrue(find(items("--owner", "Priya Shah"), "invoice rounding tests") != null);
        assertEquals("done", find(items("--owner", "Sam Okafor"), "cloud budget").get("status").asText());
    }

    @Test
    void ac13to15_ambiguousMultiAndUnowned() throws Exception {
        JsonNode all = items();
        assertEquals("ambiguous", find(all, "hiring plan").get("owner_state").asText());
        assertEquals("ambiguous", find(all, "architecture overview").get("owner_state").asText());
        assertTrue(find(items("--owner", "Anita Desai"), "component API") != null);
        assertTrue(find(items("--owner", "Rahul Mehta"), "component API") != null);
        int unowned = 0;
        for (JsonNode i : all) {
            if (i.get("owner_state").asText().equals("unowned")) {
                unowned++;
            }
        }
        assertEquals(5, unowned);
    }

    @Test
    void ac16_ambiguousOwnerFilter() {
        Run r = cli(tmp, "list", "--owner", "Priya");
        assertEquals(4, r.code());
        assertTrue(r.err().contains("Priya Nair") && r.err().contains("Priya Shah"));
    }

    @Test
    void ac18to21_statusAndDueFilters() throws Exception {
        assertEquals(null, find(items("--status", "overdue", "--owner", "Sam Okafor"), "enable MFA"));
        Run later = cli(tmp, "list", "--json", "--status", "overdue", "--owner", "Sam Okafor", "--today", "2026-10-17");
        assertTrue(later.out().contains("enable MFA"));
        assertTrue(find(items("--status", "open"), "reconcile September ledger") != null);
        assertEquals(null, find(items("--status", "overdue"), "reconcile September ledger"));
        for (JsonNode i : items("--due-before", "2026-09-10")) {
            assertTrue(i.get("due").asText().compareTo("2026-09-10") < 0);
        }
        assertEquals(5, items("--owner", "Karan Joshi", "--status", "overdue").size());
    }

    @Test
    void ac23_invalidFilters() {
        assertEquals(2, cli(tmp, "list", "--status", "pending").code());
        assertEquals(2, cli(tmp, "list", "--due-before", "notadate").code());
    }

    @Test
    void ac24to27_done() throws Exception {
        String id = find(items("--owner", "Karan Joshi"), "board finance slide").get("id").asText();
        Run d = cli(tmp, "done", id);
        assertEquals(0, d.code());
        assertTrue(d.out().startsWith("Marked " + id));
        assertTrue(cli(tmp, "done", id).out().contains("already done"));
        assertEquals(3, cli(tmp, "done", "ZZZ999").code());
        cli(tmp, "ingest", notes.toString());
        assertEquals("done", find(items("--owner", "Karan Joshi"), "board finance slide").get("status").asText());
    }

    @Test
    void ac28_31_32_33_followup() throws Exception {
        Files.writeString(tmp.resolve("people.json"),
                "{\"people\":[{\"name\":\"Karan Joshi\",\"email\":\"karan.joshi@example.com\"}]}");
        Run dry = cli(tmp, "followup", "Karan Joshi", "--dry-run");
        assertEquals(0, dry.code(), dry.err());
        assertTrue(dry.out().contains("Subject: Follow-up: 9 open action items (5 overdue)"));
        assertFalse(dry.out().contains("revoke access"));
        assertFalse(Files.exists(tmp.resolve("outbox")));
        assertEquals(4, cli(tmp, "followup", "Priya").code());
        assertEquals(3, cli(tmp, "followup", "Lena Fischer").code());
        assertEquals(2, cli(tmp, "followup", "Karan Joshi", "--to", "not-an-email").code());

        Run queued = cli(tmp, "followup", "Karan Joshi");
        assertEquals(0, queued.code(), queued.err());
        Path outbox = tmp.resolve("outbox").resolve("20261015-karan-joshi.json");
        assertTrue(Files.exists(outbox));
        assertEquals("create_draft", JsonStore.MAPPER.readTree(Files.readString(outbox)).get("action").asText());
        Run confirm = cli(tmp, "followup", "--confirm", outbox.toString(), "--draft-id", "r-1");
        assertEquals(0, confirm.code(), confirm.err());
        assertTrue(confirm.out().contains("9 item(s)"));
    }
}
