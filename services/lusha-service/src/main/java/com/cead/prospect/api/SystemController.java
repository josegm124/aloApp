package com.cead.prospect.api;

import com.cead.prospect.api.dto.common.SecretStatusResponse;
import com.cead.prospect.application.port.LushaSecretName;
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
 * Lusha is usable before attempting an operation that costs credits.
 */
@RestController
@RequestMapping("/api/v1/system")
@Tag(
        name = "System",
        description =
                "Liveness and credential-configuration checks. Every operation here is free: none"
                        + " contacts Lusha and none consumes credits.")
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
                    attempting any search.

                    WHEN NOT TO USE: to find out whether the Lusha credential is configured — use \
                    GET /api/v1/system/configuration for that.

                    COST: free. No external provider is contacted.
                    """)
    public Map<String, Object> health() {
        return Map.of(
                "status", "UP",
                "application", "lusha-service",
                "timestamp", Instant.now().toString());
    }

    @GetMapping("/configuration")
    @Operation(
            summary = "Check whether the Lusha credential is registered",
            description =
                    """
                    Reports whether the Lusha API key is present in the macOS Keychain. The value \
                    is never returned.

                    WHEN TO USE: before a Lusha operation, to give the user an actionable message \
                    ("register the Lusha API key first") instead of letting the operation fail \
                    against the provider.

                    WHEN NOT TO USE: to validate that the credential is *correct*. This only checks \
                    that one is stored; only a real call can prove it is accepted.

                    COST: free. No external provider is contacted.
                    """)
    public SecretStatusResponse configuration() {
        List<SecretStatusResponse.SecretStatus> statuses =
                Arrays.stream(LushaSecretName.values())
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
