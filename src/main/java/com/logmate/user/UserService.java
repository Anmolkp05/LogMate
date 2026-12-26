package com.logmate.user;

import com.logmate.common.ConflictException;
import com.logmate.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final UserRepository users;

    public UserService(UserRepository users) {
        this.users = users;
    }

    @Transactional
    public User create(UserDtos.CreateUserRequest req) {
        if (users.existsByUsername(req.username())) {
            throw new ConflictException("Username '" + req.username() + "' is already taken");
        }
        return users.save(new User(req.username(), req.name(), req.headline()));
    }

    @Transactional(readOnly = true)
    public User getById(Long id) {
        return users.findById(id)
                .orElseThrow(() -> new NotFoundException("User not found"));
    }

    @Transactional(readOnly = true)
    public User getByUsername(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new NotFoundException("User '" + username + "' not found"));
    }
}
