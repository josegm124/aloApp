package com.cead.prospect.infrastructure.security;

import com.cead.prospect.application.port.SecretKey;
import com.cead.prospect.application.port.SecretProvider;
import com.cead.prospect.config.KeychainProperties;
import com.cead.prospect.exception.ErrorCode;
import com.cead.prospect.exception.ProspectAutomationException;
import com.cead.prospect.exception.SecretNotFoundException;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads credentials from the macOS login Keychain by shelling out to {@code /usr/bin/security}.
 *
 * <p>This class is the <em>only</em> place in the codebase that knows the Keychain exists. Every
 * other layer depends on {@link SecretProvider}, so swapping in a different vault later means
 * writing one new class and changing no use case.
 *
 * <p>Handling rules, all of them deliberate:
 *
 * <ul>
 *   <li>The secret travels back through the child's stdout and is never written to a log, an
 *       exception message, a file, or an HTTP response.
 *   <li>Values are never supplied on a command line — {@code ps} would expose them.
 *   <li>{@code isConfigured} runs the lookup <em>without</em> {@code -w}, so an existence check
 *       never materialises the secret at all.
 *   <li>stdout and stderr are drained on separate threads so that {@code waitFor(timeout)} is a
 *       real timeout: a Keychain prompt waiting on a human must not hang an HTTP request forever.
 * </ul>
 */
@Component
public class MacOsKeychainSecretProvider implements SecretProvider {

    private static final Logger log = LoggerFactory.getLogger(MacOsKeychainSecretProvider.class);

    private static final Path SECURITY_BINARY = Path.of("/usr/bin/security");

    /** {@code security} exit code when the requested item is absent from the keychain. */
    private static final int EXIT_ITEM_NOT_FOUND = 44;

    /** {@code security} exit code when the user dismissed the access prompt. */
    private static final int EXIT_USER_CANCELED = 128;

    /** Grace period for collecting output once the child has already exited. */
    private static final long DRAIN_TIMEOUT_MS = 2_000;

    private final KeychainProperties properties;

    /** Daemon threads: draining a child's pipes must never keep the JVM alive. */
    private final ExecutorService streamReaders =
            Executors.newCachedThreadPool(
                    runnable -> {
                        Thread t = new Thread(runnable, "keychain-stream-reader");
                        t.setDaemon(true);
                        return t;
                    });

    public MacOsKeychainSecretProvider(KeychainProperties properties) {
        this.properties = properties;
    }

    @PreDestroy
    void shutdown() {
        streamReaders.shutdownNow();
    }

    @Override
    public String require(SecretKey name) {
        // Service-only lookup: each credential is registered under its own service string with an
        // inconsistently-typed account (one entry even carries a trailing space on "account"), so
        // matching on -s alone is what actually resolves against the real Keychain state.
        Result result =
                run(
                        List.of(
                                SECURITY_BINARY.toString(),
                                "find-generic-password",
                                "-s", name.account(),
                                "-w"),
                        name);

        if (result.exitCode() == 0) {
            String value = result.stdout().strip();
            if (value.isEmpty()) {
                throw new SecretNotFoundException(
                        registrationHint(name, "the entry exists but holds an empty value"),
                        "empty keychain value for service=" + name.account());
            }
            // Records that a lookup happened, never what it returned.
            log.debug("keychain lookup succeeded service={}", name.account());
            return value;
        }

        throw translateFailure(name, result);
    }

    @Override
    public boolean isConfigured(SecretKey name) {
        // No -w: prints the item's attributes, not its password.
        Result result =
                run(
                        List.of(SECURITY_BINARY.toString(), "find-generic-password", "-s", name.account()),
                        name);
        return result.exitCode() == 0;
    }

    private ProspectAutomationException translateFailure(SecretKey name, Result result) {
        if (result.exitCode() == EXIT_ITEM_NOT_FOUND) {
            return new SecretNotFoundException(
                    registrationHint(name, "it is not registered in the macOS Keychain"),
                    "security exit=44 service=%s".formatted(name.account()));
        }
        if (result.exitCode() == EXIT_USER_CANCELED) {
            return new SecretNotFoundException(
                    ("Access to the macOS Keychain was denied for '%s'. Re-run and choose Allow, or"
                                    + " grant 'Always Allow' in Keychain Access.")
                            .formatted(name.description()),
                    "security exit=128 (user canceled) service=" + name.account());
        }
        return new ProspectAutomationException(
                ErrorCode.SECRET_NOT_FOUND,
                "Could not read '%s' from the macOS Keychain.".formatted(name.description()),
                // stderr from security(1) never contains the password itself.
                "security exit=%d stderr=%s".formatted(result.exitCode(), result.stderr()));
    }

    private String registrationHint(SecretKey name, String because) {
        return ("The credential '%s' is unavailable because %s. Register it with:"
                        + " security add-generic-password -s %s -w")
                .formatted(name.description(), because, name.account());
    }

    private Result run(List<String> command, SecretKey name) {
        if (!Files.isExecutable(SECURITY_BINARY)) {
            throw new ProspectAutomationException(
                    ErrorCode.SECRET_NOT_FOUND,
                    "This application reads credentials from the macOS Keychain and must run on"
                            + " macOS.",
                    "missing " + SECURITY_BINARY);
        }

        Process process = null;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(false).start();
            // security(1) reads nothing from stdin; closing it avoids a stuck child.
            process.getOutputStream().close();

            // Drain both pipes concurrently, otherwise a full pipe buffer would deadlock the child
            // and waitFor(timeout) below would be measuring the wrong thing.
            Future<String> stdout = streamReaders.submit(readTask(process.getInputStream()));
            Future<String> stderr = streamReaders.submit(readTask(process.getErrorStream()));

            long timeoutMs = properties.lookupTimeout().toMillis();
            if (!process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                stdout.cancel(true);
                stderr.cancel(true);
                throw new ProspectAutomationException(
                        ErrorCode.SECRET_NOT_FOUND,
                        ("Reading '%s' from the macOS Keychain timed out after %d ms. A Keychain"
                                        + " prompt may be waiting for a response.")
                                .formatted(name.description(), timeoutMs),
                        "security timed out");
            }

            return new Result(
                    process.exitValue(),
                    stdout.get(DRAIN_TIMEOUT_MS, TimeUnit.MILLISECONDS),
                    stderr.get(DRAIN_TIMEOUT_MS, TimeUnit.MILLISECONDS).strip());

        } catch (IOException e) {
            throw new ProspectAutomationException(
                    ErrorCode.SECRET_NOT_FOUND,
                    "Could not invoke the macOS Keychain.",
                    "IOException running security(1)",
                    e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ProspectAutomationException(
                    ErrorCode.SECRET_NOT_FOUND,
                    "Keychain lookup was interrupted.",
                    "InterruptedException running security(1)",
                    e);
        } catch (java.util.concurrent.ExecutionException
                | java.util.concurrent.TimeoutException e) {
            throw new ProspectAutomationException(
                    ErrorCode.SECRET_NOT_FOUND,
                    "Could not read the response from the macOS Keychain.",
                    e.getClass().getSimpleName() + " draining security(1) output",
                    e);
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private java.util.concurrent.Callable<String> readTask(InputStream stream) {
        return () -> {
            try (stream) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        };
    }

    /** Raw outcome of one {@code security} invocation. {@code stdout} may hold a secret. */
    private record Result(int exitCode, String stdout, String stderr) {}
}
