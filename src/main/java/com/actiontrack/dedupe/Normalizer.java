package com.actiontrack.dedupe;

import com.actiontrack.model.Item;
import com.actiontrack.model.Mention;
import java.text.Normalizer.Form;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Task normalisation and dedupe key (spec §8.1, §8.2; BR-01, BR-02, D-03 exact match only). */
public final class Normalizer {
    private static final Set<String> STOP = Set.of("the", "a", "an", "our", "their", "his", "her", "its");
    static final char SEP = '\u001f';

    private Normalizer() { }

    public static String normalizeTask(String task) {
        String s = java.text.Normalizer.normalize(task, Form.NFKC).toLowerCase(Locale.ROOT).replace('’', '\'');
        s = s.replaceAll("[—–\\-,.;:!?()\"]", " ");
        List<String> kept = new ArrayList<>();
        for (String w : s.trim().split("\\s+")) {
            if (!w.isEmpty() && !STOP.contains(w)) {
                kept.add(w);
            }
        }
        return String.join(" ", kept);
    }

    public static String ownerKey(Mention m) {
        switch (m.ownerState) {
            case Item.RESOLVED: {
                List<String> o = new ArrayList<>();
                for (String n : m.owners) {
                    o.add(n.toLowerCase(Locale.ROOT));
                }
                o.sort(null);
                return String.join("+", o);
            }
            case Item.AMBIGUOUS: { // TD-16 (review M-4): keep resolved co-owners in the key
                List<String> o = new ArrayList<>();
                for (String n : m.owners) {
                    o.add(n.toLowerCase(Locale.ROOT));
                }
                o.sort(null);
                List<String> c = new ArrayList<>();
                for (String n : m.ownerCandidates) {
                    c.add(n.toLowerCase(Locale.ROOT));
                }
                c.sort(null);
                return String.join("+", o) + "?" + String.join("|", c);
            }
            case Item.UNOWNED:
                return "-" + (m.ownerRaw == null ? "" : m.ownerRaw.toLowerCase(Locale.ROOT));
            default:
                return "!" + (m.ownerRaw == null ? "" : m.ownerRaw.toLowerCase(Locale.ROOT));
        }
    }

    public static String key(Mention m) {
        return ownerKey(m) + SEP + normalizeTask(m.task);
    }
}
