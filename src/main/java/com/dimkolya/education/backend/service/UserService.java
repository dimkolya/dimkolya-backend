package com.dimkolya.education.backend.service;

import com.dimkolya.education.backend.dto.user.UserDto;
import com.dimkolya.education.backend.dto.user.UserRegistrationRequestDto;
import com.dimkolya.education.backend.dto.user.UserRegistrationResponseDto;
import com.dimkolya.education.backend.model.Role;
import com.dimkolya.education.backend.model.User;
import com.dimkolya.education.backend.repository.RoleRepository;
import com.dimkolya.education.backend.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public UserDto getUserByUsername(final String username) {
        User user = userRepository.findByUsername(username)
                .filter(User::isAccountNonLocked)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return new UserDto(
                user.getUsername(),
                user.getEmail(),
                user.isEmailVerified()
        );
    }

    private boolean checkForConflicts(UserRegistrationResponseDto response) {
        response.setUsernameTaken(userRepository.existsByUsername(response.getUsername()));
        response.setEmailTaken(userRepository.existsByEmail(response.getEmail()));
        return response.isUsernameTaken() || response.isEmailTaken();
    }

    public UserRegistrationResponseDto registerUser(UserRegistrationRequestDto requestDto) {
        UserRegistrationResponseDto responseDto = new UserRegistrationResponseDto();
        responseDto.setUsername(requestDto.username());
        responseDto.setEmail(requestDto.email());

        if (checkForConflicts(responseDto)) {
            return responseDto;
        }

        Role userRole = roleRepository.findByName("ROLE_USER").orElseThrow(
                () -> new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Default role not found")
        );
        User user = new User();
        user.setUsername(requestDto.username());
        user.setEmail(requestDto.email());
        user.setPasswordHash(passwordEncoder.encode(requestDto.password()));
        user.setRoles(Set.of(userRole));

        try {
            // The repository transaction commits both the account and its role before returning.
            userRepository.save(user);
            responseDto.setSuccess(true);
        } catch (DataIntegrityViolationException exception) {
            // A concurrent registration may have committed after the first availability check.
            if (!checkForConflicts(responseDto)) {
                throw exception;
            }
        }

        return responseDto;
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        return userRepository.findByUsername(username).orElseThrow(() ->
                new UsernameNotFoundException("User not found"));
    }
}
