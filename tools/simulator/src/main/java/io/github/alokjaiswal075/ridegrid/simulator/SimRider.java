package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.Accounts.User;
import io.github.alokjaiswal075.ridegrid.simulator.City.Point;
import io.github.alokjaiswal075.ridegrid.simulator.EventStream.Event;
import io.github.alokjaiswal075.ridegrid.simulator.TripLog.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * One simulated rider, on its own virtual thread, behaving like the rider app. It waits a random time (on average
 * one hour divided by the trips per rider per hour), asks for a quote from a random pickup to a dropoff 1-4 km away,
 * requests the trip, and watches its live updates until the trip ends. Then it waits again. At the cancel rate it
 * cancels a trip if no driver is assigned within 2-10 s.
 *
 * <p>Time to assign is measured as the rider sees it: from sending the request to the {@code DRIVER_ASSIGNED} update
 * arriving on the rider's stream. If no update arrives for 5 s, the rider reads the trip instead, which also covers
 * an update lost while the stream reconnected.
 */
public final class SimRider implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(SimRider.class);

    private static final Duration STREAM_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration READ_TRIP_AFTER = Duration.ofSeconds(5);
    private static final Duration TRIP_TIMEOUT = Duration.ofMinutes(10);
    private static final double MIN_TRIP_METERS = 1_000;
    private static final double MAX_TRIP_METERS = 4_000;
    private static final Set<String> ENDED = Set.of("COMPLETED", "CANCELLED", "UNFULFILLED");
    private static final Set<String> ASSIGNED = Set.of("DRIVER_ASSIGNED", "DRIVER_ARRIVED", "IN_PROGRESS", "COMPLETED");
    private static final Set<String> CANCELLABLE = Set.of("REQUESTED", "DRIVER_ASSIGNED", "DRIVER_ARRIVED");

    private final User user;
    private final Gateway gateway;
    private final JsonMapper json;
    private final SimulationSettings settings;
    private final TripLog trips;
    private final CountDownLatch ready;
    private final String runId;
    private final BlockingQueue<Event> inbox = new LinkedBlockingQueue<>();
    private volatile boolean requesting = true;
    private volatile boolean abandoned;
    private int requests;

    /**
     * @param ready counted down once the rider listens for updates
     * @param runId tells this run's idempotency keys apart from an earlier run's
     */
    public SimRider(User user, Gateway gateway, JsonMapper json, SimulationSettings settings, TripLog trips,
                    CountDownLatch ready, String runId) {
        this.user = user;
        this.gateway = gateway;
        this.json = json;
        this.settings = settings;
        this.trips = trips;
        this.ready = ready;
        this.runId = runId;
    }

    /** No new trips: the rider finishes the one it is on, then stops. */
    public void finish() {
        requesting = false;
    }

    /** Stop now, even in the middle of a trip, which is then recorded as unfinished. */
    public void abandon() {
        abandoned = true;
        requesting = false;
    }

    @Override
    public void run() {
        try (EventStream events = EventStream.open(gateway, user.email(), user.token(), json, inbox::add)) {
            events.awaitConnected(STREAM_TIMEOUT);
            cancelLeftovers();
            ready.countDown();
            while (waitForNextTrip()) {
                ride();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.warn("{} stopped: {}", user.name(), e.getMessage());
        }
    }

    /** Waits a random time, exponentially distributed as for arrivals at random. False if told to finish. */
    private boolean waitForNextTrip() throws InterruptedException {
        double meanSeconds = 3600 / settings.tripsPerRiderPerHour();
        long waitNanos = (long) (-Math.log(1 - ThreadLocalRandom.current().nextDouble()) * meanSeconds * 1e9);
        long until = System.nanoTime() + waitNanos;
        while (requesting) {
            long left = until - System.nanoTime();
            if (left <= 0) {
                return true;
            }
            Thread.sleep(Duration.ofNanos(Math.min(left, TimeUnit.MILLISECONDS.toNanos(500))));
        }
        return false;
    }

    private void ride() throws InterruptedException {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Point pickup = City.randomPoint(random);
        Point dropoff = City.randomPointNear(pickup, MIN_TRIP_METERS, MAX_TRIP_METERS, random);
        Gateway.Reply quote = gateway.post("/api/trips/quotes", user.token(),
                Map.of("pickup", pickup, "dropoff", dropoff));
        if (!quote.ok()) {
            log.warn("{}: quote answered {} {}", user.name(), quote.status(), quote.code());
            return;
        }

        // Updates about an earlier trip that arrived late don't concern this one
        inbox.clear();
        long sentAt = System.nanoTime();
        Instant requestedAt = Instant.now();
        Gateway.Reply requested = gateway.post("/api/trips", user.token(),
                Map.of("quoteId", quote.body().path("quoteId").asString()),
                Map.of("Idempotency-Key", "sim-%s-%d-%d".formatted(runId, user.number(), ++requests)));
        if (!requested.ok()) {
            log.warn("{}: trip request answered {} {}", user.name(), requested.status(), requested.code());
            if (requested.code().equals("ACTIVE_TRIP_EXISTS")) {
                cancelLeftovers();
            }
            return;
        }
        trips.requested();
        follow(requested.body().path("id").asString(), sentAt, requestedAt);
    }

    /** Watches one trip until it ends, and records it. */
    private void follow(String tripId, long sentAt, Instant requestedAt) throws InterruptedException {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        boolean willCancel = random.nextDouble() < settings.cancelRate();
        long cancelAt = sentAt + TimeUnit.MILLISECONDS.toNanos(random.nextLong(2_000, 10_000));
        String status = "REQUESTED";
        String cancelledBy = "";
        Duration timeToAssign = null;
        boolean seenByPoll = false;

        while (!ENDED.contains(status)) {
            long now = System.nanoTime();
            if (abandoned || now - sentAt > TRIP_TIMEOUT.toNanos()) {
                trips.finished(new TripLog.Trip(tripId, user.number(), requestedAt, timeToAssign, seenByPoll,
                        Outcome.UNFINISHED));
                return;
            }
            boolean cancelPending = willCancel && timeToAssign == null;
            long wait = cancelPending ? Math.min(READ_TRIP_AFTER.toNanos(), cancelAt - now) : READ_TRIP_AFTER.toNanos();
            Event event = inbox.poll(Math.max(0, wait), TimeUnit.NANOSECONDS);

            JsonNode trip;
            boolean live = event != null;
            if (live) {
                if (!event.name().equals("trip.updated") || !tripId.equals(event.data().path("tripId").asString())) {
                    continue;
                }
                trip = event.data();
            } else if (cancelPending && System.nanoTime() >= cancelAt) {
                willCancel = false;
                Gateway.Reply cancelled = gateway.post("/api/trips/" + tripId + "/cancel", user.token(),
                        Map.of("reason", "Changed my mind"));
                // A 409 means a driver was assigned meanwhile: the rider rides after all
                if (!cancelled.ok()) {
                    continue;
                }
                trip = cancelled.body();
            } else {
                Gateway.Reply read = gateway.get("/api/trips/" + tripId, user.token());
                if (!read.ok()) {
                    continue;
                }
                trip = read.body();
            }

            status = trip.path("status").asString();
            cancelledBy = trip.path("cancelledBy").asString("");
            if (timeToAssign == null && ASSIGNED.contains(status)) {
                seenByPoll = !live;
                timeToAssign = live ? Duration.ofNanos(System.nanoTime() - sentAt) : assignedAfter(trip);
                trips.assigned();
            }
        }
        trips.finished(new TripLog.Trip(tripId, user.number(), requestedAt, timeToAssign, seenByPoll,
                outcome(status, cancelledBy)));
    }

    /** The trip's own timestamps, for an assignment the rider's stream didn't show */
    private static Duration assignedAfter(JsonNode trip) {
        return Duration.between(Instant.parse(trip.path("requestedAt").asString()),
                Instant.parse(trip.path("assignedAt").asString()));
    }

    private static Outcome outcome(String status, String cancelledBy) {
        return switch (status) {
            case "COMPLETED" -> Outcome.COMPLETED;
            case "UNFULFILLED" -> Outcome.UNFULFILLED;
            default -> cancelledBy.equals("RIDER") ? Outcome.RIDER_CANCELLED : Outcome.CANCELLED;
        };
    }

    /** Cancels a trip left active by an earlier run that was stopped, so this rider can request again. */
    private void cancelLeftovers() throws InterruptedException {
        Gateway.Reply recent = gateway.get("/api/trips?page=0&size=5", user.token());
        for (JsonNode trip : recent.body().path("items")) {
            if (CANCELLABLE.contains(trip.path("status").asString())) {
                gateway.post("/api/trips/" + trip.path("id").asString() + "/cancel", user.token(),
                        Map.of("reason", "Left over from an earlier simulator run"));
            }
        }
    }
}
