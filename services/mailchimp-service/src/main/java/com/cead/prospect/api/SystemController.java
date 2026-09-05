package com.cead.prospect.api;

import com.cead.prospect.api.dto.common.SecretStatusResponse;
import com.cead.prospect.application.port.MailchimpSecretName;
import com.cead.prospect.application.port.SecretProvider;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Free, side-effect-free checks. Useful to an LLM client as a first step: it can find out whether
 * Mailchimp is usable before attempting an operation.
 */
@RestController
@RequestMapping("/api/v1/system")
@Tag(
        name = "System",
        description =
                "Liveness and credential-configuration checks. Every operation here is free: none"
                        + " contacts Mailchimp.")
public class SystemController {

    private final SecretProvider secretProvider;

    public SystemController(SecretProvider secretProvider) {
        this.secretProvider = secretProvider;
    }

    @GetMapping("/health")
    @Operation(
            summary = "Check that this backend is running",
            description =
                    """
                    Returns a liveness signal for this local API.

                    WHEN TO USE: as a first step, to confirm the backend is reachable before \
                    attempting any export or import.

                    WHEN NOT TO USE: to find out whether Mailchimp credentials are configured — \
                    use GET /api/v1/system/configuration for that.

                    COST: free. No external provider is contacted.
                    """)
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "application", "mailchimp-service",
                "timestamp", Instant.now().toString());
    }

    @GetMapping("/configuration")
    @Operation(
            summary = "Check which Mailchimp credentials are registered",
            description =
                    """
                    Reports, for each credential this application needs, whether it is present in \
                    the macOS Keychain. Credential values are never returned.

                    WHEN TO USE: before a Mailchimp operation, to give the user an actionable \
                    message ("register the Mailchimp API key first") instead of letting the \
                    operation fail against the provider.

                    WHEN NOT TO USE: to validate that a credential is *correct*. This only checks \
                    that one is stored; only a real call can prove it is accepted.

                    COST: free. No external provider is contacted.
                    """)
    public SecretStatusResponse configuration() {
        List<SecretStatusResponse.SecretStatus> statuses =
                Arrays.stream(MailchimpSecretName.values())
                        .map(
                                name ->
                                        new SecretStatusResponse.SecretStatus(
                                                name.name(),
                                                name.description(),
                                                name.account(),
                                                secretProvider.isConfigured(name)))
                        .toList();

        boolean allConfigured = statuses.stream().allMatch(SecretStatusResponse.SecretStatus::configured);

        return new SecretStatusResponse(allConfigured, statuses);
    }
}
