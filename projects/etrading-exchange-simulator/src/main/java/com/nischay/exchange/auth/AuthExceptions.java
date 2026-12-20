package com.nischay.exchange.auth;

/** Typed authentication and admin-management exceptions mapped to RFC 9457 ProblemDetail. */
public final class AuthExceptions {

    private AuthExceptions() {
    }

    public static final class AuthenticationFailedException extends RuntimeException {
        public AuthenticationFailedException() {
            super("Invalid credentials");
        }
    }

    public static final class LoginRateLimitedException extends RuntimeException {
        public LoginRateLimitedException() {
            super("Too many login attempts. Please wait and try again.");
        }
    }

    public static final class UserAlreadyExistsException extends RuntimeException {
        public UserAlreadyExistsException(String message) {
            super(message);
        }
    }

    public static final class UserNotFoundException extends RuntimeException {
        public UserNotFoundException(String userId) {
            super("User not found: " + userId);
        }
    }

    public static final class SelfDisableForbiddenException extends RuntimeException {
        public SelfDisableForbiddenException(String message) {
            super(message);
        }
    }
}
