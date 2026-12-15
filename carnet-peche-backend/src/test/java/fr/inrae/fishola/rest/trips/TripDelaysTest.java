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
import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.common.mapper.TypeRef;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.CoreMatchers.nullValue;

/**
 * Délais laissés au pêcheur sur ses sorties : modification pendant un an,
 * suppression pendant 30 jours ; horodatage de la dernière modification et
 * visibilité immédiate dans la vue d'export du back-office.
 */
@QuarkusTest
class TripDelaysTest extends AbstractCarnetTest {

    private static final LocalDate YESTERDAY = LocalDate.now().minusDays(1);
    private static final TypeRef<Map<String, String>> REPLACEMENTS = new TypeRef<>() {};

    @Inject
    protected ReferentialDao referentialDao;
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

    private TripBean yesterdayTrip(String name) {
        TripBean trip = new TripBean();
        trip.id = "delay-trip";
        trip.date = YESTERDAY;
        trip.startedAt = "08:00:00";
        trip.endDate = Optional.of(YESTERDAY);
        trip.finishedAt = "12:00:00";
        trip.waterEntityId = waterEntityId;
        trip.name = name;
        trip.type = TripType.Border;
        trip.mode = TripMode.Afterwards;
        trip.speciesIds = ImmutableSet.of(speciesId);
        trip.techniqueIds = ImmutableSet.of(techniqueId);
        trip.catchs = List.of(aCatch());
        return trip;
    }

    private CatchBean aCatch() {
        CatchBean aCatch = new CatchBean();
        aCatch.id = "delay-catch";
        aCatch.speciesId = Optional.of(speciesId.toString());
        aCatch.techniqueId = techniqueId;
        aCatch.keep = false;
        aCatch.size = Optional.of(30);
        aCatch.caughtOn = Optional.of(YESTERDAY);
        aCatch.caughtAt = Optional.of("10:00");
        return aCatch;
    }

    private UUID create(TripBean trip) {
        Map<String, String> replacements = given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().post("/api/v1/trips")
                .then().statusCode(201)
                .extract().as(REPLACEMENTS);
        return UUID.fromString(replacements.get(trip.id));
    }

    private int update(UUID tripId, TripBean trip) {
        trip.id = tripId.toString();
        trip.catchs = List.of();
        return given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().put("/api/v1/trips/" + tripId)
                .then().extract().statusCode();
    }

    private int delete(UUID tripId) {
        return given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().delete("/api/v1/trips/" + tripId)
                .then().extract().statusCode();
    }

    private DSLContext sql() {
        return DSL.using(dataSource, SQLDialect.POSTGRES);
    }

    private void ageTrip(UUID tripId, int days) {
        sql().execute("UPDATE trip SET created_on = created_on - make_interval(days => ?) WHERE id = ?", days, tripId);
    }

    private LocalDateTime updatedOn(UUID tripId) {
        return sql().fetchOne("SELECT updated_on FROM trip WHERE id = ?", tripId).get(0, LocalDateTime.class);
    }

    @Test
    void tripOfTwoMonthsCanBeModifiedButNotDeleted() {
        UUID tripId = create(yesterdayTrip("Sortie de deux mois"));
        ageTrip(tripId, 60);

        given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips/" + tripId)
                .then().statusCode(200)
                .body("modifiableUntil", notNullValue())
                .body("deletableUntil", nullValue());
        Assertions.assertEquals(200, update(tripId, yesterdayTrip("Renommée")));
        Assertions.assertEquals(403, delete(tripId));
        Assertions.assertEquals(1, sql().fetchCount(DSL.table("trip"), DSL.field("id").eq(tripId)));
    }

    @Test
    void tripOfMoreThanAYearIsReadOnly() {
        UUID tripId = create(yesterdayTrip("Sortie de l'an dernier"));
        ageTrip(tripId, 366);

        Assertions.assertEquals(403, update(tripId, yesterdayTrip("Trop tard")));
        Assertions.assertEquals(403, delete(tripId));
    }

    @Test
    void recentTripIsDeletedWithItsCatches() {
        UUID tripId = create(yesterdayTrip("Sortie récente"));
        ageTrip(tripId, 29);

        given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips?pageNumber=0&pageSize=-1&desc=true")
                .then().statusCode(200)
                .body("elements.find { it.id == '" + tripId + "' }.deletable", equalTo(true));
        Assertions.assertEquals(204, delete(tripId));
        Assertions.assertEquals(0, sql().fetchCount(DSL.table("trip"), DSL.field("id").eq(tripId)));
    }

    @Test
    void bulkDeletionDeletesNothingWhenOneTripIsTooOld() {
        UUID recentTripId = create(yesterdayTrip("Récente"));
        UUID oldTripId = create(yesterdayTrip("Ancienne"));
        ageTrip(oldTripId, 31);

        given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(List.of(recentTripId, oldTripId))
                .when().delete("/api/v1/trips")
                .then().statusCode(403);
        Assertions.assertEquals(2, sql().fetchCount(DSL.table("trip"), DSL.field("id").in(recentTripId, oldTripId)));
    }

    @Test
    void anglerTripIsExportedAtOnceWithItsLastModification() {
        sql().execute("UPDATE fishola_user SET exclude_from_exports = false WHERE email = 'thimel@codelutin.com'");
        UUID tripId = create(yesterdayTrip("Visible tout de suite"));
        LocalDateTime createdUpdatedOn = updatedOn(tripId);
        Assertions.assertEquals(1, sql().fetchCount(DSL.table("catchs_openadom_export"),
                DSL.field("id_sortie").eq(tripId)));

        sql().execute("UPDATE catch SET size = 35 WHERE trip_id = ?", tripId);
        LocalDateTime afterCatchEdit = updatedOn(tripId);
        Assertions.assertTrue(afterCatchEdit.isAfter(createdUpdatedOn));
        Assertions.assertEquals(afterCatchEdit, sql().fetchOne(
                "SELECT DISTINCT derniere_modification FROM catchs_openadom_export WHERE id_sortie = ?", tripId)
                .get(0, LocalDateTime.class));

        sql().execute("UPDATE trip SET name = name WHERE id = ?", tripId);
        Assertions.assertEquals(afterCatchEdit, updatedOn(tripId));
    }
}
