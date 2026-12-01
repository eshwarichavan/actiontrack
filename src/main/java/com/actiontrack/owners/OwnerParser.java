package com.actiontrack.owners;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Owner grammar at the start of a checkbox text (spec §6.1, FR-07, BR-10a, BR-10b). */
public final class OwnerParser {
    private static final String NAME = "[A-Z][A-Za-z'’-]+(?:\\s+[A-Z]\\.)?";
    private static final String SEP = "\\s*(?:&|\\band\\b)\\s*";
    private static final Pattern OWNER = Pattern.compile(
            "^(" + NAME + "(?:" + SEP + NAME + ")*)(?:\\s*\\(with\\s+([^)]*)\\))?\\s+to\\s+(.+)$");
    private static final Pattern HANDLE = Pattern.compile("^@([A-Za-z][A-Za-z'’-]*)\\s*:\\s*(.+)$");
    private static final Pattern INITIAL = Pattern.compile("^(\\S+)\\s+([A-Z])\\.$");
    private static final Set<String> PLACEHOLDERS = Set.of("everyone", "team", "tbd", "someone", "owner", "all", "anyone");

    private OwnerParser() { }

    /** A name as written: first name plus optional surname initial. */
    public record Token(String first, Character initial, String raw) { }

    /**
     * tokens empty + placeholder null = no owner at all; placeholder set = Everyone/TBD/... (unowned).
     */
    public record Parsed(List<Token> tokens, String placeholder, List<String> collaborators, String rawOwner, String remainder) {
        public boolean unowned() { return tokens.isEmpty(); }
    }

    public static Parsed parse(String text) {
        Matcher h = HANDLE.matcher(text);
        if (h.matches()) {
            String handle = h.group(1);
            String first = Character.toUpperCase(handle.charAt(0)) + handle.substring(1).toLowerCase(Locale.ROOT);
            return new Parsed(List.of(new Token(first, null, "@" + handle)), null, List.of(), "@" + handle, h.group(2).trim());
        }
        Matcher m = OWNER.matcher(text);
        if (!m.matches()) {
            return new Parsed(List.of(), null, List.of(), null, text.trim());
        }
        String ownerPart = m.group(1);
        String remainder = m.group(3).trim();
        if (PLACEHOLDERS.contains(ownerPart.toLowerCase(Locale.ROOT))) {
            return new Parsed(List.of(), ownerPart, List.of(), ownerPart, remainder);
        }
        List<Token> tokens = new ArrayList<>();
        for (String raw : ownerPart.split(SEP)) {
            Matcher im = INITIAL.matcher(raw.trim());
            if (im.matches()) {
                tokens.add(new Token(im.group(1), im.group(2).charAt(0), raw.trim()));
            } else {
                tokens.add(new Token(raw.trim(), null, raw.trim()));
            }
        }
        List<String> collaborators = new ArrayList<>();
        if (m.group(2) != null) {
            for (String c : m.group(2).split("\\s*(?:&|,|\\band\\b)\\s*")) {
                if (!c.isBlank()) {
                    collaborators.add(c.trim());
                }
            }
        }
        return new Parsed(tokens, null, collaborators, ownerPart, remainder);
    }
}
