package com.nischay.exchange.auth;

import com.nischay.exchange.auth.AuthExceptions.LoginRateLimitedException;
import java.util.concurrent.Semaphore;
import org.springframework.stereotype.Component;

/**
 * Bounded concurrency guard for expensive BCrypt login checks (protects the 2-OCPU ARM64 VM
 * from CPU saturation without requiring custom Caddy modules; AUTH_DESIGN.md v1.1 M2).
 */
@Component
public class LoginRateLimiter {

    private static final int MAX_CONCURRENT_BCRYPT = 4;
    private final Semaphore bcryptSlots = new Semaphore(MAX_CONCURRENT_BCRYPT);

    public <T> T executeWithPermit(ThrowingSupplier<T> action) {
        if (!bcryptSlots.tryAcquire()) {
            throw new LoginRateLimitedException();
        }
        try {
            return action.get();
        } finally {
            bcryptSlots.release();
        }
    }

    @FunctionalInterface
    public interface ThrowingSupplier<T> {
        T get();
    }
}
