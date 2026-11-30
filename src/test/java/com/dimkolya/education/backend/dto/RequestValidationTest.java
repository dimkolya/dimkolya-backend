package com.dimkolya.education.backend.dto;

import com.dimkolya.education.backend.dto.jwt.JwtRequestDto;
import com.dimkolya.education.backend.dto.user.UserRegistrationRequestDto;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestValidationTest {
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void rejectsBlankLoginCredentials() {
        assertThat(validator.validate(new JwtRequestDto("", "")))
                .extracting(violation -> violation.getPropertyPath().toString())
                .containsExactlyInAnyOrder("username", "password");
    }

    @Test
    void rejectsInvalidRegistrationFields() {
        var request = new UserRegistrationRequestDto("a!", "not-an-email", "short!");

        assertThat(validator.validate(request))
                .extracting(violation -> violation.getPropertyPath().toString())
                .contains("username", "email", "password");
    }

    @Test
    void acceptsExactly72PasswordBytesAndRejectsLongerMultibytePasswords() {
        String password = "a1" + "я".repeat(35);
        assertThat(validator.validate(new UserRegistrationRequestDto("dima", "dima@example.com", password))).isEmpty();
        assertThat(validator.validate(new UserRegistrationRequestDto("dima", "dima@example.com", password + "1")))
                .extracting(violation -> violation.getPropertyPath().toString()).containsExactly("password");
        assertThat(validator.validate(new JwtRequestDto("dima", password + "1")))
                .extracting(violation -> violation.getPropertyPath().toString()).containsExactly("password");
    }

    @Test
    void rejectsEmailLongerThanItsDatabaseColumn() {
        String label = "a".repeat(63);
        String email = label + "@" + label + "." + label + "." + label + ".ru";
        assertThat(validator.validate(new UserRegistrationRequestDto("dima", email, "secret123")))
                .extracting(violation -> violation.getPropertyPath().toString()).contains("email");
    }
}
