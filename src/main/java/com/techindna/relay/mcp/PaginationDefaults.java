package com.techindna.relay.mcp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class PaginationDefaults {

    private final int page;
    private final int size;

    public PaginationDefaults(
            @Value("${app.pagination.default-page}") int page,
            @Value("${app.pagination.default-size}") int size) {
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
