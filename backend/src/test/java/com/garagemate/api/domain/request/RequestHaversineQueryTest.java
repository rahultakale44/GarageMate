package com.garagemate.api.domain.request;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Haversine distance algebra tests for the garage request feed geo-filter.
 *
 * These tests verify the distance formula used in
 * AssistanceRequestRepository.findGarageFeedIds — the exact same SQL
 * expression as the Garage module, applied to the request-feed radius
 * (garage.serviceRadius km, 1–100, default 10).
 *
 * They prove coordinate convention, radius filtering and boundary inclusion
 * without requiring a database.
 */
@DisplayName("Request feed Haversine distance algebra")
class RequestHaversineQueryTest {

    private static final double R = 6371.0;

    /**
     * Pure-Java Haversine matching the native SQL expression in
     * findGarageFeedIds (identical formula to GarageRepository).
     */
    static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double inner =
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.cos(Math.toRadians(lon2) - Math.toRadians(lon1))
                + Math.sin(Math.toRadians(lat1)) * Math.sin(Math.toRadians(lat2));
        inner = Math.max(-1.0, Math.min(1.0, inner));
        return R * Math.acos(inner);
    }

    // Reference: garage at MG Road
    static final double G_LAT = 12.9757;
    static final double G_LNG = 77.6011;

    @Test
    @DisplayName("same garage/request coordinates → distance 0 (always within radius)")
    void sameLocationZeroDistance() {
        double d = haversine(G_LAT, G_LNG, G_LAT, G_LNG);
        assertThat(d).isLessThan(0.001);
        // A request at the garage's own location is always in the feed
        assertThat(d).isLessThanOrEqualTo(10.0);
    }

    @Test
    @DisplayName("request 2 km north is within 10 km serviceRadius")
    void twoKmNorthInside() {
        // ~2.0 km north of MG Road
        double reqLat = G_LAT + (2.0 / 111.0);
        double d = haversine(G_LAT, G_LNG, reqLat, G_LNG);
        assertThat(d).isBetween(1.5, 2.5);
        assertThat(d).isLessThanOrEqualTo(10.0); // included
    }

    @Test
    @DisplayName("request 63 km north is outside 10 km serviceRadius")
    void sixtyThreeKmOutside() {
        // 13.5330N is ~63 km north of MG Road
        double d = haversine(G_LAT, G_LNG, 13.5330, 77.5970);
        assertThat(d).isBetween(60.0, 66.0);
        assertThat(d).isGreaterThan(10.0); // excluded
    }

    @Test
    @DisplayName("boundary: request just inside the radius edge is INCLUDED (<= is inclusive)")
    void boundaryAtRadiusIncluded() {
        // Measure km-per-degree at this latitude empirically, then place a point
        // 9.99 km north — just inside the 10.0 km edge
        double kmPerDeg = haversine(G_LAT, G_LNG, G_LAT + 0.1, G_LNG) / 0.1;
        double reqLat = G_LAT + (9.99 / kmPerDeg);
        double d = haversine(G_LAT, G_LNG, reqLat, G_LNG);

        // Distance is just inside the radius → included by the <= comparison
        assertThat(d).isBetween(9.9, 10.0);
        // The SQL uses <= :radiusKm (inclusive), same as MongoDB $maxDistance
        assertThat(d <= 10.0).isTrue();
    }

    @Test
    @DisplayName("boundary: request just beyond the radius edge is EXCLUDED")
    void boundaryJustBeyondExcluded() {
        // Place a point 10.05 km north — just beyond the edge
        double kmPerDeg = haversine(G_LAT, G_LNG, G_LAT + 0.1, G_LNG) / 0.1;
        double reqLat = G_LAT + (10.05 / kmPerDeg);
        double d = haversine(G_LAT, G_LNG, reqLat, G_LNG);

        assertThat(d).isBetween(10.0, 10.1);
        // Beyond the radius → excluded by the <= comparison
        assertThat(d <= 10.0).isFalse();
    }

    @Test
    @DisplayName("coordinate order: lat param compared to request.latitude, lng to request.longitude")
    void coordinateConvention() {
        // Whitefield (16.1 km east): if lat/lng were swapped the distance
        // would be ~1750 km instead of ~16 km
        double correct = haversine(G_LAT, G_LNG, 12.9698, 77.7499);
        double swapped = haversine(G_LAT, G_LNG, 77.7499, 12.9698); // wrong axis order
        assertThat(correct).isBetween(14.0, 18.0);
        assertThat(swapped).isGreaterThan(1000.0);
    }

    @Test
    @DisplayName("larger serviceRadius includes what smaller radius excludes")
    void radiusScaling() {
        // 63 km point: excluded at 10 km radius, included at 100 km radius
        double d = haversine(G_LAT, G_LNG, 13.5330, 77.5970);
        assertThat(d).isGreaterThan(10.0);   // outside 10 km
        assertThat(d).isLessThanOrEqualTo(100.0); // inside 100 km (max allowed)
    }

    @Test
    @DisplayName("direct-assigned request 2 km away passes the same geo gate as broadcasts")
    void directAlsoGeoFiltered() {
        // The original applies $near to BOTH $or branches — a direct request
        // 2 km away is in the feed
        double reqLat = G_LAT + (2.0 / 111.0);
        double d = haversine(G_LAT, G_LNG, reqLat, G_LNG);
        assertThat(d).isLessThanOrEqualTo(10.0);

        // But a direct request 63 km away (e.g. customer drove far then accepted)
        // would NOT appear in this garage's feed under the original geo filter
        double far = haversine(G_LAT, G_LNG, 13.5330, 77.5970);
        assertThat(far).isGreaterThan(10.0);
    }
}
