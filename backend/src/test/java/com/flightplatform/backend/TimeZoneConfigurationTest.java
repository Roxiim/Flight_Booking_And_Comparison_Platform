package com.flightplatform.backend;

import org.junit.jupiter.api.Test;

import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Audit 01 / C-01: java.time values must reach MySQL without Connector/J converting them through the JVM time zone.
 * The test reads the production file directly (the test classpath has its own application.properties).
 * The end-to-end effect is verified against MySQL on the audit instance (see docs/audit/01-customer.md).
 */
class TimeZoneConfigurationTest {
    private static final String KEY = "spring.jpa.properties.hibernate.type.java_time_use_direct_jdbc";

    @Test
    void productionConfigurationPassesJavaTimeValuesDirectlyToJdbc() throws Exception {
        assertEquals("true", load(Path.of("src/main/resources/application.properties")).getProperty(KEY));
    }

    @Test
    void testConfigurationUsesTheSameJavaTimeBinding() throws Exception {
        assertEquals("true", load(Path.of("src/test/resources/application.properties")).getProperty(KEY));
    }

    private static Properties load(Path file) throws Exception {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { properties.load(reader); }
        return properties;
    }
}
