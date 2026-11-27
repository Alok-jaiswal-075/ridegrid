package io.github.alokjaiswal075.ridegrid.dispatch;

import io.github.alokjaiswal075.ridegrid.contracts.GeoPoint;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverClient;
import io.github.alokjaiswal075.ridegrid.dispatch.app.DriverServiceException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * driver-service in memory, with the same rules as its Lua scripts: only an AVAILABLE driver can be held, release
 * and confirm only act on the hold of the given offer. Synchronized, so concurrent rounds see it the way they'd see
 * atomic scripts.
 */
public class FakeDriverClient implements DriverClient {

    enum State { AVAILABLE, HELD, ON_TRIP }

    static final class Driver {
        final UUID id;
        final GeoPoint position;
        State state = State.AVAILABLE;
        UUID offerId;
        UUID tripId;
        Duration lastHoldTtl;

        Driver(UUID id, GeoPoint position) {
            this.id = id;
            this.position = position;
        }
    }

    private final Map<UUID, Driver> drivers = new ConcurrentHashMap<>();
    private volatile boolean down;
    private volatile double lastRadiusKm;
    private volatile long confirmDelayMillis;

    public synchronized void reset() {
        drivers.clear();
        down = false;
        lastRadiusKm = 0;
        confirmDelayMillis = 0;
    }

    /** An available driver this many km due north of a point. */
    public synchronized UUID addDriverNorthOf(GeoPoint point, double km) {
        UUID id = UUID.randomUUID();
        drivers.put(id, new Driver(id, new GeoPoint(point.lat() + km * 0.009, point.lng())));
        return id;
    }

    /** Makes confirm slow, to widen the window in which an accept holds the offer's row lock. */
    public void setConfirmDelayMillis(long millis) {
        this.confirmDelayMillis = millis;
    }

    public void setDown(boolean down) {
        this.down = down;
    }

    public synchronized State state(UUID driverId) {
        return drivers.get(driverId).state;
    }

    public synchronized UUID heldFor(UUID driverId) {
        return drivers.get(driverId).offerId;
    }

    public synchronized Duration lastHoldTtl(UUID driverId) {
        return drivers.get(driverId).lastHoldTtl;
    }

    public synchronized void takeElsewhere(UUID driverId) {
        Driver driver = drivers.get(driverId);
        driver.state = State.HELD;
        driver.offerId = UUID.randomUUID();
    }

    /** The hold disappears behind dispatch's back, as when the driver goes offline or the hold sweep frees them. */
    public synchronized void loseHold(UUID driverId) {
        Driver driver = drivers.get(driverId);
        driver.state = State.AVAILABLE;
        driver.offerId = null;
        driver.tripId = null;
    }

    public double lastRadiusKm() {
        return lastRadiusKm;
    }

    @Override
    public synchronized List<Candidate> nearby(GeoPoint pickup, double radiusKm, int limit) {
        failIfDown();
        lastRadiusKm = radiusKm;
        List<Candidate> found = new ArrayList<>();
        for (Driver driver : drivers.values()) {
            int meters = (int) Math.round(distanceKm(pickup, driver.position) * 1000);
            if (driver.state == State.AVAILABLE && meters <= radiusKm * 1000) {
                found.add(new Candidate(driver.id, driver.position, meters));
            }
        }
        return found.stream().sorted(Comparator.comparingInt(Candidate::distanceMeters)).limit(limit).toList();
    }

    @Override
    public synchronized HoldOutcome hold(UUID driverId, UUID offerId, UUID tripId, Duration ttl) {
        failIfDown();
        Driver driver = drivers.get(driverId);
        if (driver == null) {
            return HoldOutcome.OFFLINE;
        }
        if (driver.state != State.AVAILABLE) {
            return HoldOutcome.NOT_AVAILABLE;
        }
        driver.state = State.HELD;
        driver.offerId = offerId;
        driver.tripId = tripId;
        driver.lastHoldTtl = ttl;
        return HoldOutcome.HELD;
    }

    @Override
    public synchronized void release(UUID driverId, UUID offerId) {
        failIfDown();
        Driver driver = drivers.get(driverId);
        if (driver != null && driver.state == State.HELD && offerId.equals(driver.offerId)) {
            driver.state = State.AVAILABLE;
            driver.offerId = null;
            driver.tripId = null;
        }
    }

    @Override
    public boolean confirm(UUID driverId, UUID offerId, UUID tripId) {
        failIfDown();
        if (confirmDelayMillis > 0) {
            try {
                Thread.sleep(confirmDelayMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        return confirmNow(driverId, offerId, tripId);
    }

    private synchronized boolean confirmNow(UUID driverId, UUID offerId, UUID tripId) {
        Driver driver = drivers.get(driverId);
        if (driver == null || driver.state != State.HELD || !offerId.equals(driver.offerId)
                || !tripId.equals(driver.tripId)) {
            return false;
        }
        driver.state = State.ON_TRIP;
        return true;
    }

    @Override
    public DriverDetails details(UUID driverId) {
        failIfDown();
        return new DriverDetails(driverId, "Ravi", "White Maruti Dzire · KA01AB1234");
    }

    private void failIfDown() {
        if (down) {
            throw new DriverServiceException("driver-service is down (fake)");
        }
    }

    private static double distanceKm(GeoPoint a, GeoPoint b) {
        double dLat = Math.toRadians(b.lat() - a.lat());
        double dLng = Math.toRadians(b.lng() - a.lng());
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(a.lat()))
                * Math.cos(Math.toRadians(b.lat())) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
        return 2 * 6371.0088 * Math.asin(Math.sqrt(h));
    }
}
