package com.nischay.exchange.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Seeds the very first {@code ADMIN} user strictly from environment variables when
 * {@code app_users} is empty. Never creates default or hardcoded credentials (AUTH_DESIGN.md §1.6).
 */
@Component
public class BootstrapAdminInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapAdminInitializer.class);

    private final AuthUserRepository userRepository;
    private final AuthService authService;
    private final AuthProperties properties;

    public BootstrapAdminInitializer(
            AuthUserRepository userRepository,
            AuthService authService,
            AuthProperties properties
    ) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.countUsers() > 0) {
            return;
        }
        String username = properties.bootstrapAdminUsername();
        String password = properties.bootstrapAdminPassword();
        if (!StringUtils.hasText(username) || !StringUtils.hasText(password)) {
            log.warn("No users exist in app_users and EXCHANGE_BOOTSTRAP_ADMIN_USERNAME/PASSWORD are unset. "
                    + "No default account was created.");
            return;
        }
        AppUser admin = authService.createUser(
                null, username, password, UserRole.ADMIN, null, "bootstrap", true);
        log.info("Bootstrapped initial ADMIN account '{}' (userId={})", admin.username(), admin.userId());
    }
}
