package com.techindna.relay.mcp;

import com.techindna.relay.exception.http.BadRequestException;
import com.techindna.relay.validator.DataValidator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaginationDefaults {

    private final int page;
    private final int size;

    public PaginationDefaults(
            DataValidator dataValidator,
            @Value("${app.pagination.default-page}") int page,
            @Value("${app.pagination.default-size}") int size) {
        try {
            dataValidator.validatePagination(page, size);
        } catch (BadRequestException e) {
            throw new IllegalStateException(
                    "app.pagination.default-page and app.pagination.default-size must be valid", e);
        }
        this.page = page;
        this.size = size;
    }

    public int pageOf(Integer value) {
        return value == null ? page : value;
    }

    public int sizeOf(Integer value) {
        return value == null ? size : value;
    }
}
