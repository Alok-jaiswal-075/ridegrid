package io.github.alokjaiswal075.ridegrid.trip.api;

import io.github.alokjaiswal075.ridegrid.trip.app.TripQueries;
import io.github.alokjaiswal075.ridegrid.trip.domain.TripStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/trips")
@PreAuthorize("hasRole('ADMIN')")
public class AdminTripController {

    private final TripQueries queries;

    public AdminTripController(TripQueries queries) {
        this.queries = queries;
    }

    /** Trips in one status (?status=COMPLETED), or every active trip without it. Newest first. */
    @GetMapping
    public PageResponse<TripResponse> trips(@RequestParam(required = false) TripStatus status,
                                            @RequestParam(defaultValue = "0") @Min(0) int page,
                                            @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(queries.byStatus(status, page, size), TripResponse::from);
    }
}
