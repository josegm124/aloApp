package com.cead.platform.application.entitlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cead.platform.domain.entitlement.Entitlement;
import com.cead.platform.domain.entitlement.EntitlementDeniedException;
import com.cead.platform.domain.entitlement.EntitlementStatus;
import com.cead.platform.domain.user.UserId;
import com.cead.platform.support.InMemoryEntitlementRepository;
import org.junit.jupiter.api.Test;

class EntitlementCheckerTest {

    private final InMemoryEntitlementRepository repository = new InMemoryEntitlementRepository();
    private final EntitlementChecker checker = new EntitlementChecker(repository);

    @Test
    void activeEntitlementIsAllowed() {
        UserId userId = UserId.generate();
        repository.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.ACTIVE));

        assertThat(checker.hasAccess(userId, "MAILCHIMP")).isTrue();
    }

    @Test
    void missingEntitlementIsDenied_failClosed() {
        UserId userId = UserId.generate();

        assertThat(checker.hasAccess(userId, "MAILCHIMP")).isFalse();
        assertThatThrownBy(() -> checker.requireAccess(userId, "MAILCHIMP"))
                .isInstanceOf(EntitlementDeniedException.class);
    }

    @Test
    void inactiveEntitlementIsDenied() {
        UserId userId = UserId.generate();
        repository.save(new Entitlement(userId, "MAILCHIMP", EntitlementStatus.INACTIVE));

        assertThat(checker.hasAccess(userId, "MAILCHIMP")).isFalse();
    }

    @Test
    void anotherUsersEntitlementDoesNotGrantAccess() {
        UserId owner = UserId.generate();
        UserId intruder = UserId.generate();
        repository.save(new Entitlement(owner, "MAILCHIMP", EntitlementStatus.ACTIVE));

        assertThat(checker.hasAccess(intruder, "MAILCHIMP")).isFalse();
    }
}
