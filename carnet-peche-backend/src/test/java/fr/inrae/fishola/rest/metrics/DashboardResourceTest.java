package fr.inrae.fishola.rest.metrics;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2023 INRAE - UMR CARRTEL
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
import com.google.common.collect.Lists;
import fr.inrae.fishola.CarnetConfiguration;
import fr.inrae.fishola.database.CatchsDao;
import fr.inrae.fishola.database.DashboardDao;
import fr.inrae.fishola.database.ReferentialDao;
import fr.inrae.fishola.database.TripsDao;
import fr.inrae.fishola.database.UsersDao;
import fr.inrae.fishola.entities.enums.DeviceType;
import fr.inrae.fishola.entities.enums.Maillage;
import fr.inrae.fishola.entities.enums.TripMode;
import fr.inrae.fishola.entities.enums.TripType;
import fr.inrae.fishola.entities.tables.pojos.Catch;
import fr.inrae.fishola.entities.tables.pojos.FisholaUser;
import fr.inrae.fishola.entities.tables.pojos.WaterEntity;
import fr.inrae.fishola.entities.tables.pojos.Species;
import fr.inrae.fishola.entities.tables.pojos.Technique;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.entities.tables.pojos.Weather;
import fr.inrae.fishola.rest.AbstractCarnetTest;
import fr.inrae.fishola.rest.dashboard.Dashboard;
import fr.inrae.fishola.rest.dashboard.GlobalDashboard;
import io.agroal.api.AgroalDataSource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.jboss.logging.Logger;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.time.Month;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;

@QuarkusTest
class DashboardResourceTest  extends AbstractCarnetTest {
    @Inject
    protected ReferentialDao referentialDao;
    @Inject
    protected TripsDao tripsDao;
    @Inject
    protected CatchsDao catchsDao;
    @Inject
    protected UsersDao usersDao;
    @Inject
    protected DashboardDao dashboardDao;
    @Inject
    protected CarnetConfiguration config;
    @Inject
    protected Logger log;
    @Inject
    protected AgroalDataSource dataSource;

    protected List<WaterEntity> waterEntities;
    protected List<Species> species;
    protected List<Technique> techniques;
    protected List<Weather> weathers;
    protected String token;
    protected UUID userId;

    @BeforeEach
    @Transactional
    void loadReferentials() {
        this.waterEntities = referentialDao.listWaterEntities();
        this.species = referentialDao.listBuiltInSpecies();
        this.techniques = referentialDao.listBuiltInTechniques();
        this.weathers = referentialDao.listWeathers();
    }

    @BeforeEach
    @Transactional
    void login() {
        this.token = login("thimel@codelutin.com", "sispea");
        FisholaUser user = this.usersDao.findByEmail("thimel@codelutin.com").get();
        this.userId = user.getId();
        user.setExcludeFromExports(false);
        this.usersDao.updateUser(user);
    }

    @AfterEach
    @Transactional
    void teardown() {
        FisholaUser user = this.usersDao.findById(this.userId).get();
        user.setExcludeFromExports(true);
        this.usersDao.updateUser(user);
    }

    @Test
    @Transactional
    void testDefaultPersonalDashboard() {
        // Goal : Ensure that personal dashboards defaults to "all waterEntities" and "current year"
        Dashboard initialDashboard = this.getPersonalDashboard();

        // Add a trip for previous year
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        // Should not impact default dashboard
        comparePersonalDashboards(initialDashboard, this.getPersonalDashboard(), 0);


        // add a trip for current year
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        // Should impact default dahsboard
        comparePersonalDashboards(initialDashboard, this.getPersonalDashboard(), 1);
    }

    @Test
    @Transactional
   void testPersonalDashboardForYear() {
        // Goal : make sure that year selections for personnal dashboard works as expected
        Dashboard initialDashboardForCurrentYear = this.getPersonalDashboardForYear(LocalDateTime.now().getYear());
        Dashboard initialDashboardForLastYear = this.getPersonalDashboardForYear(LocalDateTime.now().getYear() - 1);

        // Add 2 trips for previous year
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        // Should not impact currentYear dashboard but previousYear one
        comparePersonalDashboards(initialDashboardForCurrentYear, this.getPersonalDashboardForYear(LocalDateTime.now().getYear()), 0);
        comparePersonalDashboards(initialDashboardForLastYear, this.getPersonalDashboardForYear(LocalDateTime.now().getYear() - 1), 2);
        initialDashboardForLastYear = this.getPersonalDashboardForYear(LocalDateTime.now().getYear() - 1);


        // Add 2 trips for current year
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        // Should impact currentYear dashboard but not previousYear one
        comparePersonalDashboards(initialDashboardForCurrentYear, this.getPersonalDashboardForYear(LocalDateTime.now().getYear()), 2);
        comparePersonalDashboards(initialDashboardForLastYear, this.getPersonalDashboardForYear(LocalDateTime.now().getYear() - 1), 0);
    }

    @Test
    @Transactional
    void testPersonalDashboardForWaterEntity() {
        // Goal : make sure that waterEntity selections for personnal dashboard works as expected
        UUID waterEntityId1 = this.waterEntities.get(1).getId();
        UUID waterEntityId2 = this.waterEntities.get(2).getId();
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);
        Dashboard initialDashboardForWaterEntity1 = this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1);
        Dashboard initialDashboardForWaterEntity2 = this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2);
        Dashboard initialDashboardForAllWaterEntities = this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear());
        Dashboard initialDashboardForWaterEntity1LastYear = this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId1);
        Dashboard initialDashboardForWaterEntity2LastYear = this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId2);
        Dashboard initialDashboardForAllWaterEntitiesLastYear = this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear());

        // Add 1 trip to waterEntity 1
        createTripWithCatch(waterEntityId1, LocalDateTime.now());
        // Should not impact waterEntity 2 dashboard but other ones
        comparePersonalDashboards(initialDashboardForWaterEntity1, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1), 1);
        comparePersonalDashboards(initialDashboardForAllWaterEntities, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear()), 1);
        comparePersonalDashboards(initialDashboardForWaterEntity2, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2), 0);
        initialDashboardForWaterEntity1 = this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1);
        initialDashboardForAllWaterEntities = this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear());

        // Add 1 trips to waterEntity 2 - last year
        createTripWithCatch(waterEntityId2, oneYearAgo);
        // For current year : should not be impacted
        comparePersonalDashboards(initialDashboardForWaterEntity1, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1), 0);
        comparePersonalDashboards(initialDashboardForWaterEntity2, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2), 0);
        comparePersonalDashboards(initialDashboardForAllWaterEntities, this.getPersonalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear()), 0);

        // For last year : Should not impact waterEntity 1 dashboard but other ones
        comparePersonalDashboards(initialDashboardForWaterEntity1LastYear, this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId1), 0);
        comparePersonalDashboards(initialDashboardForWaterEntity2LastYear, this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId2), 1);
        comparePersonalDashboards(initialDashboardForAllWaterEntitiesLastYear, this.getPersonalDashboardForWaterEntityAndYear(oneYearAgo.getYear()), 1);
    }

    @Test
    @Transactional
    void testDefaultGlobalDashboard() {
        // Goal : Ensure that Global dashboards defaults to "all waterEntities" and "current year"
        GlobalDashboard initialDashboard = this.getGlobalDashboard();

        // Add a trip for previous year
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        // Should not impact default dashboard
        compareGlobalDashboards(initialDashboard, this.getGlobalDashboard(), 0);


        // add a trip for current year
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        // Should impact default dashboard
        compareGlobalDashboards(initialDashboard, this.getGlobalDashboard(), 1);
    }

    @Test
    @Transactional
    void testGlobalDashboardForYear() {
        // Goal : make sure that year selections for global dashboard works as expected
        GlobalDashboard initialDashboardForCurrentYear = this.getGlobalDashboardForYear(LocalDateTime.now().getYear());
        GlobalDashboard initialDashboardForLastYear = this.getGlobalDashboardForYear(LocalDateTime.now().getYear() - 1);

        // Add 2 trips for previous year
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        createTripWithCatch(this.waterEntities.iterator().next().getId(), oneYearAgo);
        // Should not impact currentYear dashboard but previousYear one
        compareGlobalDashboards(initialDashboardForCurrentYear, this.getGlobalDashboardForYear(LocalDateTime.now().getYear()), 0);
        compareGlobalDashboards(initialDashboardForLastYear, this.getGlobalDashboardForYear(LocalDateTime.now().getYear() - 1), 2);
        initialDashboardForLastYear = this.getGlobalDashboardForYear(LocalDateTime.now().getYear() - 1);


        // Add 2 trips for current year
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        createTripWithCatch(this.waterEntities.iterator().next().getId(),  LocalDateTime.now());
        // Should impact currentYear dashboard but not previousYear one
        compareGlobalDashboards(initialDashboardForCurrentYear, this.getGlobalDashboardForYear(LocalDateTime.now().getYear()), 2);
        compareGlobalDashboards(initialDashboardForLastYear, this.getGlobalDashboardForYear(LocalDateTime.now().getYear() - 1), 0);
    }

    @Test
    @Transactional
    void testGlobalDashboardForWaterEntity() {
        // Goal : make sure that waterEntity selections for global dashboard works as expected
        UUID waterEntityId1 = this.waterEntities.get(0).getId();
        UUID waterEntityId2 = this.waterEntities.get(1).getId();
        LocalDateTime oneYearAgo = LocalDateTime.now().minusYears(1);

        GlobalDashboard initialDashboardForWaterEntity1 = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1);
        GlobalDashboard initialDashboardForWaterEntity2 = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2);
        GlobalDashboard initialDashboardForAllWaterEntities = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear());
        GlobalDashboard initialDashboardForWaterEntity1LastYear = this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId1);
        GlobalDashboard initialDashboardForWaterEntity2LastYear = this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId2);
        GlobalDashboard initialDashboardForAllWaterEntitiesLastYear = this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear());

        // Add 1 trip to waterEntity 1
        createTripWithCatch(waterEntityId1, LocalDateTime.now());
        // Should not impact waterEntity 2 dashboard but other ones
        compareGlobalDashboards(initialDashboardForWaterEntity2, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2), 0);
        compareGlobalDashboards(initialDashboardForWaterEntity1, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1), 1);
        compareGlobalDashboards(initialDashboardForAllWaterEntities, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear()), 1);
        initialDashboardForWaterEntity1 = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1);
        initialDashboardForWaterEntity2 = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2);
        initialDashboardForAllWaterEntities = this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear());

        // Add 1 trips to waterEntity 2 - last year
        createTripWithCatch(waterEntityId2, oneYearAgo);
        // For current year : should not be impacted
        compareGlobalDashboards(initialDashboardForWaterEntity1, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId1), 0);
        compareGlobalDashboards(initialDashboardForWaterEntity2, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear(), waterEntityId2), 0);
        compareGlobalDashboards(initialDashboardForAllWaterEntities, this.getGlobalDashboardForWaterEntityAndYear(LocalDateTime.now().getYear()), 0);

        // For last year : Should not impact waterEntity 1 dashboard but other ones
        compareGlobalDashboards(initialDashboardForWaterEntity1LastYear, this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId1), 0);
        compareGlobalDashboards(initialDashboardForWaterEntity2LastYear, this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear(), waterEntityId2), 1);
        compareGlobalDashboards(initialDashboardForAllWaterEntitiesLastYear, this.getGlobalDashboardForWaterEntityAndYear(oneYearAgo.getYear()), 1);
    }
    @Test
    @Transactional
    void testGlobalDashboardEndpointWithYearOnly() {
        // #277 : la page « Statistiques » ne filtre plus que par année, tous milieux confondus.
        int year = Year.now().getValue();
        Map<String, Integer> fromEndpoint = given()
                .queryParam("year", year)
                .when().get("/api/v1/global-dashboard")
                .then().statusCode(200)
                .extract().jsonPath().getMap("caughtSpeciesCount", String.class, Integer.class);

        Set<String> expectedSpecies = this.getGlobalDashboardForYear(year).caughtSpeciesCount().keySet().stream()
                .map(UUID::toString)
                .collect(Collectors.toSet());
        Assertions.assertEquals(expectedSpecies, fromEndpoint.keySet());

        // Le mobile envoie le paramètre vide quand aucun plan d'eau n'est choisi.
        given()
                .queryParam("year", year)
                .queryParam("waterEntity", "")
                .when().get("/api/v1/global-dashboard")
                .then().statusCode(200);
    }

    @Test
    @Transactional
    void testGlobalDashboardWithImportedCatchWithoutBoCorrection() {
        // #277 : sans filtre de milieu, les captures importées (ni espèce ni taille
        // corrigées) entrent dans les statistiques au lieu de faire échouer le calcul.
        int year = Year.now().getValue();
        UUID speciesId = this.species.get(0).getId();
        int before = this.getGlobalDashboardForYear(year).caughtSpeciesCount().getOrDefault(speciesId, 0);

        UUID catchId = createTripWithCatch(this.waterEntities.get(0).getId(), LocalDateTime.now());
        DSL.using(dataSource, SQLDialect.POSTGRES)
                .execute("UPDATE catch SET edited_species_id = NULL, edited_size = 0 WHERE id = ?", catchId);

        GlobalDashboard dashboard = this.getGlobalDashboardForYear(year);
        Assertions.assertEquals(before + 1, dashboard.caughtSpeciesCount().get(speciesId));
    }

    @Test
    @Transactional
    void testDashboardsCountBatchCatchesByQuantity() {
        // #369 : une capture saisie en lot compte pour sa quantité, pas pour une ligne.
        LocalDateTime tripDate = LocalDateTime.now().minusYears(3);
        int year = tripDate.getYear();
        UUID speciesId = firstSpeciesId();
        int personalBefore = speciesCount(this.getPersonalDashboardForYear(year), speciesId);
        int globalBefore = this.getGlobalDashboardForYear(year).caughtSpeciesCount().getOrDefault(speciesId, 0);

        UUID tripId = createTrip(this.waterEntities.get(0).getId(), tripDate.minusHours(4), tripDate, false);
        createCatch(tripId, tripDate, 6);
        createCatch(tripId, tripDate, 1);

        Dashboard personal = this.getPersonalDashboardForYear(year);
        Assertions.assertEquals(personalBefore + 7, speciesCount(personal, speciesId));
        Assertions.assertEquals(globalBefore + 7,
                this.getGlobalDashboardForYear(year).caughtSpeciesCount().get(speciesId));
        Assertions.assertEquals(7, personal.latestTripsCatchs().stream()
                .filter(trip -> trip.tripId().equals(tripId))
                .findFirst().orElseThrow()
                .catchsCount());
        int totalFish = personal.caughtSpeciesCount().values().stream().mapToInt(Integer::intValue).sum();
        Assertions.assertEquals(100d * (personalBefore + 7) / totalFish,
                personal.caughtSpeciesDistribution().get(speciesId), 1e-9);
    }

    @Test
    @Transactional
    void testTopCatchesLeaveOutBatchCatches() {
        // #377 : le poids d'un lot est un poids total, il ne figure pas parmi les plus belles prises.
        LocalDateTime tripDate = LocalDateTime.now().minusYears(4);
        UUID speciesId = firstSpeciesId();
        UUID tripId = createTrip(this.waterEntities.get(0).getId(), tripDate.minusHours(4), tripDate, false);
        UUID singleCatchId = createCatch(tripId, tripDate, speciesId, 30, 1);
        UUID batchCatchId = createCatch(tripId, tripDate, speciesId, 99, 12);

        Dashboard dashboard = this.getPersonalDashboardForYear(tripDate.getYear());
        List<String> topBySizeIds = dashboard.topBySize().get(speciesId).stream().map(c -> c.id).toList();
        List<String> topByWeightIds = dashboard.topByWeight().get(speciesId).stream().map(c -> c.id).toList();
        Assertions.assertTrue(topBySizeIds.contains(singleCatchId.toString()));
        Assertions.assertFalse(topBySizeIds.contains(batchCatchId.toString()));
        Assertions.assertTrue(topByWeightIds.contains(singleCatchId.toString()));
        Assertions.assertFalse(topByWeightIds.contains(batchCatchId.toString()));
    }

    @Test
    @Transactional
    void testPersonalDashboardIgnoresHiddenTrips() {
        // #369 : une sortie masquée ne compte pas dans les statistiques du pêcheur.
        LocalDateTime tripDate = LocalDateTime.now().minusYears(3);
        int year = tripDate.getYear();
        UUID speciesId = firstSpeciesId();
        int before = speciesCount(this.getPersonalDashboardForYear(year), speciesId);

        UUID tripId = createTrip(this.waterEntities.get(0).getId(), tripDate.minusHours(4), tripDate, true);
        createCatch(tripId, tripDate, 4);

        Assertions.assertEquals(before, speciesCount(this.getPersonalDashboardForYear(year), speciesId));
    }

    @Test
    @Transactional
    void testTripSpanningTwoYearsCountsInItsBeginYear() {
        // #369 : comme la liste des sorties, les statistiques rattachent une sortie
        // à l'année de son début, même si elle se termine l'année suivante.
        int beginYear = LocalDateTime.now().getYear() - 4;
        LocalDateTime begin = LocalDateTime.of(beginYear, Month.DECEMBER, 31, 22, 0);
        LocalDateTime end = begin.plusHours(4);
        UUID speciesId = firstSpeciesId();
        int beginYearBefore = speciesCount(this.getPersonalDashboardForYear(beginYear), speciesId);
        int endYearBefore = speciesCount(this.getPersonalDashboardForYear(beginYear + 1), speciesId);

        UUID tripId = createTrip(this.waterEntities.get(0).getId(), begin, end, false);
        createCatch(tripId, end.minusMinutes(30), 3);

        Assertions.assertEquals(beginYearBefore + 3, speciesCount(this.getPersonalDashboardForYear(beginYear), speciesId));
        Assertions.assertEquals(endYearBefore, speciesCount(this.getPersonalDashboardForYear(beginYear + 1), speciesId));
    }

    @Test
    @Transactional
    void testMonthlyCountIncludesUnmeasuredBatchAndRareSpeciesCatches() {
        // #370 : le nombre de prises par mois compte toutes les captures, pondérées par
        // quantity, même sans taille et hors des 5 espèces les plus pêchées.
        LocalDateTime tripDate = LocalDateTime.now().minusYears(5);
        int year = tripDate.getYear();
        Month month = tripDate.minusHours(4).getMonth();
        UUID rareSpeciesId = this.species.get(this.species.size() - 1).getId();
        Dashboard before = this.getPersonalDashboardForYear(year);

        UUID tripId = createTrip(this.waterEntities.get(0).getId(), tripDate.minusHours(4), tripDate, false);
        createCatch(tripId, tripDate, firstSpeciesId(), null, 3);
        createCatch(tripId, tripDate, rareSpeciesId, 25, 2);

        Dashboard after = this.getPersonalDashboardForYear(year);
        Assertions.assertEquals(monthlyCount(before.monthlyCatchsCount(), month) + 5,
                monthlyCount(after.monthlyCatchsCount(), month));
        Assertions.assertEquals(speciesMonthlyCount(before, firstSpeciesId(), month) + 3,
                speciesMonthlyCount(after, firstSpeciesId(), month));
        Assertions.assertEquals(speciesMonthlyCount(before, rareSpeciesId, month) + 2,
                speciesMonthlyCount(after, rareSpeciesId, month));
        int totalFish = after.caughtSpeciesCount().values().stream().mapToInt(Integer::intValue).sum();
        int totalMonthly = after.monthlyCatchsCount().values().stream().mapToInt(Integer::intValue).sum();
        Assertions.assertEquals(totalFish, totalMonthly);
    }

    /**
     * Compares the two given dashboards. Fails if the second one does not have expectedAdditionalCatches more that the first.
     * @param d1 dashboard to compare
     * @param d2 dashboard to compare
     * @param expectedAdditionalCatches number of catches d2 should have in addition of d1 (if 0, d1 and d2 should be equal)
     */
    private void comparePersonalDashboards(Dashboard d1, Dashboard d2, Integer expectedAdditionalCatches) {
        if (expectedAdditionalCatches == 0) {
            Assertions.assertEquals(d1.toString(),d2.toString());
        } else {
            Assertions.assertNotEquals(d1.toString(),d2.toString());
            Assertions.assertNotEquals(d1.caughtSpeciesCount(), d2.caughtSpeciesCount());
            Assertions.assertNotEquals(d1.monthlySizes(), d2.monthlySizes());
            Assertions.assertNotEquals(d1.topBySize(), d2.topBySize());
            Assertions.assertNotEquals(d1.topByWeight(), d2.topByWeight());
            Assertions.assertEquals(d1.latestTripsCatchs().size() + expectedAdditionalCatches, d2.latestTripsCatchs().size());
        }
    }

    /**
     * Compares the two given dashboards. Fails if the second one does not have expectedAdditionalCatches more that the first.
     * @param d1 dashboard to compare
     * @param d2 dashboard to compare
     * @param expectedAdditionalCatches number of catches d2 should have in addition of d1 (if 0, d1 and d2 should be equal)
     */
    private void compareGlobalDashboards(GlobalDashboard d1, GlobalDashboard d2, Integer expectedAdditionalCatches) {
        if (expectedAdditionalCatches == 0) {
            Assertions.assertEquals(d1.caughtSpeciesCount(), d2.caughtSpeciesCount());
            Assertions.assertEquals(d1.monthlySizes(), d2.monthlySizes());
        } else {
            Assertions.assertNotEquals(d1.toString(),d2.toString());
            Assertions.assertNotEquals(d1.caughtSpeciesCount(), d2.caughtSpeciesCount());
            Assertions.assertNotEquals(d1.monthlySizes(), d2.monthlySizes());
        }
    }

    private UUID createTripWithCatch(UUID waterEntityId, LocalDateTime tripDate) {
        UUID tripId = createTrip(waterEntityId, tripDate.minusHours(4), tripDate, false);
        return createCatch(tripId, tripDate, 1);
    }

    private UUID createTrip(UUID waterEntityId, LocalDateTime begin, LocalDateTime end, boolean hidden) {
        Trip trip = new Trip();
        trip.setCreatedOn(end);
        trip.setBeginTimestamp(begin);
        trip.setEndTimestamp(end);
        trip.setWaterEntityId(waterEntityId);
        trip.setName("Trip for waterEntity " + waterEntityId + " " + end.toString());
        trip.setType(TripType.Craft);
        trip.setHidden(hidden);
        trip.setMode(TripMode.Live);
        trip.setOwnerId(this.userId);
        trip.setWeatherId(this.weathers.stream().limit(1).map(Weather::getId).collect(ImmutableSet.toImmutableSet()).iterator().next());
        trip.setBeginPosition("POINT(42 42)");
        trip.setEndPosition("POINT(42 42)");
        trip.setSource(DeviceType.web);
        trip.setFrontendVersion("1.0");
        return tripsDao.create(trip);
    }

    private UUID createCatch(UUID tripId, LocalDateTime catchDate, int quantity) {
        return createCatch(tripId, catchDate, firstSpeciesId(), (int) System.currentTimeMillis(), quantity);
    }

    private UUID createCatch(UUID tripId, LocalDateTime catchDate, UUID speciesId, Integer size, int quantity) {
        Catch aCatch = new Catch();
        aCatch.setTripId(tripId);
        aCatch.setCreatedOn(catchDate);
        aCatch.setCatchTimestamp(catchDate);
        aCatch.setSpeciesId(speciesId);
        aCatch.setTechniqueId(this.techniques.stream().limit(1).map(Technique::getId).collect(ImmutableSet.toImmutableSet()).iterator().next());
        aCatch.setSize(size);
        aCatch.setWeight((int)System.currentTimeMillis());
        aCatch.setKept(true);
        aCatch.setMaillee(Maillage.NON_DEFINI);
        aCatch.setQuantity(quantity);
        return catchsDao.create(aCatch);
    }

    private UUID firstSpeciesId() {
        return this.species.get(0).getId();
    }

    private static int monthlyCount(Map<Month, Integer> counts, Month month) {
        return counts.getOrDefault(month, 0);
    }

    private static int speciesMonthlyCount(Dashboard dashboard, UUID speciesId, Month month) {
        return monthlyCount(dashboard.monthlyCatchsCountPerSpecies().getOrDefault(speciesId, Map.of()), month);
    }

    private static int speciesCount(Dashboard dashboard, UUID speciesId) {
        return dashboard.caughtSpeciesCount().getOrDefault(speciesId, 0);
    }

    private Dashboard getPersonalDashboard() {
        Optional<Integer> yearFilter = config.dashboardOnlyCurrentYear()
                ? Optional.of(Year.now().getValue())
                : Optional.empty();
        return this.dashboardDao.getPersonalDashboard(this.userId, yearFilter, Optional.empty());
    }

    private Dashboard getPersonalDashboardForYear(Integer year) {
        return this.dashboardDao.getPersonalDashboard(this.userId, Optional.of(year), Optional.empty());
    }

    private Dashboard getPersonalDashboardForWaterEntityAndYear(Integer year, UUID... waterEntityIds) {
        Optional<List<UUID>> waterEntitiesFilter = Optional.empty();
        if (waterEntityIds.length > 0) {
            waterEntitiesFilter = Optional.of(Lists.newArrayList(waterEntityIds));
        }
        return this.dashboardDao.getPersonalDashboard(this.userId, Optional.of(year), waterEntitiesFilter);
    }

    private GlobalDashboard getGlobalDashboard() {
        Optional<Integer> yearFilter = config.dashboardOnlyCurrentYear()
                ? Optional.of(Year.now().getValue())
                : Optional.empty();
        return this.dashboardDao.computeGlobalDashboard(yearFilter, Optional.empty());
    }

    private GlobalDashboard getGlobalDashboardForYear(Integer year) {
        return this.dashboardDao.computeGlobalDashboard(Optional.of(year), Optional.empty());
    }

    private GlobalDashboard getGlobalDashboardForWaterEntityAndYear(Integer year, UUID... waterEntityIds) {
        Optional<List<UUID>> waterEntitiesFilter = Optional.empty();
        if (waterEntityIds.length > 0) {
            waterEntitiesFilter = Optional.of(Lists.newArrayList(waterEntityIds));
        }
        return this.dashboardDao.computeGlobalDashboard(Optional.of(year), waterEntitiesFilter);
    }
}
