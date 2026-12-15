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
import fr.inrae.fishola.entities.tables.pojos.WaterEntity;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.AbstractCarnetTest;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.common.mapper.TypeRef;
import io.restassured.response.ValidatableResponse;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.everyItem;
import static org.hamcrest.CoreMatchers.hasItem;
import static org.hamcrest.CoreMatchers.hasItems;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.Matchers.equalTo;

/**
 * Filtres de « Mes sorties » avant un export PDF (#416) : liste restreinte à un site pêché
 * ou à une année, et valeurs proposées dans les filtres.
 */
@QuarkusTest
class MyTripsFiltersTest extends AbstractCarnetTest {

    private static final TypeRef<Map<String, String>> REPLACEMENTS = new TypeRef<>() {};

    @Inject
    protected ReferentialDao referentialDao;

    protected WaterEntity firstSpot;
    protected WaterEntity secondSpot;
    protected UUID speciesId;
    protected UUID techniqueId;
    protected String token;

    @BeforeEach
    @Transactional
    void loadReferentials() {
        Iterator<WaterEntity> waterEntities = referentialDao.listWaterEntities().iterator();
        this.firstSpot = waterEntities.next();
        this.secondSpot = waterEntities.next();
        this.speciesId = referentialDao.listBuiltInSpecies().iterator().next().getId();
        this.techniqueId = referentialDao.listBuiltInTechniques().iterator().next().getId();
    }

    @BeforeEach
    void login() {
        this.token = login("thimel@codelutin.com", "sispea");
    }

    private UUID createTrip(String localId, WaterEntity spot, LocalDate day) {
        TripBean trip = new TripBean();
        trip.id = localId;
        trip.date = day;
        trip.startedAt = "08:00:00";
        trip.endDate = Optional.of(day);
        trip.finishedAt = "10:00:00";
        trip.waterEntityId = spot.getId();
        trip.name = "Sortie filtrée " + localId;
        trip.type = TripType.Border;
        trip.mode = TripMode.Afterwards;
        trip.speciesIds = ImmutableSet.of(speciesId);
        trip.techniqueIds = ImmutableSet.of(techniqueId);
        trip.catchs = List.of();
        Map<String, String> replacements = given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .body(trip)
                .when().post("/api/v1/trips")
                .then().statusCode(201)
                .extract().as(REPLACEMENTS);
        return UUID.fromString(replacements.get(localId));
    }

    private ValidatableResponse listMyTrips(String filter) {
        return given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips?pageNumber=0&pageSize=-1&desc=true" + filter)
                .then().statusCode(200);
    }

    @Test
    void spotFilterKeepsOnlyTheTripsOfThatSpot() {
        UUID onFirstSpot = createTrip("first-spot", firstSpot, LocalDate.of(2019, 6, 1));
        UUID onSecondSpot = createTrip("second-spot", secondSpot, LocalDate.of(2019, 6, 2));

        listMyTrips("&waterEntityId=" + firstSpot.getId())
                .body("elements.id", hasItem(onFirstSpot.toString()))
                .body("elements.id", not(hasItem(onSecondSpot.toString())))
                .body("elements.waterEntityId", everyItem(equalTo(firstSpot.getId().toString())));
    }

    @Test
    void yearFilterKeepsOnlyTheTripsOfThatYear() {
        UUID in2018 = createTrip("in-2018", firstSpot, LocalDate.of(2018, 5, 1));
        UUID in2017 = createTrip("in-2017", firstSpot, LocalDate.of(2017, 5, 1));

        listMyTrips("&year=2018")
                .body("elements.id", hasItem(in2018.toString()))
                .body("elements.id", not(hasItem(in2017.toString())))
                .body("elements.collect { it.date[0] }", everyItem(equalTo(2018)));
    }

    @Test
    void filtersProposeTheSpotsAndYearsOfMyTrips() {
        createTrip("filters-first", firstSpot, LocalDate.of(2016, 4, 1));
        createTrip("filters-second", secondSpot, LocalDate.of(2015, 4, 1));

        List<Integer> years = given()
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token)
                .when().get("/api/v1/trips/filters")
                .then().statusCode(200)
                .body("spots.id", hasItems(firstSpot.getId().toString(), secondSpot.getId().toString()))
                .body("spots.find { it.id == '" + firstSpot.getId() + "' }.name", equalTo(firstSpot.getName()))
                .body("years", hasItems(2016, 2015))
                .extract().jsonPath().getList("years", Integer.class);
        Assertions.assertTrue(years.indexOf(2016) < years.indexOf(2015), "années de la plus récente à la plus ancienne");
    }
}
