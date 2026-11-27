package io.github.alokjaiswal075.ridegrid.dispatch.infra;

import io.github.alokjaiswal075.ridegrid.dispatch.domain.DispatchJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DispatchJobRepository extends JpaRepository<DispatchJob, UUID> {

    /**
     * Searching jobs whose next round is due, locked for this transaction and skipping rows other transactions hold,
     * so several sweepers never take the same job (dispatch_jobs_due_idx).
     */
    @Query(value = """
            SELECT * FROM dispatch_jobs
            WHERE status = 'SEARCHING' AND (next_attempt_at IS NULL OR next_attempt_at < :now)
            ORDER BY next_attempt_at NULLS FIRST
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<DispatchJob> lockDueForRetry(Instant now, int limit);
}
