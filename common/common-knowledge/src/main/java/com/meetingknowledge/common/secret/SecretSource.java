package com.meetingknowledge.common.secret;

import java.util.Optional;

/**
 * Outbound port for reading credentials, so config code never depends on where a secret
 * physically lives (Fase D, Tarea 12 del plan de desacoplamiento: docs/../.claude/EPCC_PLAN_decoupling.md).
 * {@link EnvSecretSource} is the only implementation today, matching current behavior exactly
 * (plain .env-backed environment variables, e.g. OPENSEARCH_PASSWORD, LLM_API_KEY).
 *
 * <p>Extension point for a future AWS-backed implementation (e.g.
 * {@code com.meetingknowledge.common.secret.AwsSecretsManagerSecretSource}, not written here -
 * deliberately out of scope, see the plan's Fase D scope note). It would need: the
 * {@code software.amazon.awssdk:secretsmanager} dependency, a lookup by secret name/ARN via
 * {@code GetSecretValueRequest}, mapping {@code ResourceNotFoundException} to
 * {@code Optional.empty()}, and (for Lambda specifically) either the AWS Secrets Manager Lambda
 * extension's local HTTP cache or an in-process TTL cache to avoid one API call per invocation.
 *
 * <p><b>Not yet wired</b> into OpenSearchKnnRepository's or AnthropicLlmClient's existing
 * {@code @Value(...)} secret reads - intentionally: this task only adds the extension point
 * without touching that working config wiring.
 */
public interface SecretSource {

    /** Returns the value for {@code name} (e.g. an env var name), or empty if not set. */
    Optional<String> get(String name);
}
