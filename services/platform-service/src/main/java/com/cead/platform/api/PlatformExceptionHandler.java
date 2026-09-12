package com.cead.platform.api;

import com.cead.platform.api.dto.PlatformErrorResponse;
import com.cead.platform.domain.token.InvalidAccessTokenException;
import com.cead.platform.domain.token.InvalidRefreshTokenException;
import com.cead.platform.domain.user.DuplicateEmailException;
import com.cead.platform.domain.user.InvalidCredentialsException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class PlatformExceptionHandler {

    @ExceptionHandler(DuplicateEmailException.class)
    public ResponseEntity<PlatformErrorResponse> handleDuplicateEmail(DuplicateEmailException e) {
        return status(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", e.getMessage());
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<PlatformErrorResponse> handleInvalidCredentials(InvalidCredentialsException e) {
        return status(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", e.getMessage());
    }

    @ExceptionHandler(InvalidAccessTokenException.class)
    public ResponseEntity<PlatformErrorResponse> handleInvalidAccessToken(InvalidAccessTokenException e) {
        return status(HttpStatus.UNAUTHORIZED, "INVALID_ACCESS_TOKEN_" + e.reason(), e.getMessage());
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<PlatformErrorResponse> handleInvalidRefreshToken(InvalidRefreshTokenException e) {
        return status(HttpStatus.UNAUTHORIZED, "INVALID_REFRESH_TOKEN_" + e.reason(), e.getMessage());
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<PlatformErrorResponse> handleValidation(MethodArgumentNotValidException e) {
        return status(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Request body failed validation.");
    }

    private ResponseEntity<PlatformErrorResponse> status(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new PlatformErrorResponse(code, message));
    }
}
