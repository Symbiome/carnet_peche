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

import fr.inrae.fishola.database.CatchsDao;
import fr.inrae.fishola.database.TripsDao;
import fr.inrae.fishola.entities.enums.DeviceType;
import fr.inrae.fishola.entities.enums.Maillage;
import fr.inrae.fishola.entities.enums.TripMode;
import fr.inrae.fishola.entities.enums.TripType;
import fr.inrae.fishola.entities.tables.pojos.Catch;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.JwtHelper;
import io.agroal.api.AgroalDataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.time.LocalDateTime;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.everyItem;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.nullValue;

/**
 * Sorties bredouilles dans l'onglet « Base de données » et dans l'export CSV (#373) :
 * une ligne par sortie sans prise, colonne {@code bredouille} à « oui » et nombre de
 * poissons à 0, quelle que soit l'origine de la donnée. Les sorties saisies dans l'app
 * pêcheur restent sous embargo pendant 7 jours.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SkunkTripExportTest {

    private static final String SESSION_PREFIX = "SKUNK-EXPORT-";
    private static final String EXPORT_URL = "/api/v1/trips/export/0/date_de_la_sortie/desc?code_session=" + SESSION_PREFIX;

    @Inject
    JwtHelper jwtHelper;

    @Inject
    AgroalDataSource dataSource;

    @Inject
    TripsDao tripsDao;

    @Inject
    CatchsDao catchsDao;

    private final UUID nationalAdminId = UUID.randomUUID();
    private String nationalToken;

    private UUID anglerSkunkTripId;
    private UUID surveySkunkTripId;
    private UUID carnetSkunkTripId;
    private UUID recentAnglerSkunkTripId;

    @BeforeAll
    @Transactional
    void seed() {
        var ctx = DSL.using(dataSource, SQLDialect.POSTGRES);
        ctx.execute("INSERT INTO fishola_admin (id, email, password, created_on, can_create_admin, is_national_admin, is_operator) "
                + "VALUES (?, ?, ?, now(), true, true, false)", nationalAdminId, "skunk-export-national@carnet-peche.test", "x");

        UUID speciesId = ctx.fetchOne("SELECT id FROM species LIMIT 1").get("id", UUID.class);
        UUID techniqueId = ctx.fetchOne("SELECT id FROM technique LIMIT 1").get("id", UUID.class);
        UUID annecyId = ctx.fetchOne("SELECT id FROM water_entity WHERE name = 'Annecy'").get("id", UUID.class);

        anglerSkunkTripId = createTrip("PECHEUR", "saisie_pecheur", annecyId, 30);
        surveySkunkTripId = createTrip("ENQUETE", "enquete", annecyId, 1);
        carnetSkunkTripId = createTrip("CARNET", "carnet_volontaire", annecyId, 1);
        recentAnglerSkunkTripId = createTrip("PECHEUR-RECENT", "saisie_pecheur", annecyId, 1);
        UUID tripWithCatches = createTrip("AVEC-PRISES", "saisie_pecheur", annecyId, 30);
        createCatch(tripWithCatches, speciesId, techniqueId);
        createCatch(tripWithCatches, speciesId, techniqueId);

        ManagedContext requestContext = Arc.container().requestContext();
        requestContext.activate();
        try {
            nationalToken = jwtHelper.createAdminToken(nationalAdminId);
        } finally {
            requestContext.deactivate();
        }
    }

    /**
     * Crée une sortie sans prise, saisie il y a {@code daysAgo} jours.
     */
    private UUID createTrip(String suffix, String collectionMethod, UUID waterEntityId, int daysAgo) {
        LocalDateTime createdOn = LocalDateTime.now().minusDays(daysAgo);
        Trip trip = new Trip();
        trip.setCreatedOn(createdOn);
        trip.setBeginTimestamp(createdOn.minusHours(3));
        trip.setEndTimestamp(createdOn);
        trip.setWaterEntityId(waterEntityId);
        trip.setName(SESSION_PREFIX + suffix);
        trip.setType(TripType.Border);
        trip.setHidden(false);
        trip.setMode(TripMode.Afterwards);
        trip.setSource(DeviceType.web);
        UUID tripId = tripsDao.create(trip);
        DSL.using(dataSource, SQLDialect.POSTGRES).execute(
                "UPDATE trip SET collection_method = ?::collection_method, session_code = ? WHERE id = ?",
                collectionMethod, SESSION_PREFIX + suffix, tripId);
        return tripId;
    }

    /**
     * Ajoute une prise à la sortie.
     */
    private void createCatch(UUID tripId, UUID speciesId, UUID techniqueId) {
        LocalDateTime caughtOn = LocalDateTime.now().minusDays(30);
        Catch aCatch = new Catch();
        aCatch.setTripId(tripId);
        aCatch.setCreatedOn(caughtOn);
        aCatch.setCatchTimestamp(caughtOn);
        aCatch.setSpeciesId(speciesId);
        aCatch.setTechniqueId(techniqueId);
        aCatch.setSize(25);
        aCatch.setWeight(200);
        aCatch.setKept(true);
        aCatch.setMaillee(Maillage.NON_DEFINI);
        catchsDao.create(aCatch);
    }

    @AfterAll
    @Transactional
    void cleanup() {
        var ctx = DSL.using(dataSource, SQLDialect.POSTGRES);
        ctx.execute("DELETE FROM catch WHERE trip_id IN (SELECT id FROM trip WHERE name LIKE '" + SESSION_PREFIX + "%')");
        ctx.execute("DELETE FROM trip WHERE name LIKE '" + SESSION_PREFIX + "%'");
        ctx.execute("DELETE FROM fishola_admin WHERE id = ?", nationalAdminId);
    }

    @Test
    void listsSkunkTripsOfEveryOriginOutsideTheEmbargo() {
        given()
                .cookie(AbstractCarnetResource.ADMIN_AUTHENTICATION_COOKIE_NAME, nationalToken)
                .when().get(EXPORT_URL)
                .then().statusCode(200)
                .body("total", is(5))
                .body("totalTrips", is(4));
    }

    @Test
    void skunkFilterKeepsOnlySkunkTripsWithZeroFish() {
        given()
                .cookie(AbstractCarnetResource.ADMIN_AUTHENTICATION_COOKIE_NAME, nationalToken)
                .when().get(EXPORT_URL + "&bredouille=oui")
                .then().statusCode(200)
                .body("total", is(3))
                .body("totalTrips", is(3))
                .body("elements.bredouille", everyItem(is("oui")))
                .body("elements.nombreDePoissons", everyItem(is(0)))
                .body("elements.catchId", everyItem(nullValue()));
    }

    @Test
    void skunkFilterCanHideSkunkTrips() {
        given()
                .cookie(AbstractCarnetResource.ADMIN_AUTHENTICATION_COOKIE_NAME, nationalToken)
                .when().get(EXPORT_URL + "&bredouille=non")
                .then().statusCode(200)
                .body("total", is(2))
                .body("totalTrips", is(1))
                .body("elements.bredouille", everyItem(is("non")));
    }

    @Test
    void csvExportContainsSkunkTripsOutsideTheEmbargo() {
        given()
                .cookie(AbstractCarnetResource.ADMIN_AUTHENTICATION_COOKIE_NAME, nationalToken)
                .when().get("/api/v1/trips/export")
                .then().statusCode(200)
                .body(containsString(anglerSkunkTripId.toString()))
                .body(containsString(surveySkunkTripId.toString()))
                .body(containsString(carnetSkunkTripId.toString()))
                .body(not(containsString(recentAnglerSkunkTripId.toString())));
    }
}
