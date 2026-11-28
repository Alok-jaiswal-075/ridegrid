package io.github.alokjaiswal075.ridegrid.simulator;

/** Something the run can't carry on without, such as the gateway not answering or a user who can't sign in. */
public class SimulationException extends RuntimeException {

    public SimulationException(String message) {
        super(message);
    }
}
