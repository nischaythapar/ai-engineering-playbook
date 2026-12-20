package com.nischay.exchange;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Entry point for the educational Electronic Trading Exchange Simulator.
 * Fictional instruments and synthetic market data only.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class ExchangeSimulatorApplication {

    public static void main(String[] args) {
        SpringApplication.run(ExchangeSimulatorApplication.class, args);
    }
}
