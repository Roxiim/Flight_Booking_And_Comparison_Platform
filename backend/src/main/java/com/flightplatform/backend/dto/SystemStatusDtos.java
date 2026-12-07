package com.flightplatform.backend.dto;

import java.time.Instant;

/** System status page (platform admin): a summary of Actuator/Micrometer data, without any configuration or secrets. */
public final class SystemStatusDtos {
    private SystemStatusDtos() { }

    /**
     * {@code status} and {@code database} are health codes (UP, DOWN, OUT_OF_SERVICE, UNKNOWN). Values that are not
     * available yet are null (or 0 for counters), never an error.
     */
    public record SystemStatus(String status, String database, Instant measuredAt, long uptimeSeconds, Memory memory,
                               DatabasePool databasePool, HttpRequests httpRequests, String version) { }

    /** JVM heap. */
    public record Memory(Long usedBytes, Long maxBytes) { }

    /** Connection pool of the database. */
    public record DatabasePool(Integer active, Integer max) { }

    /**
     * HTTP requests since the application started: count, mean duration, the maximum duration Micrometer still holds
     * (its recent window, about 2 minutes), and the 4xx/5xx responses.
     */
    public record HttpRequests(long total, Double meanMs, Double maxMs, long clientErrors, long serverErrors) { }
}
