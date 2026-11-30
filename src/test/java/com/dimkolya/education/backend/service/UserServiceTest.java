package com.dimkolya.education.backend.service;

import com.dimkolya.education.backend.dto.user.UserRegistrationRequestDto;
import com.dimkolya.education.backend.dto.user.UserRegistrationResponseDto;
import com.dimkolya.education.backend.model.Role;
import com.dimkolya.education.backend.model.User;
import com.dimkolya.education.backend.repository.RoleRepository;
import com.dimkolya.education.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {
    @Mock
    private UserRepository userRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private PasswordEncoder passwordEncoder;

    private UserService userService;

    @BeforeEach
    void setUp() {
        userService = new UserService(userRepository, roleRepository, passwordEncoder);
    }

    @Test
    void registersAvailableUserWithDefaultRoleAndEncodedPassword() {
        Role role = new Role();
        role.setName("ROLE_USER");
        when(roleRepository.findByName("ROLE_USER")).thenReturn(Optional.of(role));
        when(passwordEncoder.encode("secret123")).thenReturn("encoded");

        UserRegistrationResponseDto response = userService.registerUser(
                new UserRegistrationRequestDto("dima", "dima@example.com", "secret123")
        );

        assertThat(response.isSuccess()).isTrue();
        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        assertThat(userCaptor.getValue().getPasswordHash()).isEqualTo("encoded");
        assertThat(userCaptor.getValue().getRoles()).containsExactly(role);
    }

    @Test
    void doesNotSaveWhenUsernameOrEmailIsTaken() {
        when(userRepository.existsByUsername("dima")).thenReturn(true);
        when(userRepository.existsByEmail("dima@example.com")).thenReturn(true);

        UserRegistrationResponseDto response = userService.registerUser(
                new UserRegistrationRequestDto("dima", "dima@example.com", "secret123")
        );

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.isUsernameTaken()).isTrue();
        assertThat(response.isEmailTaken()).isTrue();
        verify(userRepository, never()).save(any());
        verify(userRepository, never()).delete(any());
    }

    @Test
    void reportsConflictWhenAConcurrentRegistrationWins() {
        when(roleRepository.findByName("ROLE_USER")).thenReturn(Optional.of(new Role()));
        when(userRepository.existsByEmail("dima@example.com")).thenReturn(false, true);
        when(userRepository.save(any(User.class))).thenThrow(new DataIntegrityViolationException("duplicate"));

        var response = userService.registerUser(new UserRegistrationRequestDto("dima", "dima@example.com", "secret123"));

        assertThat(response.isSuccess()).isFalse();
        assertThat(response.isEmailTaken()).isTrue();
        assertThat(response.isUsernameTaken()).isFalse();
    }

    @Test
    void preservesAnUnrelatedWriteFailure() {
        when(roleRepository.findByName("ROLE_USER")).thenReturn(Optional.of(new Role()));
        var failure = new DataIntegrityViolationException("invalid role");
        when(userRepository.save(any(User.class))).thenThrow(failure);

        var request = new UserRegistrationRequestDto("dima", "dima@example.com", "secret123");
        assertThatThrownBy(() -> userService.registerUser(request)).isSameAs(failure);
    }

    @Test
    void deniesProfileAccessWhenAccountHasBeenBlocked() {
        User user = new User();
        user.setBlocked(true);
        when(userRepository.findByUsername("dima")).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.getUserByUsername("dima"))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        exception -> assertThat(exception.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED));
    }
}
