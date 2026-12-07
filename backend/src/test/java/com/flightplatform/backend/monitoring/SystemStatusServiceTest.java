package com.flightplatform.backend.monitoring;

import com.flightplatform.backend.dto.SystemStatusDtos;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.actuate.info.InfoEndpoint;
import org.springframework.boot.health.actuate.endpoint.HealthEndpoint;

import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/** The system status never fails because a metric is missing: zero requests, no pool, no health or info endpoint. */
class SystemStatusServiceTest {
    private final StaticListableBeanFactory beans = new StaticListableBeanFactory();

    private SystemStatusService service(MeterRegistry registry) {
        return new SystemStatusService(registry, beans.getBeanProvider(HealthEndpoint.class), beans.getBeanProvider(InfoEndpoint.class));
    }

    @Test
    void withZeroRequestsAndNoMetricsTheStatusStillAnswers() {
        SystemStatusDtos.SystemStatus status = service(new SimpleMeterRegistry()).status();

        assertThat(status.httpRequests().total()).isZero();
        assertThat(status.httpRequests().meanMs()).isNull();
        assertThat(status.httpRequests().maxMs()).isNull();
        assertThat(status.httpRequests().clientErrors()).isZero();
        assertThat(status.httpRequests().serverErrors()).isZero();
        assertThat(status.databasePool().active()).isNull();
        assertThat(status.databasePool().max()).isNull();
        assertThat(status.memory().usedBytes()).as("read from the JVM when the gauge is missing").isPositive();
        assertThat(status.uptimeSeconds()).isGreaterThanOrEqualTo(0);
        assertThat(status.status()).isEqualTo("UNKNOWN");
        assertThat(status.database()).isEqualTo("UNKNOWN");
        assertThat(status.version()).isEqualTo("unknown");
        assertThat(status.measuredAt()).isNotNull();
    }

    @Test
    void requestsAreCountedByOutcome() {
        MeterRegistry registry = new SimpleMeterRegistry();
        Timer.builder("http.server.requests").tag("outcome", "SUCCESS").tag("uri", "/a").register(registry).record(10, TimeUnit.MILLISECONDS);
        Timer.builder("http.server.requests").tag("outcome", "SUCCESS").tag("uri", "/b").register(registry).record(30, TimeUnit.MILLISECONDS);
        Timer.builder("http.server.requests").tag("outcome", "CLIENT_ERROR").tag("uri", "/c").register(registry).record(20, TimeUnit.MILLISECONDS);
        Timer.builder("http.server.requests").tag("outcome", "SERVER_ERROR").tag("uri", "/d").register(registry).record(100, TimeUnit.MILLISECONDS);

        SystemStatusDtos.HttpRequests requests = service(registry).status().httpRequests();

        assertThat(requests.total()).isEqualTo(4);
        assertThat(requests.meanMs()).isEqualTo(40.0);
        assertThat(requests.maxMs()).isEqualTo(100.0);
        assertThat(requests.clientErrors()).isEqualTo(1);
        assertThat(requests.serverErrors()).isEqualTo(1);
    }
}
