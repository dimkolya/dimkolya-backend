package com.dimkolya.education.backend.repository;

import com.dimkolya.education.backend.model.User;
import org.springframework.data.repository.CrudRepository;

import java.util.Optional;

public interface UserRepository extends CrudRepository<User, Long> {
    Optional<User> findByUsername(String username);
    boolean existsByUsername(String username);
    boolean existsByUsernameAndSessionVersionAndBlockedFalse(String username, long sessionVersion);
    boolean existsByEmail(String email);
}
