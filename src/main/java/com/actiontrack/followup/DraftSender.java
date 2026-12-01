package com.actiontrack.followup;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.model.Records.Draft;
import com.actiontrack.model.Records.DraftResult;
import com.actiontrack.store.JsonStore;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Draft transport (spec §13.3, TD-01). The ONLY operation is createDraft: there is no send method,
 * so the tool is structurally unable to send email (BR-19, NFR-03).
 */
public interface DraftSender {

    DraftResult createDraft(Draft draft);

    /** --dry-run: no side effects (FR-35). */
    final class DryRun implements DraftSender {
        @Override
        public DraftResult createDraft(Draft draft) {
            return new DraftResult(null, "dry run: no draft created");
        }
    }

    /**
     * Default: writes the draft to .actiontrack/outbox/ for the Claude Code session to create via the
     * Gmail connector's create-draft tool, then `followup --confirm` records the draft id (TD-01, TD-02).
     */
    final class Outbox implements DraftSender {
        private final Path dir;
        private final LocalDate today;

        public Outbox(Path dir, LocalDate today) {
            this.dir = dir;
            this.today = today;
        }

        @Override
        public DraftResult createDraft(Draft draft) {
            String slug = draft.owner().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
            String base = today.format(DateTimeFormatter.BASIC_ISO_DATE) + "-" + slug;
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("action", "create_draft");
            payload.put("to", draft.to());
            payload.put("subject", draft.subject());
            payload.put("body", draft.body());
            payload.put("item_ids", draft.itemIds());
            payload.put("notice", "Create a Gmail DRAFT only. ActionTrack never sends email.");
            Path file = null;
            try {
                Files.createDirectories(dir);
                for (int n = 1; file == null; n++) { // review M-2: never overwrite an earlier draft request
                    Path candidate = dir.resolve(base + (n == 1 ? "" : "-" + n) + ".json");
                    try {
                        Files.writeString(candidate, JsonStore.toJson(payload), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                        file = candidate;
                    } catch (FileAlreadyExistsException e) {
                        // try the next suffix
                    }
                }
            } catch (IOException e) {
                throw ActionTrackException.connector("cannot write outbox file in " + dir + ": " + e.getMessage());
            }
            return new DraftResult(file.toString(), "queued in outbox");
        }
    }
}
