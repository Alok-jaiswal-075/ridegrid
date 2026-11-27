package io.github.alokjaiswal075.ridegrid.dispatch.app;

/** driver-service didn't answer in time, or answered with an error it shouldn't have. */
public class DriverServiceException extends RuntimeException {

    public DriverServiceException(String message, Throwable cause) {
        super(message, cause);
    }

    public DriverServiceException(String message) {
        super(message);
    }
}
