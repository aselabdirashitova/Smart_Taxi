package kg.smarttaxi.common.admin;

import java.time.Instant;

/** Common optional filters for future paginated ADMIN list endpoints. */
public record AdminPageRequest(
        String search,
        String status,
        Instant from,
        Instant to,
        Integer page,
        Integer size
) {
    public AdminPageRequest {
        page = page == null ? 0 : page;
        size = size == null ? 25 : size;

        if (page < 0) {
            throw new IllegalArgumentException("page must be zero or greater");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("from must not be after to");
        }
    }
}
