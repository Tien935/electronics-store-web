package com.jvnc.order.config;

import com.jvnc.order.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;

public final class AuthUtil {

    private AuthUtil() {}

    public static Long extractUserId(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Yêu cầu đăng nhập.");
        }
        Object userIdClaim = jwt.getClaim("userId");
        if (userIdClaim instanceof Number num) {
            return num.longValue();
        }
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException ex) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Token không chứa userId hợp lệ.");
        }
    }

    public static String extractActor(Authentication authentication) {
        if (authentication == null) return "SYSTEM";
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            Object email = jwt.getClaim("email");
            if (email != null) return email.toString();
            return jwt.getSubject();
        }
        return authentication.getName();
    }

    public static boolean isStaffOrAdmin(Authentication authentication) {
        if (authentication == null) return false;
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ROLE_STAFF".equals(a.getAuthority()));
    }
}
