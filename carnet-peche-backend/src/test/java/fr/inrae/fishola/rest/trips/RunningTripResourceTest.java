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
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;

/**
 * Sortie en cours sauvegardée sur le serveur (#378) : retrouvée après un
 * stockage local vidé, supprimée à la validation de la sortie ou à son abandon.
 */
@QuarkusTest
class RunningTripResourceTest extends AbstractCarnetTest {

    private static final String RUNNING_TRIP_URL = "/api/v1/running-trip";

    @Inject
    protected ReferentialDao referentialDao;

    protected UUID speciesId;
    protected UUID techniqueId;
    protected UUID waterEntityId;
    protected String token;

    @BeforeEach
    @Transactional
    void loadReferentialsAndLogin() {
        this.speciesId = referentialDao.listBuiltInSpecies().iterator().next().getId();
        this.techniqueId = referentialDao.listBuiltInTechniques().iterator().next().getId();
        this.waterEntityId = referentialDao.listWaterEntities().iterator().next().getId();
        this.token = login("thimel@codelutin.com", "sispea");
    }

    @AfterEach
    void forgetRunningTrips() {
        authenticated().when().delete(RUNNING_TRIP_URL + "/draft-a");
        authenticated().when().delete(RUNNING_TRIP_URL + "/draft-b");
    }

    private RequestSpecification authenticated() {
        return given()
                .contentType(MediaType.APPLICATION_JSON)
                .cookie(AbstractCarnetResource.USER_AUTHENTICATION_COOKIE_NAME, token);
    }

    private Map<String, Object> draft(String draftId, int catchCount) {
        List<Map<String, Object>> catchs = new ArrayList<>();
        for (int i = 0; i < catchCount; i++) {
            catchs.add(Map.of("id", "catch-" + i, "speciesId", speciesId.toString(), "size", 30 + i));
        }
        Map<String, Object> content = Map.of(
                "id", "running", "mode", "Live", "name", "Sortie en direct",
                "runningDraftId", draftId, "catchs", catchs);
        return Map.of("draftId", draftId, "content", content);
    }

    private void save(Map<String, Object> draft) {
        authenticated().body(draft).when().put(RUNNING_TRIP_URL).then().statusCode(204);
    }

    @Test
    void noRunningTripAnswersNoContent() {
        authenticated().when().get(RUNNING_TRIP_URL).then().statusCode(204);
    }

    @Test
    void lastSavedRunningTripIsReturnedWithItsCatches() {
        save(draft("draft-a", 1));
        save(draft("draft-a", 2));

        authenticated().when().get(RUNNING_TRIP_URL)
                .then().statusCode(200)
                .body("draftId", equalTo("draft-a"))
                .body("content.mode", equalTo("Live"))
                .body("content.catchs", hasSize(2))
                .body("content.catchs[1].size", equalTo(31));
    }

    @Test
    void abandoningAnOlderRunningTripKeepsTheNewerOne() {
        save(draft("draft-b", 0));

        authenticated().when().delete(RUNNING_TRIP_URL + "/draft-a").then().statusCode(204);
        authenticated().when().get(RUNNING_TRIP_URL).then().statusCode(200).body("draftId", equalTo("draft-b"));

        authenticated().when().delete(RUNNING_TRIP_URL + "/draft-b").then().statusCode(204);
        authenticated().when().get(RUNNING_TRIP_URL).then().statusCode(204);
    }

    @Test
    void creatingTheTripDeletesItsRunningTrip() {
        save(draft("draft-a", 1));

        authenticated().body(finishedTrip("draft-a")).when().post("/api/v1/trips").then().statusCode(201);

        authenticated().when().get(RUNNING_TRIP_URL).then().statusCode(204);
    }

    @Test
    void runningTripRequiresAuthentication() {
        given().when().get(RUNNING_TRIP_URL).then().statusCode(401);
    }

    @Test
    void runningTripWithoutDraftIdIsRejected() {
        authenticated().body(Map.of("content", Map.of("id", "running")))
                .when().put(RUNNING_TRIP_URL).then().statusCode(400);
    }

    /** Sortie en direct terminée, envoyée à la validation avec l'identifiant de sa sortie en cours. */
    private TripBean finishedTrip(String draftId) {
        TripBean trip = new TripBean();
        trip.id = "running-trip-finished";
        trip.date = LocalDate.now().minusDays(1);
        trip.startedAt = "08:00:00";
        trip.finishedAt = "10:00:00";
        trip.waterEntityId = waterEntityId;
        trip.name = "Sortie en direct";
        trip.type = TripType.Border;
        trip.mode = TripMode.Live;
        trip.speciesIds = ImmutableSet.of(speciesId);
        trip.techniqueIds = ImmutableSet.of(techniqueId);
        trip.catchs = List.of();
        trip.runningDraftId = Optional.of(draftId);
        return trip;
    }
}
