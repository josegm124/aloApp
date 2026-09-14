package com.cead.platform.application.setup;

import com.cead.platform.domain.user.UserId;

/** Never carries the submitted credential value - only what's safe to log/display (Stage 4 B8: "credential never returned"). */
public record IntegrationSetupCompleted(UserId userId, String provider) {}
