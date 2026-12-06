package com.garagemate.api.domain.request;

import com.garagemate.api.domain.garage.Garage;
import com.garagemate.api.domain.garage.GarageRepository;
import com.garagemate.api.domain.garage.VerificationStatus;
import com.garagemate.api.domain.user.User;
import com.garagemate.api.domain.user.UserRepository;
import com.garagemate.api.domain.user.UserRole;
import com.garagemate.api.domain.vehicle.Vehicle;
import com.garagemate.api.domain.vehicle.VehicleRepository;
import com.garagemate.api.domain.vehicle.VehicleType;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MySQL 8 integration test for the geo-filtered garage request feed
 * (AssistanceRequestRepository.findGarageFeedIds native Haversine query).
 *
 * STATUS: BLOCKED on this Windows environment (Testcontainers JVM cannot
 * reach the Docker named pipe — same issue as GarageTestcontainersIT).
 *
 * TO RUN when Docker is accessible:
 *   mvn test -Dtest=RequestFeedTestcontainersIT -DTESTCONTAINERS_ENABLED=true
 * (Or run from WSL2 / with Docker TCP socket enabled.)
 *
 * Seed layout (garage at MG Road 12.9757N 77.6011E, serviceRadius 10 km):
 *   301 SEARCHING_GARAGES  2.0 km north  → in feed
 *   302 BROADCASTED       63.0 km north  → OUT of feed (outside 10 km)
 *   303 DRAFT (excluded status) 2 km north → OUT of feed (status filter)
 *   304 GARAGE_ACCEPTED (direct, this garage) 2 km north → in feed
 *   305 GARAGE_ACCEPTED (direct, OTHER garage) 2 km north → OUT (garageId)
 *   306 SERVICE_IN_PROGRESS (direct, this garage) 63 km north → OUT (geo)
 *   307 BROADCASTED (same coords as garage) → in feed (0 km)
 */
@DataJpaTest
@Testcontainers
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(
        named = "TESTCONTAINERS_ENABLED", matches = "true")
@DisplayName("Request feed geo-filter — MySQL integration (BLOCKED on this env)")
class RequestFeedTestcontainersIT {

    @Container
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.0.36")
            .withDatabaseName("garagemate_test")
            .withUsername("garagemate")
            .withPassword("garagemate_test_pass");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",      mysql::getJdbcUrl);
        registry.add("spring.datasource.username", mysql::getUsername);
        registry.add("spring.datasource.password", mysql::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        registry.add("spring.jpa.properties.hibernate.dialect",
                () -> "org.hibernate.dialect.MySQL8Dialect");
    }

    @Autowired AssistanceRequestRepository requestRepository;
    @Autowired GarageRepository              garageRepository;
    @Autowired UserRepository                userRepository;
    @Autowired VehicleRepository             vehicleRepository;

    static final double G_LAT = 12.9757;
    static final double G_LNG = 77.6011;

    private Garage garage;
    private Garage otherGarage;
    private User  owner;
    private Vehicle vehicle;

    @BeforeEach
    void seed() {
        requestRepository.deleteAll();
        garageRepository.deleteAll();
        vehicleRepository.deleteAll();
        userRepository.deleteAll();

        owner = userRepository.save(User.builder()
                .name("Owner").email("owner@test.com")
                .role(UserRole.GARAGE_OWNER).build());
        User customer = userRepository.save(User.builder()
                .name("Alice").email("alice@test.com")
                .role(UserRole.USER).build());

        vehicle = new Vehicle();
        vehicle.setUser(customer);
        vehicle.setVehicleType(VehicleType.CAR);
        vehicle.setBrand("Toyota"); vehicle.setVehicleModel("Corolla");
        vehicle.setRegistrationNumber("MH12AB1234");
        vehicle.setFuelType("Petrol"); vehicle.setManufacturingYear(2020);
        vehicle = vehicleRepository.save(vehicle);

        garage = buildGarage("My Garage", G_LAT, G_LNG, 10);
        otherGarage = buildGarage("Other Garage", 12.9000, 77.5000, 10);
    }

    @Test
    @DisplayName("10 km feed: in-radius broadcast + own direct included; far, wrong-status, other-garage, far-direct excluded")
    void tenKmFeedFiltering() {
        // In-radius broadcast (2 km north)
        seedRequest(301L, RequestStatus.SEARCHING_GARAGES, null, G_LAT + 0.018, G_LNG);
        // Out-of-radius broadcast (63 km north)
        seedRequest(302L, RequestStatus.BROADCASTED, null, 13.5330, 77.5970);
        // Excluded status (DRAFT) near garage
        seedRequest(303L, RequestStatus.DRAFT, null, G_LAT + 0.018, G_LNG);
        // Own direct, in radius
        seedRequest(304L, RequestStatus.GARAGE_ACCEPTED, garage, G_LAT + 0.018, G_LNG);
        // Other garage's direct, near me — must NOT appear
        seedRequest(305L, RequestStatus.GARAGE_ACCEPTED, otherGarage, G_LAT + 0.018, G_LNG);
        // Own direct but 63 km away — geo-filtered OUT
        seedRequest(306L, RequestStatus.SERVICE_IN_PROGRESS, garage, 13.5330, 77.5970);
        // Broadcast at garage's exact coordinates
        seedRequest(307L, RequestStatus.BROADCASTED, null, G_LAT, G_LNG);

        List<Long> feed = requestRepository.findGarageFeedIds(
                garage.getId(), G_LAT, G_LNG, 10.0,
                List.of("GARAGE_ACCEPTED", "SERVICE_IN_PROGRESS"),
                List.of("SEARCHING_GARAGES", "BROADCASTED", "OFFERS_RECEIVED", "PAYMENT_PENDING"));

        assertThat(feed)
                .as("Feed must contain exactly the in-radius, status-eligible rows")
                .containsExactlyInAnyOrder(301L, 304L, 307L);
        assertThat(feed).doesNotContain(302L, 303L, 305L, 306L);
    }

    @Test
    @DisplayName("boundary: request at ~10 km edge is included (inclusive <=)")
    void boundaryInclusive() {
        // ~10.0 km north — exactly at the radius edge
        seedRequest(401L, RequestStatus.SEARCHING_GARAGES, null, G_LAT + 0.0901, G_LNG);

        List<Long> feed = requestRepository.findGarageFeedIds(
                garage.getId(), G_LAT, G_LNG, 10.0,
                List.of("__NONE__"),
                List.of("SEARCHING_GARAGES", "BROADCASTED"));

        assertThat(feed).contains(401L);
    }

    @Test
    @DisplayName("empty feed when no broadcasts nearby")
    void emptyFeed() {
        seedRequest(501L, RequestStatus.BROADCASTED, null, 13.5330, 77.5970); // 63 km

        List<Long> feed = requestRepository.findGarageFeedIds(
                garage.getId(), G_LAT, G_LNG, 10.0,
                List.of("__NONE__"),
                List.of("SEARCHING_GARAGES", "BROADCASTED"));

        assertThat(feed).isEmpty();
    }

    // ── Helpers ──────────────────────────────────────────────────────────────

    private Garage buildGarage(String name, double lat, double lng, int radiusKm) {
        Garage g = new Garage();
        g.setOwner(owner); g.setName(name); g.setPhone("9876543210");
        g.setAddress("Addr"); g.setCity("Blr"); g.setState("KA"); g.setPincode("560001");
        g.setLatitude(new BigDecimal(String.valueOf(lat)));
        g.setLongitude(new BigDecimal(String.valueOf(lng)));
        g.setServiceRadius(radiusKm);
        g.setVerificationStatus(VerificationStatus.APPROVED);
        g.setAvailable(true); g.setRating(BigDecimal.ZERO); g.setReviewCount(0);
        g.setVisitingCharge(new BigDecimal("99.00"));
        g.setServices(new ArrayList<>()); g.setSupportedVehicleTypes(new ArrayList<>());
        g.setImages(new ArrayList<>()); g.setServicePricing(new ArrayList<>());
        g.setVerificationHistory(new ArrayList<>());
        return garageRepository.save(g);
    }

    private void seedRequest(Long id, RequestStatus status, Garage g,
                              double lat, double lng) {
        AssistanceRequest r = new AssistanceRequest();
        r.setUser(owner);
        r.setVehicle(vehicle);
        r.setGarage(g);
        r.setIssueCategory(IssueCategory.TYRE_PUNCTURE);
        r.setIssueDescription("desc 1234");
        r.setLatitude(new BigDecimal(String.valueOf(lat)));
        r.setLongitude(new BigDecimal(String.valueOf(lng)));
        r.setAddress("Addr");
        r.setStatus(status);
        r.setUrgency(Urgency.MEDIUM);
        r.setBookingFee(new BigDecimal("99.00"));
        r.setIssueImages(new ArrayList<>());
        r.setStatusHistory(new ArrayList<>());
        requestRepository.save(r);
    }
}
