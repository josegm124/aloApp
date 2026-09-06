package com.meetingknowledge.common.secret;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EnvSecretSourceTest {

    private final EnvSecretSource secretSource = new EnvSecretSource();

    @Test
    void returnsValueForAVariableKnownToBeSetInAnyEnvironment() {
        assertThat(secretSource.get("PATH")).isPresent();
    }

    @Test
    void returnsEmptyForAnUnsetVariable() {
        assertThat(secretSource.get("MKA_DEFINITELY_NOT_SET_" + System.nanoTime())).isEmpty();
    }
}
