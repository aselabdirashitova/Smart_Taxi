package kg.smarttaxi.common.admin;

import java.util.List;

/** Stable page envelope for future ADMIN list responses. */
public record AdminPageResponse<T>(
        List<T> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
    public AdminPageResponse {
        items = List.copyOf(items);
        if (page < 0 || size < 1 || totalElements < 0 || totalPages < 0) {
            throw new IllegalArgumentException("Invalid page metadata");
        }
    }
}
