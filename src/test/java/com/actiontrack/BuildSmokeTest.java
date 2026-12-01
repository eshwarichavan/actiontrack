package com.actiontrack;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** T-01: verifies the offline toolchain (JUnit 5, Java 17+, picocli and Jackson on the classpath). */
class BuildSmokeTest {

    @Test
    void t01_runtimeIsJava17OrNewer() {
        assertTrue(Runtime.version().feature() >= 17, "Java 17+ required");
    }

    @Test
    void t01_runtimeDependenciesResolve() {
        assertDoesNotThrow(() -> Class.forName("picocli.CommandLine"));
        assertDoesNotThrow(() -> Class.forName("com.fasterxml.jackson.databind.ObjectMapper"));
    }
}
