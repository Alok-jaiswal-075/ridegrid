package io.github.alokjaiswal075.ridegrid.dispatch.domain;

/**
 * Where the search for a trip's driver stands.
 *
 * <pre>
 * SEARCHING --offer made--> OFFERING --accepted--> ASSIGNED
 *     ^                         |
 *     +--- declined / expired --+
 * SEARCHING --limits reached--> FAILED
 * SEARCHING or OFFERING --trip cancelled--> CANCELLED
 * </pre>
 */
public enum JobStatus {
    SEARCHING,
    OFFERING,
    ASSIGNED,
    FAILED,
    CANCELLED;

    public boolean isTerminal() {
        return this == ASSIGNED || this == FAILED || this == CANCELLED;
    }
}
