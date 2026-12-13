package com.techindna.relay.service.mapper;

import com.techindna.relay.controller.dto.Meta;
import com.techindna.relay.controller.dto.PageResponse;
import com.techindna.relay.controller.dto.RegisterInput;
import com.techindna.relay.entity.User;
import com.techindna.relay.entity.UserListItem;
import com.techindna.relay.repository.model.JUser;
import com.techindna.relay.validator.DataValidator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserMapper {

    private final PasswordEncoder passwordEncoder;
    private final DataValidator dataValidator;

    public JUser toPersistenceModel(RegisterInput input) {
        return JUser.builder()
                .username(dataValidator.normalizeUsername(input.username()))
                .password(passwordEncoder.encode(input.password()))
                .firstName(dataValidator.normalizeName(input.firstName()))
                .lastName(dataValidator.normalizeName(input.lastName()))
                .email(dataValidator.normalizeEmail(input.email()))
                .verified(false)
                .build();
    }

    public User toDomain(JUser user) {
        return new User(
                user.getId(),
                user.getUsername(),
                user.getFirstName(),
                user.getLastName(),
                user.getEmail(),
                user.getRole(),
                user.getStatus(),
                user.getCreatedAt(),
                user.getUpdatedAt());
    }

    public PageResponse<UserListItem> toPageResponse(Page<JUser> users, int page, int size) {
        List<UserListItem> data =
                users.getContent().stream()
                        .map(user ->
                                new UserListItem(
                                        user.getId(),
                                        user.getUsername(),
                                        user.getFirstName(),
                                        user.getLastName(),
                                        user.getRole(),
                                        user.getStatus(),
                                        user.getCreatedAt(),
                                        user.getUpdatedAt()))
                        .toList();

        return new PageResponse<>(
                data.isEmpty() ? null : data, new Meta(page, size, users.getTotalElements()));
    }
}
