package com.nischay.exchange.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ExchangePropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @Test
    void bindsSensibleDefaults() {
        runner.run(ctx -> {
            ExchangeProperties props = ctx.getBean(ExchangeProperties.class);
            assertThat(props.commandQueueCapacity()).isEqualTo(1024);
            assertThat(props.shutdownDrainTimeoutMs()).isEqualTo(5000L);
            assertThat(props.defaultBookDepth()).isEqualTo(10);
            assertThat(props.maxBookDepth()).isEqualTo(50);
            assertThat(props.defaultTradePageSize()).isEqualTo(50);
            assertThat(props.maxTradePageSize()).isEqualTo(200);
        });
    }

    @Test
    void rejectsOutOfRangeQueueCapacity() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();
        ExchangeProperties invalid = new ExchangeProperties(2, 5000L, 10, 50, 50, 200);
        assertThat(validator.validate(invalid))
                .isNotEmpty()
                .anyMatch(v -> v.getPropertyPath().toString().equals("commandQueueCapacity"));
    }

    @Configuration
    @EnableConfigurationProperties(ExchangeProperties.class)
    static class TestConfig {
    }
}
