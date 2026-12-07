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
import fr.inrae.fishola.entities.enums.TripMode;
import fr.inrae.fishola.entities.enums.TripType;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.AbstractCarnetTest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.path.json.JsonPath;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
/**
 * Points de début et de fin déplacés sur la carte d'une sortie déjà enregistrée
 * (#380) : la mise à jour de la sortie les enregistre, et garde ceux qui ne sont
 * pas envoyés.
 */
@QuarkusTest
class TripPositionsUpdateTest extends AbstractCarnetTest {

    private static final double PRECISION = 1e-5;

    @Inject
    protected ReferentialDao referentialDao;

    protected UUID speciesId;
    protected UUID techniqueId;
    protected UUID waterEntityId;
    protected String token;

    @BeforeEach
    @Transactional
    void loadReferentials() {
        this.speciesId = referentialDao.listBuiltInSpecies().iterator().next().getId();
        this.techniqueId = referentialDao.listBuiltInTechniques().iterator().next().getId();
        this.waterEntityId = referentialDao.listWaterEntities().iterator().next().getId();
        this.token = login("thimel@codelutin.com", "sispea");
    }

    /** Sortie de la veille, avec des points de début et de fin. */
    private TripBean trip(String id) {
        TripBean trip = new TripBean();
        trip.id = id;
        trip.date = LocalDate.now().minusDays(1);
        trip.startedAt = "08:00";
        trip.finishedAt = "10:00";
        trip.waterEntityId = waterEntityId;
        trip.name = "Points déplacés";
        trip.type = TripType.Border;
        trip.mode = TripMode.Afterwards;
        trip.speciesIds = ImmutableSet.of(speciesId);
        trip.techniqueIds = ImmutableSet.of(techniqueId);
        trip.catchs = List.of();
        trip.beginLatitude = Optional.of(45.86);
        trip.beginLongitude = Optional.of(6.17);
        trip.endLatitude = Optional.of(45.87);
        trip.endLongitude = Optional.of(6.18);
        return trip;
    }

    private UUID create() {
        TripBean trip = trip("positions-trip");
        String tripId = given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().post("/api/v1/trips")
                .then().statusCode(201)
                .extract().path(trip.id);
        return UUID.fromString(tripId);
    }

    private void update(TripBean trip) {
        given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().put("/api/v1/trips/" + trip.id)
                .then().statusCode(200);
    }

    private JsonPath get(UUID tripId) {
        return given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips/" + tripId)
                .then().statusCode(200)
                .extract().jsonPath();
    }

    private static void assertPosition(JsonPath trip, String field, double expected) {
        Assertions.assertEquals(expected, trip.getDouble(field), PRECISION, field);
    }

    @Test
    void movedBeginAndEndPositionsAreSaved() {
        UUID tripId = create();
        TripBean moved = trip(tripId.toString());
        moved.beginLatitude = Optional.of(45.80);
        moved.beginLongitude = Optional.of(6.20);
        moved.endLatitude = Optional.of(45.82);
        moved.endLongitude = Optional.of(6.22);

        update(moved);

        JsonPath saved = get(tripId);
        assertPosition(saved, "beginLatitude", 45.80);
        assertPosition(saved, "beginLongitude", 6.20);
        assertPosition(saved, "endLatitude", 45.82);
        assertPosition(saved, "endLongitude", 6.22);
    }

    @Test
    void positionsMissingFromTheUpdateAreKept() {
        UUID tripId = create();
        TripBean withoutPositions = trip(tripId.toString());
        withoutPositions.beginLatitude = Optional.empty();
        withoutPositions.beginLongitude = Optional.empty();
        withoutPositions.endLatitude = Optional.empty();
        withoutPositions.endLongitude = Optional.empty();

        update(withoutPositions);

        JsonPath saved = get(tripId);
        assertPosition(saved, "beginLatitude", 45.86);
        assertPosition(saved, "endLongitude", 6.18);
    }
}
