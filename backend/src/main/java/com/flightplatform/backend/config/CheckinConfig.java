package com.flightplatform.backend.config;

import com.flightplatform.backend.service.checkin.CheckinProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/** Online check-in settings (checkin.*) and the clock the check-in code reads, so tests can replace it. */
@Configuration
@EnableConfigurationProperties(CheckinProperties.class)
public class CheckinConfig {
    @Bean
    @ConditionalOnMissingBean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
