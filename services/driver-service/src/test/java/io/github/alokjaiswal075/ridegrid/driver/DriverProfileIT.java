package io.github.alokjaiswal075.ridegrid.driver;

import io.github.alokjaiswal075.ridegrid.driver.infra.DriverProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class DriverProfileIT extends DriverIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    DriverProfileRepository profiles;

    @BeforeEach
    void clean() {
        profiles.deleteAll();
    }

    @Test
    void aDriverCreatesAProfileUnderTheirTokenName() throws Exception {
        UUID driverId = UUID.randomUUID();

        saveProfile(TestJwts.driver(driverId), "Maruti", "Dzire", "White", "ka 01 ab 1234")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.driverId").value(driverId.toString()))
                .andExpect(jsonPath("$.displayName").value("Ravi"))
                .andExpect(jsonPath("$.vehicle.plate").value("KA01AB1234"))
                .andExpect(jsonPath("$.vehicle.make").value("Maruti"));
    }

    @Test
    void savingAgainReplacesTheVehicle() throws Exception {
        UUID driverId = UUID.randomUUID();
        saveProfile(TestJwts.driver(driverId), "Maruti", "Dzire", "White", "KA01AB1234").andExpect(status().isOk());

        saveProfile(TestJwts.driver(driverId), "Hyundai", "Aura", "Grey", "KA05CD9876")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.vehicle.model").value("Aura"));

        assertThat(profiles.count()).isEqualTo(1);
        assertThat(profiles.findById(driverId).orElseThrow().vehicle().plate()).isEqualTo("KA05CD9876");
    }

    @Test
    void aPlateBelongsToOneDriver() throws Exception {
        saveProfile(TestJwts.driver(UUID.randomUUID()), "Maruti", "Dzire", "White", "KA01AB1234")
                .andExpect(status().isOk());

        saveProfile(TestJwts.driver(UUID.randomUUID()), "Tata", "Tigor", "Blue", "ka-01-ab-1234")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLATE_TAKEN"));
    }

    @Test
    void ridersHaveNoDriverProfile() throws Exception {
        saveProfile(TestJwts.as(UUID.randomUUID(), "RIDER", "Asha"), "Maruti", "Dzire", "White", "KA01AB1234")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void missingAndMalformedFieldsAreListed() throws Exception {
        saveProfile(TestJwts.driver(UUID.randomUUID()), "", "Dzire", "White", "KA01/AB")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    private ResultActions saveProfile(RequestPostProcessor caller, String make, String model, String color,
                                      String plate) throws Exception {
        return mvc.perform(put("/api/drivers/me/profile")
                .with(caller)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"vehicleMake": "%s", "vehicleModel": "%s", "vehicleColor": "%s", "plateNumber": "%s"}
                        """.formatted(make, model, color, plate)));
    }
}
