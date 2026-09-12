package com.cead.platform.api.dto;

import com.cead.platform.domain.user.User;

public record UserResponse(String userId, String email, String displayName) {

    public static UserResponse from(User user) {
        return new UserResponse(user.id().value(), user.email(), user.displayName());
    }
}
