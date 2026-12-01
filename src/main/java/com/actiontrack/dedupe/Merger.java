package com.actiontrack.dedupe;

import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Merges mentions into items: keys, stable IDs, per-file replacement, derived fields (spec §8.2, §8.3). */
public final class Merger {
    private static final Comparator<Mention> ORDER = Comparator
            .comparing((Mention m) -> m.meetingDate)
            .thenComparing(m -> m.file)
            .thenComparingInt(m -> m.line);

    private final TreeMap<String, Item> items;
    private final Map<String, String> idByKey = new HashMap<>();
    /** (file, line) of every dropped mention → the item it belonged to before this run (TD-13). */
    private final Map<String, String> previousOwnerOf = new HashMap<>();
    private final Set<String> createdThisRun = new LinkedHashSet<>();
    private int created;
    private int merged;
    private int rekeyed;

    public Merger(TreeMap<String, Item> items) {
        this.items = items;
        for (Item i : items.values()) {
            idByKey.put(i.key, i.id);
        }
    }

    public int created() { return created; }
    public int merged() { return merged; }
    public int rekeyed() { return rekeyed; }

    /** TD-04: a re-ingested file's old mentions are replaced by its current ones. */
    public void dropMentionsFrom(Set<String> files) {
        for (Item i : items.values()) {
            for (Mention m : i.mentions) {
                if (files.contains(m.file)) {
                    previousOwnerOf.put(location(m), i.id);
                }
            }
            i.mentions.removeIf(m -> files.contains(m.file));
        }
    }

    /**
     * TD-13 (code review H-1): if a mention moved to a new key only because owner resolution changed,
     * and its previous item is now empty, re-key the previous item so it keeps its ID, manual done and drafts.
     */
    public void reconcile() {
        for (String newId : createdThisRun) {
            Item fresh = items.get(newId);
            if (fresh == null) {
                continue;
            }
            String oldId = null;
            for (Mention m : fresh.mentions) {
                oldId = previousOwnerOf.get(location(m));
                if (oldId != null) {
                    break;
                }
            }
            Item old = oldId == null ? null : items.get(oldId);
            if (old == null || old == fresh || !old.mentions.isEmpty()) {
                continue;
            }
            idByKey.remove(old.key);
            old.key = fresh.key;
            old.mentions = fresh.mentions;
            items.remove(newId);
            idByKey.put(old.key, old.id);
            created--;
            rekeyed++;
        }
        createdThisRun.clear();
    }

    private static String location(Mention m) {
        return m.file + "\u0000" + m.line;
    }

    public void add(Mention mention) {
        String key = Normalizer.key(mention);
        String id = idByKey.get(key);
        Item item;
        if (id == null) {
            item = new Item();
            item.id = allocateId(key);
            item.key = key;
            items.put(item.id, item);
            idByKey.put(key, item.id);
            createdThisRun.add(item.id);
            created++;
        } else {
            item = items.get(id);
            merged++;
        }
        boolean seen = item.mentions.stream().anyMatch(m -> m.file.equals(mention.file) && m.line == mention.line);
        if (!seen) {
            item.mentions.add(mention);
        }
    }

    /** Recomputes all derived fields; a pure function of the mentions (BR-03, BR-04, BR-06). */
    public void deriveAll() {
        for (Item i : items.values()) {
            derive(i);
        }
    }

    public static void derive(Item item) {
        item.mentions.sort(ORDER);
        if (item.mentions.isEmpty()) {
            item.orphaned = true;
            return;
        }
        item.orphaned = false;
        Mention latest = item.mentions.get(item.mentions.size() - 1);
        item.notesStatus = latest.checked ? Item.DONE : Item.OPEN;
        item.task = latest.task;
        item.owners = new ArrayList<>(latest.owners);
        item.ownerState = latest.ownerState;
        item.ownerRaw = latest.ownerRaw;
        item.ownerCandidates = new ArrayList<>(latest.ownerCandidates);
        item.collaborators = new ArrayList<>(latest.collaborators);
        item.firstSeen = item.mentions.get(0).meetingDate;
        item.lastSeen = latest.meetingDate;
        item.due = null;
        item.dueRaw = null;
        item.dueSource = null;
        item.dueNote = null;
        for (int k = item.mentions.size() - 1; k >= 0; k--) {
            Mention m = item.mentions.get(k);
            if (m.due != null) {
                item.due = m.due;
                item.dueRaw = m.dueRaw;
                item.dueSource = m.file + ":" + m.line;
                break;
            }
        }
        if (item.due == null) {
            for (int k = item.mentions.size() - 1; k >= 0; k--) {
                if (item.mentions.get(k).dueNote != null) {
                    item.dueNote = item.mentions.get(k).dueNote;
                    item.dueRaw = item.mentions.get(k).dueRaw;
                    break;
                }
            }
        }
    }

    /** SHA-1 prefix of 6 hex chars, extended to 8 then 10 on collision (FR-15, TD-05). */
    private String allocateId(String key) {
        String hex = sha1(key);
        for (int len : new int[] {6, 8, 10, 40}) {
            String candidate = hex.substring(0, len);
            Item existing = items.get(candidate);
            if (existing == null || existing.key.equals(key)) {
                return candidate;
            }
        }
        return hex;
    }

    static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static Collection<Item> sortedById(Map<String, Item> items) {
        return new TreeMap<>(items).values();
    }
}
