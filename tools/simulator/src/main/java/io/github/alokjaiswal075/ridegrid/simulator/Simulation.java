package io.github.alokjaiswal075.ridegrid.simulator;

import io.github.alokjaiswal075.ridegrid.simulator.Accounts.Role;
import io.github.alokjaiswal075.ridegrid.simulator.Accounts.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * One run: check the gateway, sign every simulated user in, put the drivers on the road, let the riders request
 * trips for the run's duration, give the last trips time to finish, then report.
 */
@Component
public class Simulation implements ApplicationRunner, ExitCodeGenerator {

    private static final Logger log = LoggerFactory.getLogger(Simulation.class);
    private static final Duration ONLINE_TIMEOUT = Duration.ofSeconds(60);
    private static final Duration STOP_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration PROGRESS_EVERY = Duration.ofSeconds(30);
    /** Long enough for a trip that starts just before the end: a far pickup, the ride, and dispatch's retries */
    private static final Duration FINISH_TIMEOUT = Duration.ofMinutes(4);

    private final SimulationSettings settings;
    private final JsonMapper json;
    private final Gateway gateway;
    private int exitCode;

    public Simulation(SimulationSettings settings, JsonMapper json) {
        this.settings = settings;
        this.json = json;
        this.gateway = new Gateway(settings.baseUrl(), json);
    }

    @Override
    public void run(ApplicationArguments args) throws InterruptedException {
        try {
            simulate();
        } catch (SimulationException | UncheckedIOException e) {
            log.error("Stopped: {}", e.getMessage());
            exitCode = 1;
        }
    }

    @Override
    public int getExitCode() {
        return exitCode;
    }

    private void simulate() throws InterruptedException {
        log.info("{} drivers and {} riders for {} against {} (cars at x{} speed, {}% of offers accepted, "
                        + "{} trips per rider per hour, {}% cancelled while waiting)",
                settings.drivers(), settings.riders(), minutes(settings.duration()), settings.baseUrl(),
                settings.speed(), percent(settings.acceptRate()), settings.tripsPerRiderPerHour(),
                percent(settings.cancelRate()));
        checkGatewayIsUp();

        long started = System.nanoTime();
        List<User> drivers = signIn(Role.DRIVER, settings.drivers());
        List<User> riders = signIn(Role.RIDER, settings.riders());
        log.info("Signed in {} users in {} s ({} requests were rate-limited and sent again)",
                drivers.size() + riders.size(), Duration.ofNanos(System.nanoTime() - started).toSeconds(),
                gateway.rateLimited());

        DriverStats driverStats = new DriverStats();
        TripLog trips = new TripLog();
        Map<SimDriver, Thread> fleet = startDrivers(drivers, driverStats);
        Map<SimRider, Thread> riding = startRiders(riders, trips);
        Instant tripsStarted = Instant.now();
        runFor(settings.duration(), trips);
        finishTrips(riding);
        stopAll(fleet);
        report(trips.trips(), driverStats, tripsStarted);
    }

    private void report(List<TripLog.Trip> trips, DriverStats driverStats, Instant tripsStarted) {
        RunSummary summary = RunSummary.of(trips, driverStats::offersFor);
        log.info("Results: {} drivers and {} riders, trips requested for {}, cars at x{} speed",
                settings.drivers(), settings.riders(), minutes(settings.duration()), settings.speed());
        summary.lines().forEach(log::info);
        log.info("Drivers: {}", driverStats.summary());
        log.info("Rate-limited requests (waited out and sent again): {}", gateway.rateLimited());
        log.info("Every trip: {}", TripCsv.write(settings.outDir(), tripsStarted, trips, driverStats::offersFor));
    }

    /** Starts every rider on its own virtual thread once it listens for updates. Each waits before its first trip. */
    private Map<SimRider, Thread> startRiders(List<User> riders, TripLog trips) throws InterruptedException {
        CountDownLatch ready = new CountDownLatch(riders.size());
        String runId = Long.toString(System.currentTimeMillis(), 36);
        Map<SimRider, Thread> riding = new LinkedHashMap<>();
        for (User user : riders) {
            SimRider rider = new SimRider(user, gateway, json, settings, trips, ready, runId);
            riding.put(rider, Thread.ofVirtual().name("rider-" + user.number()).start(rider));
        }
        if (!ready.await(ONLINE_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            throw new SimulationException(ready.getCount() + " riders weren't ready after "
                    + minutes(ONLINE_TIMEOUT) + " (see the warnings above)");
        }
        log.info("All {} riders are ready. Trips start now, for {}", riders.size(), minutes(settings.duration()));
        return riding;
    }

    /** Waits out the run, with a progress line every 30 s. */
    private static void runFor(Duration duration, TripLog trips) throws InterruptedException {
        long started = System.nanoTime();
        long end = started + duration.toNanos();
        for (long left = end - started; left > 0; left = end - System.nanoTime()) {
            Thread.sleep(Duration.ofNanos(Math.min(left, PROGRESS_EVERY.toNanos())));
            log.info("{} in: {}", clock(Duration.ofNanos(System.nanoTime() - started)), trips.progress());
        }
    }

    /** No new trips from now on. Riders get time to finish the trip they are on; then the rest are abandoned. */
    private static void finishTrips(Map<SimRider, Thread> riding) throws InterruptedException {
        log.info("Time is up: no new trips, and up to {} for the ones still running", minutes(FINISH_TIMEOUT));
        riding.keySet().forEach(SimRider::finish);
        long deadline = System.nanoTime() + FINISH_TIMEOUT.toNanos();
        for (Thread thread : riding.values()) {
            thread.join(Duration.ofNanos(Math.max(0, deadline - System.nanoTime())));
        }
        riding.keySet().forEach(SimRider::abandon);
        for (Thread thread : riding.values()) {
            thread.join(STOP_TIMEOUT);
        }
    }

    /** Starts every driver on its own virtual thread, and waits until they are all online. */
    private Map<SimDriver, Thread> startDrivers(List<User> drivers, DriverStats stats) throws InterruptedException {
        CountDownLatch online = new CountDownLatch(drivers.size());
        Map<SimDriver, Thread> fleet = new LinkedHashMap<>();
        for (User user : drivers) {
            SimDriver driver = new SimDriver(user, gateway, json, settings, stats, online);
            fleet.put(driver, Thread.ofVirtual().name("driver-" + user.number()).start(driver));
        }
        if (!online.await(ONLINE_TIMEOUT.toSeconds(), TimeUnit.SECONDS)) {
            throw new SimulationException(online.getCount() + " drivers weren't online after "
                    + minutes(ONLINE_TIMEOUT) + " (see the warnings above)");
        }
        log.info("All {} drivers are online and driving", drivers.size());
        return fleet;
    }

    private static void stopAll(Map<SimDriver, Thread> fleet) throws InterruptedException {
        fleet.keySet().forEach(SimDriver::stop);
        for (Thread thread : fleet.values()) {
            thread.join(STOP_TIMEOUT);
        }
    }

    private void checkGatewayIsUp() throws InterruptedException {
        Gateway.Reply keys;
        try {
            keys = gateway.get("/.well-known/jwks.json", null);
        } catch (UncheckedIOException e) {
            throw new SimulationException("The gateway at " + settings.baseUrl() + " doesn't answer. "
                    + "Start the stack first (make up)");
        }
        if (!keys.ok()) {
            throw new SimulationException("The gateway answered " + keys.status() + " for the signing keys. "
                    + "Is identity-service healthy? (make ps)");
        }
    }

    /** One at a time: login is rate-limited per address, so parallel sign-ins would only wait longer. */
    private List<User> signIn(Role role, int count) throws InterruptedException {
        Accounts accounts = new Accounts(gateway);
        List<User> users = new ArrayList<>(count);
        for (int number = 1; number <= count; number++) {
            users.add(accounts.signIn(role, number));
            if (number % 10 == 0 || number == count) {
                log.info("Signed in {}/{} {}s", number, count, role.name().toLowerCase(Locale.ROOT));
            }
        }
        return users;
    }

    static String minutes(Duration duration) {
        long seconds = duration.toSeconds();
        return seconds % 60 == 0 ? seconds / 60 + " min" : seconds + " s";
    }

    /** m:ss */
    static String clock(Duration elapsed) {
        return "%d:%02d".formatted(elapsed.toMinutes(), elapsed.toSecondsPart());
    }

    private static long percent(double share) {
        return Math.round(share * 100);
    }
}
