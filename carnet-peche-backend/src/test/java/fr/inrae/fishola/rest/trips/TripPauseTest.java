package fr.inrae.fishola.rest.trips;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */

import com.google.common.collect.ImmutableSet;
import fr.inrae.fishola.database.ReferentialDao;
import fr.inrae.fishola.database.TripsDao;
import fr.inrae.fishola.entities.enums.TripMode;
import fr.inrae.fishola.entities.enums.TripType;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.AbstractCarnetTest;
import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.common.mapper.TypeRef;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.startsWith;

/**
 * Temps de pause pendant une sortie (#381) : pauses horodatées en direct, durée de pause
 * après coup, durée de pêche effective dans la liste et l'export, captures refusées
 * pendant une pause.
 */
@QuarkusTest
class TripPauseTest extends AbstractCarnetTest {

    private static final LocalDate YESTERDAY = LocalDate.now().minusDays(1);
    private static final String DAY = YESTERDAY.toString();
    private static final TypeRef<Map<String, String>> REPLACEMENTS = new TypeRef<>() {};

    @Inject
    protected ReferentialDao referentialDao;
    @Inject
    protected TripsDao tripsDao;
    @Inject
    AgroalDataSource dataSource;

    protected UUID waterEntityId;
    protected UUID speciesId;
    protected UUID techniqueId;
    protected String token;

    @BeforeEach
    @Transactional
    void loadReferentials() {
        this.waterEntityId = referentialDao.listWaterEntities().iterator().next().getId();
        this.speciesId = referentialDao.listBuiltInSpecies().iterator().next().getId();
        this.techniqueId = referentialDao.listBuiltInTechniques().iterator().next().getId();
    }

    @BeforeEach
    void login() {
        this.token = login("thimel@codelutin.com", "sispea");
    }

    /** Sortie d'hier de 08:00 à 16:00 (8 h). */
    private TripBean eightHourTrip(TripMode mode, CatchBean... catchs) {
        TripBean trip = new TripBean();
        trip.id = "paused-trip";
        trip.date = YESTERDAY;
        trip.startedAt = "08:00:00";
        trip.endDate = Optional.of(YESTERDAY);
        trip.finishedAt = "16:00:00";
        trip.waterEntityId = waterEntityId;
        trip.name = "Sortie avec pause";
        trip.type = TripType.Border;
        trip.mode = mode;
        trip.speciesIds = ImmutableSet.of(speciesId);
        trip.techniqueIds = ImmutableSet.of(techniqueId);
        trip.catchs = List.of(catchs);
        return trip;
    }

    private static TripPauseBean pause(String beginTime, String endTime) {
        TripPauseBean pause = new TripPauseBean();
        pause.begin = DAY + "T" + beginTime;
        pause.end = DAY + "T" + endTime;
        return pause;
    }

    private CatchBean catchAt(String id, String caughtAt) {
        CatchBean aCatch = new CatchBean();
        aCatch.id = id;
        aCatch.speciesId = Optional.of(speciesId.toString());
        aCatch.techniqueId = techniqueId;
        aCatch.keep = false;
        aCatch.size = Optional.of(30);
        aCatch.caughtOn = Optional.of(YESTERDAY);
        aCatch.caughtAt = Optional.of(caughtAt);
        return aCatch;
    }

    private ValidatableResponse post(TripBean trip) {
        return given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().post("/api/v1/trips")
                .then();
    }

    private UUID create(TripBean trip) {
        Map<String, String> replacements = post(trip).statusCode(201).extract().as(REPLACEMENTS);
        return UUID.fromString(replacements.get(trip.id));
    }

    @Transactional
    protected Trip getTrip(UUID tripId) {
        return tripsDao.getTrip(tripId);
    }

    private long exportedFishingSeconds(UUID tripId) {
        return DSL.using(dataSource, SQLDialect.POSTGRES).fetchOne(
                "SELECT DISTINCT EXTRACT(EPOCH FROM duree_de_peche_effective)::bigint AS seconds"
                        + " FROM catchs_pending_validation WHERE id_sortie = ?", tripId)
                .get("seconds", Long.class);
    }

    private void assertSevenHoursOfFishing(UUID tripId) {
        Assertions.assertEquals(60, getTrip(tripId).getPauseMinutes());
        Assertions.assertEquals(7 * 3600L, exportedFishingSeconds(tripId));
        given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips?pageNumber=0&pageSize=-1&desc=true")
                .then().statusCode(200)
                .body("elements.find { it.id == '" + tripId + "' }.durationInSeconds", equalTo(8 * 3600))
                .body("elements.find { it.id == '" + tripId + "' }.fishingDurationInSeconds", equalTo(7 * 3600));
    }

    @Test
    void liveTripWithAnHourOfPausesFishesSevenHours() {
        TripBean trip = eightHourTrip(TripMode.Live, catchAt("before-lunch", "11:30"), catchAt("after-lunch", "13:30"));
        trip.pauses = Optional.of(List.of(pause("12:00:20", "12:45:20"), pause("15:00:00", "15:15:00")));

        UUID tripId = create(trip);

        assertSevenHoursOfFishing(tripId);
        given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips/" + tripId)
                .then().statusCode(200)
                .body("pauseMinutes", equalTo(60))
                .body("pauses.size()", equalTo(2))
                .body("pauses[0].begin", equalTo(DAY + "T12:00:20"))
                .body("pauses[1].end", equalTo(DAY + "T15:15:00"));
    }

    @Test
    void afterwardsTripWithAnHourOfPauseFishesSevenHours() {
        TripBean trip = eightHourTrip(TripMode.Afterwards, catchAt("any-time", "12:30"));
        trip.pauseMinutes = Optional.of(60);

        assertSevenHoursOfFishing(create(trip));
    }

    @Test
    void catchDuringAPauseIsRefused() {
        TripBean trip = eightHourTrip(TripMode.Live, catchAt("during-lunch", "12:30"));
        trip.pauses = Optional.of(List.of(pause("12:00:20", "13:00:00")));

        post(trip).statusCode(400)
                .body("error", startsWith(TripTimestamps.CATCH_DURING_PAUSE));
    }

    @Test
    void catchsAtThePauseAndResumeMinutesAreAccepted() {
        TripBean trip = eightHourTrip(TripMode.Live, catchAt("pause-minute", "12:00"), catchAt("resume-minute", "13:00"));
        trip.pauses = Optional.of(List.of(pause("12:00:20", "13:00:40")));

        post(trip).statusCode(201);
    }

    @Test
    void pauseOutsideTheTripIsRefused() {
        TripBean trip = eightHourTrip(TripMode.Live);
        trip.pauses = Optional.of(List.of(pause("15:30:00", "16:30:00")));

        post(trip).statusCode(400).body("error", equalTo(TripTimestamps.PAUSE_OUT_OF_TRIP));
    }

    @Test
    void overlappingPausesAreRefused() {
        TripBean trip = eightHourTrip(TripMode.Live);
        trip.pauses = Optional.of(List.of(pause("10:00:00", "11:00:00"), pause("10:30:00", "11:30:00")));

        post(trip).statusCode(400).body("error", equalTo(TripTimestamps.PAUSES_OVERLAP));
    }

    @Test
    void pauseDurationCoveringTheWholeTripIsRefused() {
        TripBean trip = eightHourTrip(TripMode.Afterwards);
        trip.pauseMinutes = Optional.of(8 * 60);

        post(trip).statusCode(400).body("error", equalTo(TripTimestamps.PAUSE_NOT_SHORTER_THAN_TRIP));
    }

    @Test
    void updateFromALegacyAppKeepsTheStoredPauses() {
        TripBean trip = eightHourTrip(TripMode.Live);
        trip.pauses = Optional.of(List.of(pause("12:00:00", "13:00:00")));
        UUID tripId = create(trip);

        TripBean legacyUpdate = eightHourTrip(TripMode.Live, catchAt("during-lunch", "12:30"));
        legacyUpdate.id = tripId.toString();
        given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(legacyUpdate)
                .when().put("/api/v1/trips/" + tripId)
                .then().statusCode(400)
                .body("error", startsWith(TripTimestamps.CATCH_DURING_PAUSE));

        legacyUpdate.catchs = List.of(catchAt("after-lunch", "13:30"));
        given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(legacyUpdate)
                .when().put("/api/v1/trips/" + tripId)
                .then().statusCode(200);
        Assertions.assertEquals(60, getTrip(tripId).getPauseMinutes());
    }
}
