package com.cead.platform.api;

import com.cead.platform.api.dto.LoginRequest;
import com.cead.platform.api.dto.LogoutRequest;
import com.cead.platform.api.dto.RefreshRequest;
import com.cead.platform.api.dto.RegisterRequest;
import com.cead.platform.api.dto.TokenResponse;
import com.cead.platform.api.dto.UserResponse;
import com.cead.platform.application.auth.LoginCommand;
import com.cead.platform.application.auth.LoginUseCase;
import com.cead.platform.application.auth.LogoutCommand;
import com.cead.platform.application.auth.LogoutUseCase;
import com.cead.platform.application.auth.RefreshCommand;
import com.cead.platform.application.auth.RefreshUseCase;
import com.cead.platform.application.auth.RegisterUserCommand;
import com.cead.platform.application.auth.RegisterUserUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/v1/auth/*}. All four routes are public at the API Gateway boundary (D2, final) -
 * none of them sit behind the Lambda Authorizer, since refresh/logout must work even when the
 * caller's access JWT has already expired. "Public" means no access JWT is required here, not
 * that these operations are unauthenticated: refresh and logout each validate the presented
 * refresh token against server-side state themselves.
 */
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final RegisterUserUseCase registerUserUseCase;
    private final LoginUseCase loginUseCase;
    private final RefreshUseCase refreshUseCase;
    private final LogoutUseCase logoutUseCase;

    public AuthController(
            RegisterUserUseCase registerUserUseCase,
            LoginUseCase loginUseCase,
            RefreshUseCase refreshUseCase,
            LogoutUseCase logoutUseCase) {
        this.registerUserUseCase = registerUserUseCase;
        this.loginUseCase = loginUseCase;
        this.refreshUseCase = refreshUseCase;
        this.logoutUseCase = logoutUseCase;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@RequestBody @Valid RegisterRequest request) {
        var user =
                registerUserUseCase.execute(
                        new RegisterUserCommand(request.email(), request.password(), request.displayName()));
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

    @PostMapping("/login")
    public TokenResponse login(@RequestBody @Valid LoginRequest request) {
        var pair = loginUseCase.execute(new LoginCommand(request.email(), request.password()));
        return TokenResponse.from(pair);
    }

    @PostMapping("/refresh")
    public TokenResponse refresh(@RequestBody @Valid RefreshRequest request) {
        var pair = refreshUseCase.execute(new RefreshCommand(request.refreshToken()));
        return TokenResponse.from(pair);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@RequestBody @Valid LogoutRequest request) {
        logoutUseCase.execute(new LogoutCommand(request.refreshToken()));
        return ResponseEntity.noContent().build();
    }
}
