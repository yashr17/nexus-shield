package com.nexus.shield.sample;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the nexus-shield sample application.
 * Demonstrates end-to-end payload encryption using the nexus-shield starter
 * with the default {@link com.nexus.shield.crypto.LocalKeyProvider} (dev mode).
 */
@SpringBootApplication
public class NexusShieldSampleApplication {
    public static void main(String[] args) {
        SpringApplication.run(NexusShieldSampleApplication.class, args);
    }
}
