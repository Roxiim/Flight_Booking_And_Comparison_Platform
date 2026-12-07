package com.flightplatform.backend.monitoring;

import com.flightplatform.backend.dto.SystemStatusDtos;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.TimeGauge;
import io.micrometer.core.instrument.Timer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.boot.health.actuate.endpoint.HealthDescriptor;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;
import org.springframework.stereotype.Service;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * System status page: reads the Actuator health and info endpoints and the Micrometer registry in-process, so the
 * browser never calls /actuator/** itself. Only numbers and status codes leave this class: no database URL,
 * environment, configuration or file paths. A metric that is not there yet gives null (or 0), never an error.
 */
@Service
public class SystemStatusService {
    static final String HTTP_REQUESTS = "http.server.requests";
    private final MeterRegistry registry;
    private final ObjectProvider<HealthEndpoint> health;
    private final ObjectProvider<InfoEndpoint> info;

    public SystemStatusService(MeterRegistry registry, ObjectProvider<HealthEndpoint> health, ObjectProvider<InfoEndpoint> info) {
        this.registry = registry;
        this.health = health;
        this.info = info;
    }

    public SystemStatusDtos.SystemStatus status() {
        HealthEndpoint endpoint = health.getIfAvailable();
        return new SystemStatusDtos.SystemStatus(code(endpoint, false), code(endpoint, true), Instant.now(), uptimeSeconds(),
                memory(), pool(), requests(), version());
    }

    private static String code(HealthEndpoint endpoint, boolean database) {
        if (endpoint == null) return "UNKNOWN";
        try {
            HealthDescriptor descriptor = database ? endpoint.healthForPath("db") : endpoint.health();
            return descriptor == null ? "UNKNOWN" : descriptor.getStatus().getCode();
        } catch (RuntimeException e) {
            return "DOWN";
        }
    }

    private long uptimeSeconds() {
        TimeGauge uptime = registry.find("process.uptime").timeGauge();
        if (uptime != null) return (long) uptime.value(TimeUnit.SECONDS);
        return ManagementFactory.getRuntimeMXBean().getUptime() / 1000;
    }

    private SystemStatusDtos.Memory memory() {
        Collection<Gauge> used = registry.find("jvm.memory.used").tag("area", "heap").gauges();
        Collection<Gauge> max = registry.find("jvm.memory.max").tag("area", "heap").gauges();
        Runtime runtime = Runtime.getRuntime();
        long usedBytes = used.isEmpty() ? runtime.totalMemory() - runtime.freeMemory() : (long) sumPositive(used);
        long maxBytes = max.isEmpty() || sumPositive(max) <= 0 ? runtime.maxMemory() : (long) sumPositive(max);
        return new SystemStatusDtos.Memory(usedBytes, maxBytes);
    }

    private SystemStatusDtos.DatabasePool pool() {
        Collection<Gauge> active = registry.find("hikaricp.connections.active").gauges();
        Collection<Gauge> max = registry.find("hikaricp.connections.max").gauges();
        return new SystemStatusDtos.DatabasePool(active.isEmpty() ? null : (int) sumPositive(active),
                max.isEmpty() ? null : (int) sumPositive(max));
    }

    private SystemStatusDtos.HttpRequests requests() {
        long total = 0, clientErrors = 0, serverErrors = 0;
        double totalMs = 0, maxMs = 0;
        for (Timer timer : registry.find(HTTP_REQUESTS).timers()) {
            long count = timer.count();
            total += count;
            totalMs += timer.totalTime(TimeUnit.MILLISECONDS);
            maxMs = Math.max(maxMs, timer.max(TimeUnit.MILLISECONDS));
            String outcome = timer.getId().getTag("outcome");
            if ("CLIENT_ERROR".equals(outcome)) clientErrors += count;
            if ("SERVER_ERROR".equals(outcome)) serverErrors += count;
        }
        Double mean = total == 0 ? null : round(totalMs / total);
        Double max = total == 0 ? null : round(maxMs);
        return new SystemStatusDtos.HttpRequests(total, mean, max, clientErrors, serverErrors);
    }

    private String version() {
        InfoEndpoint endpoint = info.getIfAvailable();
        if (endpoint == null) return "unknown";
        Map<String, Object> details = endpoint.info();
        if (details.get("build") instanceof Map<?, ?> build && build.get("version") != null) return String.valueOf(build.get("version"));
        if (details.get("app") instanceof Map<?, ?> app && app.get("version") != null) return String.valueOf(app.get("version"));
        return "unknown";
    }

    private static double sumPositive(Collection<Gauge> gauges) {
        return gauges.stream().mapToDouble(Gauge::value).filter(value -> !Double.isNaN(value) && value > 0).sum();
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
