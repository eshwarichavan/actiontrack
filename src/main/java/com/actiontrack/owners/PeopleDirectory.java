package com.actiontrack.owners;

import com.actiontrack.error.ActionTrackException;
import com.actiontrack.model.Item;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Directory of known people and owner resolution (spec §6.2, §6.3, §6.5; BR-07, BR-08, BR-09). Never guesses. */
public final class PeopleDirectory {
    private final TreeSet<String> people = new TreeSet<>();

    public PeopleDirectory(Collection<String> fullNames) {
        people.addAll(fullNames);
    }

    public List<String> all() { return List.copyOf(people); }

    /** Result for one owner token. warning is a code from spec §12 or null. */
    public record TokenResult(String state, String name, List<String> candidates, String warning) { }

    public TokenResult resolve(OwnerParser.Token token, List<String> attendees) {
        List<String> found;
        String warning = null;
        if (token.initial() != null) {
            found = matching(attendees, token);
            if (found.isEmpty()) {
                found = matching(people, token);
            }
        } else if (!attendees.isEmpty()) {
            found = matching(attendees, token);
            if (found.isEmpty()) {
                found = matching(people, token);
                if (found.size() == 1) {
                    warning = "owner_not_attendee";
                }
            }
        } else {
            found = matching(people, token);
        }
        if (found.size() == 1) {
            return new TokenResult(Item.RESOLVED, found.get(0), List.of(), warning);
        }
        if (found.size() > 1) {
            return new TokenResult(Item.AMBIGUOUS, null, found, "ambiguous_owner");
        }
        return new TokenResult(Item.UNKNOWN, null, List.of(), "unknown_owner");
    }

    /** Lookup for --owner / followup: full name, else unique first name (spec §6.5, FR-18, FR-31). */
    public String lookup(String name) {
        String n = name.trim().replaceAll("\\s+", " ");
        for (String p : people) {
            if (p.equalsIgnoreCase(n)) {
                return p;
            }
        }
        List<String> byFirst = new ArrayList<>();
        if (!n.contains(" ")) {
            for (String p : people) {
                if (first(p).equalsIgnoreCase(n)) {
                    byFirst.add(p);
                }
            }
        }
        if (byFirst.size() == 1) {
            return byFirst.get(0);
        }
        if (byFirst.size() > 1) {
            throw ActionTrackException.ambiguousOwner(n, byFirst);
        }
        throw ActionTrackException.notFound("PERSON_NOT_FOUND", "no person named \"" + n + "\". Known people: "
                + String.join(", ", people));
    }

    public static String first(String fullName) {
        return fullName.trim().split("\\s+")[0];
    }

    private static List<String> matching(Collection<String> names, OwnerParser.Token t) {
        List<String> out = new ArrayList<>();
        for (String full : names) {
            String[] parts = full.trim().split("\\s+");
            if (!parts[0].equalsIgnoreCase(t.first())) {
                continue;
            }
            if (t.initial() != null) {
                String surname = parts[parts.length - 1];
                if (parts.length < 2 || Character.toUpperCase(surname.charAt(0)) != Character.toUpperCase(t.initial())) {
                    continue;
                }
            }
            if (!out.contains(full)) {
                out.add(full);
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    @Override
    public String toString() {
        return "PeopleDirectory" + people.toString().toLowerCase(Locale.ROOT);
    }
}
