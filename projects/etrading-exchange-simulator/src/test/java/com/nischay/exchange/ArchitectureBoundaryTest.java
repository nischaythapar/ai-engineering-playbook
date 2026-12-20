package com.nischay.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Enforces the pure-Java architectural boundary for {@code domain} and {@code engine}
 * without adding an external bytecode-analysis dependency.
 *
 * <p>Uses an import allowlist (covering both {@code import} and {@code import static})
 * plus forbidden package-prefix checks on comment-stripped source lines to catch
 * fully qualified references.
 */
class ArchitectureBoundaryTest {

    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//.*");
    private static final Pattern IMPORT_LINE = Pattern.compile("^import\\s+(?:static\\s+)?([\\w.*]+);$");

    private static final List<String> ALLOWED_DOMAIN_PREFIXES = List.of(
            "java."
    );

    private static final List<String> ALLOWED_ENGINE_PREFIXES = List.of(
            "java.",
            "com.nischay.exchange.domain."
    );

    private static final List<String> FORBIDDEN_TOKENS = List.of(
            "org.springframework.",
            "jakarta.",
            "javax.persistence.",
            "javax.sql.",
            "java.sql.",
            "com.fasterxml.jackson.",
            "org.slf4j.",
            "org.flywaydb.",
            "org.postgresql.",
            "io.micrometer.",
            "com.nischay.exchange.persistence.",
            "com.nischay.exchange.service.",
            "com.nischay.exchange.api.",
            "com.nischay.exchange.observability.",
            "com.nischay.exchange.config."
    );

    @Test
    void domainAndEnginePackagesMustStayPureJava() throws IOException {
        Path sourceRoot = Path.of("src/main/java/com/nischay/exchange");
        for (String pkg : List.of("domain", "engine")) {
            Path pkgDir = sourceRoot.resolve(pkg);
            assertThat(pkgDir).exists().isDirectory();
            try (Stream<Path> files = Files.walk(pkgDir)) {
                List<Path> javaFiles = files.filter(p -> p.toString().endsWith(".java")).toList();
                assertThat(javaFiles).isNotEmpty();
                for (Path file : javaFiles) {
                    String content = Files.readString(file);
                    List<String> violations = findViolations(pkg, content);
                    assertThat(violations)
                            .as("Boundary violations in %s", file)
                            .isEmpty();
                }
            }
        }
    }

    @Test
    void domainPackageMustNotDependOnEngine() throws IOException {
        Path domainDir = Path.of("src/main/java/com/nischay/exchange/domain");
        try (Stream<Path> files = Files.walk(domainDir)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                List<String> violations = findViolations("domain", Files.readString(file));
                assertThat(violations)
                        .as("domain must not depend on engine in %s", file)
                        .isEmpty();
            }
        }
    }

    @Test
    void regressionDetectsStaticImportForbiddenDependency() {
        String source = """
                package com.nischay.exchange.domain;
                import static org.springframework.util.Assert.notNull;
                public class Bad {}
                """;
        assertThat(findViolations("domain", source))
                .anyMatch(v -> v.contains("org.springframework.util.Assert.notNull"));
    }

    @Test
    void regressionDetectsFullyQualifiedForbiddenDependencies() {
        String springFqn = """
                package com.nischay.exchange.domain;
                public class Bad { org.springframework.stereotype.Component c; }
                """;
        String jdbcFqn = """
                package com.nischay.exchange.engine;
                public class Bad { java.sql.Connection conn; }
                """;
        String siblingFqn = """
                package com.nischay.exchange.domain;
                public class Bad { com.nischay.exchange.persistence.OrderRepository r; }
                """;
        String engineFromDomain = """
                package com.nischay.exchange.domain;
                public class Bad { com.nischay.exchange.engine.OrderBook b; }
                """;
        assertThat(findViolations("domain", springFqn)).isNotEmpty();
        assertThat(findViolations("engine", jdbcFqn)).isNotEmpty();
        assertThat(findViolations("domain", siblingFqn)).isNotEmpty();
        assertThat(findViolations("domain", engineFromDomain)).isNotEmpty();
    }

    @Test
    void regressionAllowsCleanJdkAndDomainFromEngine() {
        String cleanDomain = """
                package com.nischay.exchange.domain;
                // mentions org.springframework. in a comment only
                import java.util.UUID;
                import static java.util.Objects.requireNonNull;
                public record Good(UUID id) { public Good { requireNonNull(id); } }
                """;
        String cleanEngine = """
                package com.nischay.exchange.engine;
                import java.util.TreeMap;
                import com.nischay.exchange.domain.OrderId;
                public class GoodEngine { TreeMap<Long, OrderId> map; }
                """;
        assertThat(findViolations("domain", cleanDomain)).isEmpty();
        assertThat(findViolations("engine", cleanEngine)).isEmpty();
    }

    static List<String> findViolations(String pkg, String source) {
        List<String> violations = new ArrayList<>();
        List<String> allowedPrefixes = "domain".equals(pkg) ? ALLOWED_DOMAIN_PREFIXES : ALLOWED_ENGINE_PREFIXES;

        String withoutBlockComments = BLOCK_COMMENT.matcher(source).replaceAll("");
        for (String rawLine : withoutBlockComments.split("\\R")) {
            String line = LINE_COMMENT.matcher(rawLine).replaceAll("").strip();
            if (line.isEmpty()) {
                continue;
            }
            var importMatch = IMPORT_LINE.matcher(line);
            if (importMatch.matches()) {
                String imported = importMatch.group(1);
                boolean allowed = allowedPrefixes.stream().anyMatch(imported::startsWith);
                if (!allowed || imported.startsWith("java.sql.")) {
                    violations.add("Disallowed import: " + imported);
                }
                continue;
            }
            for (String token : FORBIDDEN_TOKENS) {
                if (line.contains(token)) {
                    violations.add("Forbidden reference '" + token + "' in line: " + line);
                }
            }
            if ("domain".equals(pkg) && line.contains("com.nischay.exchange.engine.")) {
                violations.add("Forbidden domain->engine reference in line: " + line);
            }
        }
        return violations;
    }
}
