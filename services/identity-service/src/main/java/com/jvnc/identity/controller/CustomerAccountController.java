package com.jvnc.identity.controller;

import com.jvnc.identity.dao.UserDao;
import com.jvnc.identity.model.User;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/account")
public class CustomerAccountController {

    private final UserDao userDao;

    public CustomerAccountController(UserDao userDao) {
        this.userDao = userDao;
    }

    @GetMapping("/me")
    public ProfileResponse getMyProfile(@AuthenticationPrincipal Jwt jwt) {
        long userId = Long.parseLong(jwt.getSubject());

        User user = userDao.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản"
                ));

        return new ProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getPhone(),
                user.getEmail(),
                user.getCreatedAt()
        );
    }

    public record ProfileResponse(
            Long id,
            String fullName,
            String phone,
            String email,
            LocalDateTime createdAt
    ) {}
    @PatchMapping("/me")
    public ProfileResponse updateMyProfile(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UpdateMyProfileRequest request
    ) {
        long userId = Long.parseLong(jwt.getSubject());

        userDao.updateProfile(
                userId,
                request.fullName().trim(),
                request.phone() == null || request.phone().isBlank()
                        ? null
                        : request.phone().trim()
        );

        User user = userDao.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Không tìm thấy tài khoản"
                ));

        return new ProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getPhone(),
                user.getEmail(),
                user.getCreatedAt()
        );
    }

    public record UpdateMyProfileRequest(
            @NotBlank(message = "Vui lòng nhập họ tên")
            @Size(max = 150)
            String fullName,

            @Pattern(
                    regexp = "^(?:0[35789][0-9]{8}|\\+84[35789][0-9]{8})$",
                    message = "Số điện thoại không đúng định dạng"
            )
            String phone
    ) {}
}