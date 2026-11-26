package io.github.alokjaiswal075.ridegrid.trip.api;

import org.springframework.data.domain.Page;

import java.util.List;
import java.util.function.Function;

/** RideGrid's page shape: {@code {items, page, size, totalItems}}. */
public record PageResponse<T>(List<T> items, int page, int size, long totalItems) {

    static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> map) {
        return new PageResponse<>(page.getContent().stream().map(map).toList(), page.getNumber(), page.getSize(),
                page.getTotalElements());
    }
}
