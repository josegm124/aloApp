package com.cead.platform.infrastructure.aws;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.secret.SecretNotFoundException;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretResponse;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretResponse;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueResponse;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;

/**
 * Hand-written fake {@link SecretsManagerClient} (an SDK v2 client interface, whose unimplemented
 * operations already throw {@code UnsupportedOperationException} by default) instead of a mocking
 * framework, matching this repo's existing test-double convention.
 */
class SecretsManagerSecretStoreTest {

    private static class FakeSecretsManagerClient implements SecretsManagerClient {
        private final Map<String, String> secrets = new HashMap<>();

        @Override
        public String serviceName() {
            return "secretsmanager";
        }

        @Override
        public void close() {}

        @Override
        public PutSecretValueResponse putSecretValue(PutSecretValueRequest request) {
            if (!secrets.containsKey(request.secretId())) {
                throw ResourceNotFoundException.builder().message("not found").build();
            }
            secrets.put(request.secretId(), request.secretString());
            return PutSecretValueResponse.builder().name(request.secretId()).build();
        }

        @Override
        public CreateSecretResponse createSecret(CreateSecretRequest request) {
            secrets.put(request.name(), request.secretString());
            return CreateSecretResponse.builder().name(request.name()).build();
        }

        @Override
        public GetSecretValueResponse getSecretValue(GetSecretValueRequest request) {
            String value = secrets.get(request.secretId());
            if (value == null) {
                throw ResourceNotFoundException.builder().message("not found").build();
            }
            return GetSecretValueResponse.builder().secretString(value).build();
        }

        @Override
        public DeleteSecretResponse deleteSecret(DeleteSecretRequest request) {
            secrets.remove(request.secretId());
            return DeleteSecretResponse.builder().name(request.secretId()).build();
        }
    }

    private final FakeSecretsManagerClient fakeClient = new FakeSecretsManagerClient();
    private final SecretsManagerSecretStore store = new SecretsManagerSecretStore(fakeClient);

    @Test
    void storingANewSecretCreatesIt() {
        store.store("aloapp/users/u1/mailchimp", "api-key-value");

        assertThat(store.retrieve("aloapp/users/u1/mailchimp")).isEqualTo("api-key-value");
    }

    @Test
    void storingOverAnExistingSecretUpdatesIt() {
        store.store("aloapp/users/u1/mailchimp", "first-value");
        store.store("aloapp/users/u1/mailchimp", "second-value");

        assertThat(store.retrieve("aloapp/users/u1/mailchimp")).isEqualTo("second-value");
    }

    @Test
    void retrievingAnUnknownReferenceThrows() {
        assertThatThrownBy(() -> store.retrieve("no-such-ref")).isInstanceOf(SecretNotFoundException.class);
    }

    @Test
    void deletingRemovesTheSecret() {
        store.store("aloapp/users/u1/mailchimp", "api-key-value");

        store.delete("aloapp/users/u1/mailchimp");

        assertThatThrownBy(() -> store.retrieve("aloapp/users/u1/mailchimp"))
                .isInstanceOf(SecretNotFoundException.class);
    }
}
