package com.dimkolya.education.backend.controller;

import com.dimkolya.education.backend.dto.AccountPassword;
import com.dimkolya.education.backend.dto.error.ApiErrorDto;
import com.dimkolya.education.backend.service.AccountMailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/1/account")
@RequiredArgsConstructor
public class AccountController {
    private static final String TOKEN_FORMAT = "[A-Za-z0-9_-]{43}";
    private final AccountMailService mail;

    record Capabilities(boolean mailEnabled) {}
    record Verification(@NotBlank @Pattern(regexp = TOKEN_FORMAT) String token) {}
    record ForgotPassword(@NotBlank @Email @Size(max = 254) String email) {}
    record ResetPassword(@NotBlank @Pattern(regexp = TOKEN_FORMAT) String token, @AccountPassword String password) {}

    @GetMapping("/capabilities")
    public Capabilities capabilities() {
        return new Capabilities(mail.enabled());
    }

    @PostMapping("/email/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void resend(Authentication authentication) {
        mail.requestVerification(authentication.getName());
    }

    @PostMapping("/email/verify")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void verify(@Valid @RequestBody Verification request) {
        mail.verify(request.token());
    }

    @PostMapping("/password/forgot")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void forgot(@Valid @RequestBody ForgotPassword request) {
        mail.requestPasswordReset(request.email());
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody ResetPassword request) {
        mail.reset(request.token(), request.password());
    }

    @ExceptionHandler(AccountMailService.InvalidLinkException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiErrorDto invalidLink() {
        return new ApiErrorDto(Instant.now(), 400, "Invalid or expired link", Map.of());
    }
}
