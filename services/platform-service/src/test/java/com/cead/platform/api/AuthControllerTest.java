package com.cead.platform.api;

import static org.hamcrest.Matchers.is;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.LogoutUseCase;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.RegisterUserUseCase;
import com.cead.platform.application.auth.TokenPair;
import com.cead.platform.domain.token.InvalidRefreshTokenException;
import com.cead.platform.domain.token.InvalidRefreshTokenException.Reason;
import com.cead.platform.domain.user.InvalidCredentialsException;
import com.cead.platform.domain.user.User;
import com.cead.platform.domain.user.UserId;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(AuthController.class)
class AuthControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private RegisterUserUseCase registerUserUseCase;
    @MockBean private LoginUseCase loginUseCase;
    @MockBean private RefreshUseCase refreshUseCase;
    @MockBean private LogoutUseCase logoutUseCase;

    @Test
    void registerReturns201WithTheNewUser() throws Exception {
        given(registerUserUseCase.execute(any()))
                .willReturn(
                        new User(UserId.generate(), "new@example.com", "hashed", "New User", Instant.now()));

        mockMvc.perform(
                        post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.RegisterRequest(
                                                        "new@example.com", "a-long-password", "New User"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email", is("new@example.com")));
    }

    @Test
    void loginReturns200WithATokenPair() throws Exception {
        given(loginUseCase.execute(any()))
                .willReturn(
                        new TokenPair("access-jwt", Instant.now(), "refresh-token", Instant.now()));

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.LoginRequest(
                                                        "user@example.com", "correct-password"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken", is("access-jwt")))
                .andExpect(jsonPath("$.refreshToken", is("refresh-token")));
    }

    @Test
    void loginWithWrongCredentialsReturns401() throws Exception {
        willThrow(new InvalidCredentialsException("Invalid email or password."))
                .given(loginUseCase)
                .execute(any());

        mockMvc.perform(
                        post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.LoginRequest(
                                                        "user@example.com", "wrong-password"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code", is("INVALID_CREDENTIALS")));
    }

    @Test
    void refreshWithAReusedTokenReturns401() throws Exception {
        willThrow(new InvalidRefreshTokenException(Reason.REUSE_DETECTED, "Refresh token was already used."))
                .given(refreshUseCase)
                .execute(any());

        mockMvc.perform(
                        post("/api/v1/auth/refresh")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.RefreshRequest("some-old-token"))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code", is("INVALID_REFRESH_TOKEN_REUSE_DETECTED")));
    }

    @Test
    void logoutReturns204() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/logout")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.LogoutRequest("some-token"))))
                .andExpect(status().isNoContent());
    }

    @Test
    void registerWithBlankEmailReturns400() throws Exception {
        mockMvc.perform(
                        post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        objectMapper.writeValueAsString(
                                                new com.cead.platform.api.dto.RegisterRequest(
                                                        "", "a-long-password", "Name"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code", is("VALIDATION_ERROR")));
    }
}
