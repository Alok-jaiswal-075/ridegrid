package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.Accounts.User;
import io.github.alokjaiswal075.ridegrid.simulator.City.Point;
import io.github.alokjaiswal075.ridegrid.simulator.EventStream.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * One simulated driver, on its own virtual thread, behaving like the driver app: it saves a car, goes online, and
 * sends its location every 3 seconds while it drives around. An offer is answered after 1-4 seconds, accepted at the
 * accept rate and otherwise declined. After accepting, it drives to the pickup, arrives, starts the trip at the next
 * ping, drives to the dropoff and completes.
 *
 * <p>Live updates arrive on another thread and go into an inbox that the driver's loop reads between pings, so all
 * of the driver's state stays on one thread and needs no locks.
 */
public final class SimDriver implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(SimDriver.class);

    static final Duration PING_INTERVAL = Duration.ofSeconds(3);
    /** 30 km/h */
    static final double METERS_PER_SECOND = 30_000.0 / 3600;
    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(10);
    private static final List<List<String>> CARS = List.of(
            List.of("Maruti", "Dzire"), List.of("Hyundai", "Aura"), List.of("Honda", "Amaze"),
            List.of("Tata", "Tigor"), List.of("Toyota", "Etios"));
    private static final List<String> COLOURS = List.of("White", "Silver", "Grey", "Blue", "Red");

    private enum Phase { ROAMING, TO_PICKUP, AT_PICKUP, TO_DROPOFF }

    /** An offer the driver will answer at {@code answerAt} (a {@link System#nanoTime()} value). */
    private record PendingOffer(String offerId, String tripId, Point pickup, Point dropoff, long answerAt) {
    }

    private final User user;
    private final Gateway gateway;
    private final JsonMapper json;
    private final SimulationSettings settings;
    private final DriverStats stats;
    private final CountDownLatch online;
    private final BlockingQueue<Event> inbox = new LinkedBlockingQueue<>();
    private volatile boolean running = true;

    private Point position;
    private Point waypoint;
    private Phase phase = Phase.ROAMING;
    private String tripId;
    private Point pickup;
    private Point dropoff;
    private PendingOffer pending;

    /** @param online counted down once this driver is online, so the run can wait for the whole fleet */
    public SimDriver(User user, Gateway gateway, JsonMapper json, SimulationSettings settings, DriverStats stats,
                     CountDownLatch online) {
        this.user = user;
        this.gateway = gateway;
        this.json = json;
        this.settings = settings;
        this.stats = stats;
        this.online = online;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        this.position = City.randomPoint(random);
        this.waypoint = City.randomPoint(random);
    }

    /** Asks the driver to finish: it goes offline within one ping interval. */
    public void stop() {
        running = false;
    }

    @Override
    public void run() {
        try (EventStream events = EventStream.open(gateway, user.email(), user.token(), json, inbox::add)) {
            saveCar();
            // Listen before going online, so the first offer can't be missed
            events.awaitConnected(STREAM_TIMEOUT);
            goOnline();
            online.countDown();
            drive();
            // Best effort: a driver still on a trip can't go offline, and the run is ending anyway
            gateway.post("/api/drivers/me/offline", user.token(), Map.of());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            stats.failedCalls.increment();
            log.warn("{} stopped: {}", user.name(), e.getMessage());
        }
    }

    private void saveCar() throws InterruptedException {
        List<String> car = CARS.get(user.number() % CARS.size());
        Map<String, String> profile = Map.of(
                "vehicleMake", car.get(0),
                "vehicleModel", car.get(1),
                "vehicleColor", COLOURS.get(user.number() / CARS.size() % COLOURS.size()),
                "plateNumber", "SIM-%04d".formatted(user.number()));
        Gateway.Reply saved = gateway.put("/api/drivers/me/profile", user.token(), profile);
        if (!saved.ok()) {
            throw new SimulationException("could not save the car: " + saved);
        }
    }

    private void goOnline() throws InterruptedException {
        Gateway.Reply reply = gateway.post("/api/drivers/me/online", user.token(), position);
        if (!reply.ok()) {
            throw new SimulationException("could not go online: " + reply);
        }
    }

    /** The driver's loop: live updates as they come, an offer's answer when it's due, and a ping every 3 s. */
    private void drive() throws InterruptedException {
        long nextPing = System.nanoTime();
        while (running) {
            long wakeAt = pending == null ? nextPing : Math.min(nextPing, pending.answerAt());
            Event event = inbox.poll(Math.max(0, wakeAt - System.nanoTime()), TimeUnit.NANOSECONDS);
            if (event != null) {
                handle(event);
            }
            if (pending != null && System.nanoTime() >= pending.answerAt()) {
                answer(pending);
                pending = null;
            }
            if (System.nanoTime() >= nextPing) {
                move();
                ping();
                nextPing += PING_INTERVAL.toNanos();
            }
        }
    }

    private void handle(Event event) throws InterruptedException {
        JsonNode data = event.data();
        switch (event.name()) {
            case "offer.created" -> {
                String offerTrip = data.path("tripId").asString();
                stats.offerReceived(offerTrip);
                if (phase != Phase.ROAMING || pending != null) {
                    // Dispatch only offers available drivers, so this would mean the two disagree about the driver
                    log.warn("{} got an offer while busy", user.name());
                    call("decline", gateway.post(offerPath(data.path("offerId").asString(), "decline"),
                            user.token(), Map.of()));
                    return;
                }
                long thinking = ThreadLocalRandom.current().nextLong(1_000, 4_000);
                pending = new PendingOffer(data.path("offerId").asString(), offerTrip, point(data.path("pickup")),
                        point(data.path("dropoff")), System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(thinking));
            }
            case "offer.closed" -> {
                if (pending != null && pending.offerId().equals(data.path("offerId").asString())) {
                    stats.closedUnanswered.increment();
                    pending = null;
                }
            }
            case "trip.updated" -> {
                String status = data.path("status").asString();
                boolean ended = status.equals("CANCELLED") || status.equals("UNFULFILLED");
                if (ended && data.path("tripId").asString().equals(tripId)) {
                    stats.tripsEndedEarly.increment();
                    backToRoaming();
                }
            }
            default -> {
                // Nothing else concerns the driver
            }
        }
    }

    private void answer(PendingOffer offer) throws InterruptedException {
        if (ThreadLocalRandom.current().nextDouble() >= settings.acceptRate()) {
            Gateway.Reply declined = gateway.post(offerPath(offer.offerId(), "decline"), user.token(), Map.of());
            if (declined.ok()) {
                stats.declined.increment();
            } else if (!closed(declined)) {
                call("decline", declined);
            }
            return;
        }
        Gateway.Reply accepted = gateway.post(offerPath(offer.offerId(), "accept"), user.token(), Map.of());
        if (accepted.ok()) {
            stats.accepted.increment();
            phase = Phase.TO_PICKUP;
            tripId = offer.tripId();
            pickup = offer.pickup();
            dropoff = offer.dropoff();
        } else if (!closed(accepted)) {
            call("accept", accepted);
        }
    }

    /** True when the offer had already closed: expired, cancelled, or answered too late. Counted, not an error. */
    private boolean closed(Gateway.Reply reply) {
        if (reply.status() == 409 || reply.code().equals("OFFER_NOT_FOUND")) {
            stats.answeredTooLate.increment();
            return true;
        }
        return false;
    }

    /** Drives for one ping interval towards wherever the driver is going, and moves the trip on when there. */
    private void move() throws InterruptedException {
        double meters = METERS_PER_SECOND * PING_INTERVAL.toSeconds() * settings.speed();
        switch (phase) {
            case ROAMING -> {
                position = City.moveTowards(position, waypoint, meters);
                if (position.equals(waypoint)) {
                    waypoint = City.randomPoint(ThreadLocalRandom.current());
                }
            }
            case TO_PICKUP -> {
                position = City.moveTowards(position, pickup, meters);
                if (position.equals(pickup) && tripStep("arrived")) {
                    phase = Phase.AT_PICKUP;
                }
            }
            // The rider gets in during the ping interval
            case AT_PICKUP -> {
                if (tripStep("start")) {
                    phase = Phase.TO_DROPOFF;
                }
            }
            case TO_DROPOFF -> {
                position = City.moveTowards(position, dropoff, meters);
                if (position.equals(dropoff) && tripStep("complete")) {
                    stats.tripsCompleted.increment();
                    backToRoaming();
                }
            }
        }
    }

    /** One of the driver's trip actions. False if the trip can't go on (it was cancelled meanwhile). */
    private boolean tripStep(String action) throws InterruptedException {
        Gateway.Reply reply = gateway.post("/api/trips/" + tripId + "/" + action, user.token(), Map.of());
        if (reply.ok()) {
            return true;
        }
        if (reply.status() == 409) {
            stats.tripsEndedEarly.increment();
            backToRoaming();
        } else {
            call(action, reply);
        }
        return false;
    }

    private void ping() throws InterruptedException {
        Gateway.Reply reply = gateway.post("/api/drivers/me/location", user.token(), position);
        if (reply.code().equals("NOT_ONLINE")) {
            stats.wentOnlineAgain.increment();
            goOnline();
        } else {
            call("ping", reply);
        }
    }

    private void backToRoaming() {
        phase = Phase.ROAMING;
        tripId = null;
        pickup = null;
        dropoff = null;
    }

    /** Counts and logs an unexpected answer. The driver carries on: the next ping or offer may work again. */
    private void call(String what, Gateway.Reply reply) {
        if (!reply.ok()) {
            stats.failedCalls.increment();
            log.warn("{}: {} answered {} {}", user.name(), what, reply.status(), reply.code());
        }
    }

    private static String offerPath(String offerId, String answer) {
        return "/api/dispatch/offers/" + offerId + "/" + answer;
    }

    private static Point point(JsonNode node) {
        return new Point(node.path("lat").asDouble(), node.path("lng").asDouble());
    }
}
