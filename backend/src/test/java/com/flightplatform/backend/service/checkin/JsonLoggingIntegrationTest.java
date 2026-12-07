package com.flightplatform.backend.service.checkin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ch.qos.logback.classic.LoggerContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.LoggerFactory;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;

/** Structured logging: with LOGGING_STRUCTURED_FORMAT_CONSOLE=logstash every log line is one JSON object that carries the request id. */
@SpringBootTest(properties = "logging.structured.format.console=logstash")
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class JsonLoggingIntegrationTest {

    @Autowired MockMvc mvc;

    /**
     * Spring Boot configures Logback once per JVM: when an earlier test context already did it, it skips the new
     * format. Clearing its marker before this context starts makes it apply logging.structured.format.console here.
     */
    @BeforeAll
    static void letThisContextConfigureLogging() {
        ((LoggerContext) LoggerFactory.getILoggerFactory()).removeObject(LoggingSystem.class.getName());
    }

    @Test
    void requestLogLinesAreJsonWithTheRequestId(CapturedOutput output) throws Exception {
        mvc.perform(get("/api/health").header("X-Request-Id", "json-req-7")).andExpect(header().string("X-Request-Id", "json-req-7"));
        ObjectMapper json = new ObjectMapper();
        JsonNode line = output.getOut().lines().filter(l -> l.contains("json-req-7")).findFirst()
                .map(l -> { try { return json.readTree(l); } catch (Exception e) { throw new AssertionError("not JSON: " + l, e); } })
                .orElseThrow(() -> new AssertionError("no log line with the request id"));
        assertThat(line.get("requestId").asText()).isEqualTo("json-req-7");
        assertThat(line.get("message").asText()).contains("GET /api/health").contains("200");
        assertThat(line.has("@timestamp")).isTrue();
    }
}
