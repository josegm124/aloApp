package com.cead.platform.infrastructure.aws;

import com.cead.platform.domain.secret.SecretNotFoundException;
import com.cead.platform.domain.secret.SecretStore;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.secretsmanager.SecretsManagerClient;
import software.amazon.awssdk.services.secretsmanager.model.CreateSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.DeleteSecretRequest;
import software.amazon.awssdk.services.secretsmanager.model.GetSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.PutSecretValueRequest;
import software.amazon.awssdk.services.secretsmanager.model.ResourceNotFoundException;

/**
 * Production {@link SecretStore}. Uses the AWS-managed KMS key for Secrets Manager (confirmed: no
 * customer-managed CMK for V1) - this class never sets a KmsKeyId, so Secrets Manager applies its
 * own default (aws/secretsmanager). A CMK can be introduced later purely as configuration (adding
 * a KmsKeyId to the create/put calls) without changing this class's shape or the SecretStore port.
 */
@Component
public class SecretsManagerSecretStore implements SecretStore {

    private final SecretsManagerClient client;

    public SecretsManagerSecretStore(SecretsManagerClient client) {
        this.client = client;
    }

    @Override
    public void store(String secretRef, String value) {
        try {
            client.putSecretValue(PutSecretValueRequest.builder().secretId(secretRef).secretString(value).build());
        } catch (ResourceNotFoundException e) {
            client.createSecret(CreateSecretRequest.builder().name(secretRef).secretString(value).build());
        }
    }

    @Override
    public String retrieve(String secretRef) {
        try {
            return client.getSecretValue(GetSecretValueRequest.builder().secretId(secretRef).build())
                    .secretString();
        } catch (ResourceNotFoundException e) {
            throw new SecretNotFoundException(secretRef);
        }
    }

    @Override
    public void delete(String secretRef) {
        client.deleteSecret(
                DeleteSecretRequest.builder().secretId(secretRef).forceDeleteWithoutRecovery(true).build());
    }
}
