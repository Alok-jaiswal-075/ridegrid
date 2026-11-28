package io.github.alokjaiswal075.ridegrid.simulator;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * The load simulator: simulated drivers and riders using RideGrid through the gateway, as the apps would. It runs
 * once and exits with 0, or 1 if the run couldn't start or finish. Run it with
 * {@code make sim ARGS="--drivers=50 --riders=20 --duration=5m"} against a running stack.
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class SimulatorApplication {

    public static void main(String[] args) {
        System.exit(SpringApplication.exit(SpringApplication.run(SimulatorApplication.class, args)));
    }
}
