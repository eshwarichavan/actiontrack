package com.actiontrack.followup;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** AC-30, BR-19, NFR-03, TC-G-11 (review H-4): the code must be structurally unable to send email. */
@Tag("ac")
class NeverSendTest {
    private static final Pattern SEND_API = Pattern.compile(
            "(?i)(send(Message|Email|Mail)\\s*\\(|messages\\.send|smtp|javax\\.mail|jakarta\\.mail|\"send_(email|message)\")");

    @Test
    void draftSenderExposesOnlyCreateDraft() {
        List<String> methods = new ArrayList<>();
        for (Method m : DraftSender.class.getDeclaredMethods()) {
            if (!m.isSynthetic()) {
                methods.add(m.getName());
            }
        }
        assertEquals(List.of("createDraft"), methods);
    }

    @Test
    void mainSourcesContainNoSendApi() throws Exception {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path f : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                List<String> lines = Files.readAllLines(f);
                for (int i = 0; i < lines.size(); i++) {
                    if (SEND_API.matcher(lines.get(i)).find()) {
                        hits.add(f + ":" + (i + 1) + "  " + lines.get(i).trim());
                    }
                }
            }
        }
        assertTrue(hits.isEmpty(), "send-capable API found:\n" + String.join("\n", hits));
    }

    @Test
    void noMailLibrariesOnClasspath() {
        for (String cls : Arrays.asList("javax.mail.Transport", "jakarta.mail.Transport")) {
            assertTrue(isAbsent(cls), cls + " must not be on the classpath");
        }
    }

    private static boolean isAbsent(String cls) {
        try {
            Class.forName(cls);
            return false;
        } catch (ClassNotFoundException e) {
            return true;
        }
    }
}
