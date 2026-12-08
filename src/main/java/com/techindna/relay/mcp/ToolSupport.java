package com.techindna.relay.mcp;

import com.techindna.relay.exception.http.BadRequestException;
import com.techindna.relay.exception.http.ConflictException;
import com.techindna.relay.exception.http.ForbiddenException;
import com.techindna.relay.exception.http.InternalServerErrorException;
import com.techindna.relay.exception.http.NotFoundException;
import com.techindna.relay.exception.http.UnauthorizedException;
import com.techindna.relay.exception.http.UnprocessableContentException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

final class ToolSupport {

    static final String ACCOUNT = "UUID of the account; leave it out for the caller's own account";
    static final String OWN_ACCOUNT =
            "UUID of the caller's own account; leave it out, another account is rejected";
    static final String HOST = "Id of the host, from listHosts";
    static final String PAGE = "Page number starting at 1, default 1";
    static final String SIZE = "Items per page, 1 to 100, default 20";
    static final String OLDEST_FIRST = "asc (default, oldest first) or desc";
    static final String NEWEST_FIRST = "desc (default, newest first) or asc";

    private static final Logger log = LoggerFactory.getLogger(ToolSupport.class);

    private static final String FAILED = "Something went wrong, please try again later";
    private static final String INVALID_PARAMETER = "Invalid parameter: ";
    private static final int FIRST_PAGE = 1;
    private static final int PAGE_SIZE = 20;

    static <T> T call(Supplier<T> action) {
        try {
            return action.get();
        } catch (BadRequestException
                | ConflictException
                | ForbiddenException
                | InternalServerErrorException
                | NotFoundException
                | UnauthorizedException
                | UnprocessableContentException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Tool call failed", e);
            throw new InternalServerErrorException(FAILED);
        }
    }

    static UUID accountOf(String userId) {
        return accountOf("userId", userId);
    }

    static UUID accountOf(String field, String value) {
        return uuidOf(field, value == null || value.isBlank() ? caller().getName() : value);
    }

    static UUID uuidOf(String field, String value) {
        try {
            return UUID.fromString(Objects.requireNonNullElse(value, ""));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(INVALID_PARAMETER + field);
        }
    }

    static int pageOf(Integer page) {
        return page == null ? FIRST_PAGE : page;
    }

    static int sizeOf(Integer size) {
        return size == null ? PAGE_SIZE : size;
    }

    static Authentication caller() {
        return SecurityContextHolder.getContext().getAuthentication();
    }

    static HttpServletRequest request() {
        return ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes())
                .getRequest();
    }
}
