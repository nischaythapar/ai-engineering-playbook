package com.nischay.exchange.auth;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Configuration properties for authentication and session lifetime (AUTH_DESIGN.md v1.1). */
@Validated
@ConfigurationProperties(prefix = "exchange.auth")
public record AuthProperties(
        @Min(10) @Max(15) int bcryptStrength,
        @Min(3) @Max(20) int maxFailedLogins,
        @Min(1) @Max(120) int lockoutMinutes,
        @Min(1) @Max(72) int absoluteSessionHours,
        boolean cookieSecure,
        String bootstrapAdminUsername,
        String bootstrapAdminPassword
) {
}
