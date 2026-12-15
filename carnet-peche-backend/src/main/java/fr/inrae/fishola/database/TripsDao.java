package fr.inrae.fishola.database;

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

import com.google.common.collect.ListMultimap;
import fr.inrae.fishola.entities.Tables;
import fr.inrae.fishola.entities.tables.daos.WaterEntityDao;
import fr.inrae.fishola.entities.tables.daos.TripDao;
import fr.inrae.fishola.entities.tables.daos.TripExpectedSpeciesDao;
import fr.inrae.fishola.entities.tables.daos.TripTechniquesDao;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.entities.tables.pojos.TripExpectedSpecies;
import fr.inrae.fishola.entities.tables.pojos.TripTechniques;
import fr.inrae.fishola.entities.tables.records.TripRecord;
import fr.inrae.fishola.rest.trips.ExportBean;
import fr.inrae.fishola.rest.trips.MyTripsFilters;
import fr.inrae.fishola.rest.trips.PaginatedExportBean;
import fr.inrae.fishola.rest.trips.PicturePerTripBean;
import fr.inrae.fishola.rest.trips.TripTimestamps;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.core.MultivaluedMap;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.SelectConditionStep;
import org.jooq.SelectSeekStep2;
import org.jooq.SortField;
import org.jooq.impl.DSL;
import org.nuiton.util.pagination.PaginationOrder;
import org.nuiton.util.pagination.PaginationParameter;
import org.nuiton.util.pagination.PaginationResult;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Singleton
public class TripsDao extends AbstractCarnetDao {

    public static final String CATCHS_OPENADOM_EXPORT_VIEW = "catchs_openadom_export";
    /**
     * Mêmes colonnes que {@link #CATCHS_OPENADOM_EXPORT_VIEW}, mais sans l'embargo de
     * 7 jours sur les sorties saisies par le pêcheur ni l'exclusion exclude_from_exports
     * (#87 : ces deux règles ne concernent que l'export vers des tiers, pas la file
     * « Prises à valider » de l'opérateur — cf. V2.6.0).
     */
    public static final String CATCHS_PENDING_VALIDATION_VIEW = "catchs_pending_validation";
    /**
     * Colonnes d'export filtrées à l'égalité et non par sous-chaîne (#235) : « enquete » ne
     * doit pas ramener aussi « enquete_souvenir ».
     */
    private static final Set<String> EXACT_MATCH_EXPORT_COLUMNS = Set.of("origine_donnee", "bredouille");
    @Inject
    protected CatchsDao catchsDao;

    public UUID create(Trip trip) {
        return withContext(context -> {
            TripRecord newRecord = context.newRecord(Tables.TRIP, trip);
            // begin/end/snapped_latitude/longitude are GENERATED ALWAYS AS ... STORED
            // (derived from the matching _position); newRecord() marks every field as
            // changed regardless of whether the POJO getter is null, so they must be
            // excluded explicitly or Postgres rejects the insert outright.
            newRecord.changed(Tables.TRIP.BEGIN_LATITUDE, false);
            newRecord.changed(Tables.TRIP.BEGIN_LONGITUDE, false);
            newRecord.changed(Tables.TRIP.END_LATITUDE, false);
            newRecord.changed(Tables.TRIP.END_LONGITUDE, false);
            newRecord.changed(Tables.TRIP.SNAPPED_LATITUDE, false);
            newRecord.changed(Tables.TRIP.SNAPPED_LONGITUDE, false);
            if (trip.getPauseMinutes() == null) {
                newRecord.changed(Tables.TRIP.PAUSE_MINUTES, false);
            }
            TripRecord recordInserted = context.insertInto(Tables.TRIP)
                    .set(newRecord)
                    .returning(Tables.TRIP.ID)
                    .fetchOne();
            UUID id = recordInserted.getId();
            return id;
        });
    }

    /**
     * begin_position/end_position are PostGIS geometry columns; the generated DAO's
     * typed setter can't bind a WKT string into them directly (no implicit cast on a
     * JDBC bind parameter), so they're set explicitly via ST_GeomFromText instead.
     */
    public void updatePositions(UUID tripId, String beginWktPoint, String endWktPoint) {
        withContextNoResult(context -> {
            if (beginWktPoint != null) {
                context.execute("UPDATE trip SET begin_position = ST_GeomFromText(?, 4326) WHERE id = ?", beginWktPoint, tripId);
            }
            if (endWktPoint != null) {
                context.execute("UPDATE trip SET end_position = ST_GeomFromText(?, 4326) WHERE id = ?", endWktPoint, tripId);
            }
        });
    }

    /**
     * Persists the server-recomputed hydrographic attribution of a trip (#9):
     * projected point, closest river section and the CONFIRMED/OVERRIDDEN trace.
     * Raw SQL like {@link #updatePositions} because snapped_position is a
     * geometry. river_section_id may be null (still waters).
     */
    public void updateHydroAttribution(UUID tripId, String snappedWktPoint, UUID riverSectionId, String hydroValidation) {
        withContextNoResult(context -> context.execute(
                "UPDATE trip SET snapped_position = ST_GeomFromText(?, 4326), river_section_id = ?, hydro_validation = ? WHERE id = ?",
                snappedWktPoint, riverSectionId, hydroValidation, tripId));
    }

    /**
     * Clears the hydrographic attribution (#9): used when a trip is re-attached to
     * an entity too far to snap onto, so stale snapped_position / river_section_id
     * / hydro_validation are not left pointing at the previous entity.
     */
    public void clearHydroAttribution(UUID tripId) {
        withContextNoResult(context -> context.execute(
                "UPDATE trip SET snapped_position = NULL, river_section_id = NULL, hydro_validation = NULL WHERE id = ?",
                tripId));
    }

    /**
     * Estampille le département où s'est déroulée la sortie (#159) : département
     * contenant le point de la sortie (snapped_position en priorité, sinon
     * begin/end_position), avec repli sur le département de l'entité hydro
     * rattachée quand la sortie n'a pas de position (import opérateur, saisie
     * manuelle, mode a posteriori sans GPS). Jointure spatiale PostGIS, à appeler
     * après {@link #updatePositions} / {@link #updateHydroAttribution}.
     */
    public void stampDepartment(UUID tripId) {
        withContextNoResult(context -> context.execute(
                "UPDATE trip t SET department = COALESCE("
                        + "(SELECT d.code FROM departement d"
                        + " WHERE ST_Contains(d.geom, COALESCE(t.snapped_position, t.begin_position, t.end_position)) LIMIT 1),"
                        + "(SELECT we.department FROM water_entity we WHERE we.id = t.water_entity_id))"
                        + " WHERE t.id = ?",
                tripId));
    }

    public int setSpecies(UUID tripId, Set<UUID> speciesIds) {
        deleteTripSpecies(tripId);
        Set<TripExpectedSpecies> expectedSpecies = speciesIds.stream()
                .map(speciesId -> new TripExpectedSpecies(tripId, speciesId))
                .collect(Collectors.toSet());
        withDaoNoResult(TripExpectedSpeciesDao.class, dao -> dao.insert(expectedSpecies));
        return expectedSpecies.size();
    }

    public int setTechniques(UUID tripId, Set<UUID> techniqueIds) {
        deleteTripTechniques(tripId);
        Set<TripTechniques> techniques = techniqueIds.stream()
                .map(techniqueId -> new TripTechniques(tripId, techniqueId))
                .collect(Collectors.toSet());
        withDaoNoResult(TripTechniquesDao.class, dao -> dao.insert(techniques));
        return techniques.size();
    }

    /**
     * Remplace les pauses horodatées d'une sortie (#381).
     *
     * @param tripId sortie
     * @param pauses pauses de la sortie, déjà contrôlées
     */
    public void setPauses(UUID tripId, List<TripTimestamps.Pause> pauses) {
        withContextNoResult(context -> {
            context.deleteFrom(Tables.TRIP_PAUSE).where(Tables.TRIP_PAUSE.TRIP_ID.eq(tripId)).execute();
            pauses.forEach(pause -> context.insertInto(Tables.TRIP_PAUSE)
                    .set(Tables.TRIP_PAUSE.TRIP_ID, tripId)
                    .set(Tables.TRIP_PAUSE.BEGIN_TIMESTAMP, pause.begin())
                    .set(Tables.TRIP_PAUSE.END_TIMESTAMP, pause.end())
                    .execute());
        });
    }

    /**
     * Pauses horodatées d'une sortie (#381).
     *
     * @param tripId sortie
     * @return les pauses de la sortie, triées par début
     */
    public List<TripTimestamps.Pause> getPauses(UUID tripId) {
        return withContext(context -> context
                .select(Tables.TRIP_PAUSE.BEGIN_TIMESTAMP, Tables.TRIP_PAUSE.END_TIMESTAMP)
                .from(Tables.TRIP_PAUSE)
                .where(Tables.TRIP_PAUSE.TRIP_ID.eq(tripId))
                .orderBy(Tables.TRIP_PAUSE.BEGIN_TIMESTAMP)
                .fetch(record -> new TripTimestamps.Pause(record.value1(), record.value2())));
    }

    public List<Trip> listMyTrips(UUID userId, boolean orderDesc, Optional<String> searchTerm, Optional<Integer> yearFilter, Optional<List<UUID>> waterEntitiesFilter) {
        List<Trip> result = withContext(context -> {
            List<Condition> conditions = new LinkedList<>();
            conditions.add(Tables.TRIP.OWNER_ID.eq(userId));
            conditions.add(Tables.TRIP.HIDDEN.eq(false));
            searchTerm.map(term -> String.format("%%%s%%", term))
                    .map(Tables.TRIP.NAME::likeIgnoreCase)
                    .ifPresent(conditions::add);
            yearFilter.ifPresent(year -> {
                LocalDateTime min = LocalDate.of(year, Month.JANUARY, 1).atStartOfDay();
                LocalDateTime max = LocalDate.of(year, Month.DECEMBER, 31).atTime(23, 59, 59);
                conditions.add(Tables.TRIP.BEGIN_TIMESTAMP.between(min, max));
            });
            waterEntitiesFilter.ifPresent(waterEntitiesIds -> conditions.add(Tables.TRIP.WATER_ENTITY_ID.in(waterEntitiesFilter.get())));
            SelectConditionStep<TripRecord> builder = context.selectFrom(Tables.TRIP)
                    .where(conditions);
            SelectSeekStep2<TripRecord, LocalDateTime, LocalDateTime> tripRecords =
                    orderDesc
                            ? builder.orderBy(Tables.TRIP.BEGIN_TIMESTAMP.desc(), Tables.TRIP.CREATED_ON.desc())
                            : builder.orderBy(Tables.TRIP.BEGIN_TIMESTAMP.asc(), Tables.TRIP.CREATED_ON.asc());
            List<Trip> trips = tripRecords
                    .fetch()
                    .into(Trip.class);
            return trips;
        });
        return result;
    }

    /**
     * Sites pêchés et années des sorties visibles du pêcheur, pour filtrer « Mes sorties » (#416).
     *
     * @param userId pêcheur connecté
     * @return sites triés par nom, années de la plus récente à la plus ancienne
     */
    public MyTripsFilters listMyTripsFilters(UUID userId) {
        return withContext(context -> {
            Condition mine = Tables.TRIP.OWNER_ID.eq(userId).and(Tables.TRIP.HIDDEN.eq(false));
            List<MyTripsFilters.Spot> spots = context
                    .selectDistinct(Tables.WATER_ENTITY.ID, Tables.WATER_ENTITY.NAME)
                    .from(Tables.TRIP)
                    .join(Tables.WATER_ENTITY).on(Tables.WATER_ENTITY.ID.eq(Tables.TRIP.WATER_ENTITY_ID))
                    .where(mine)
                    .orderBy(Tables.WATER_ENTITY.NAME, Tables.WATER_ENTITY.ID)
                    .fetch(row -> new MyTripsFilters.Spot(row.value1(), row.value2()));
            Field<Integer> year = DSL.year(Tables.TRIP.BEGIN_TIMESTAMP);
            List<Integer> years = context.selectDistinct(year)
                    .from(Tables.TRIP)
                    .where(mine)
                    .orderBy(year.desc())
                    .fetch(year);
            return new MyTripsFilters(spots, years);
        });
    }

    public int countMyTrips(UUID userId) {
        int result = withContext(context -> {
            List<Condition> conditions = new LinkedList<>();
            conditions.add(Tables.TRIP.OWNER_ID.eq(userId));
            conditions.add(Tables.TRIP.HIDDEN.eq(false));
            int count = context.fetchCount(Tables.TRIP, conditions);
            return count;
        });
        return result;
    }

    public PaginationResult<Trip> listMyTrips(UUID userId, PaginationParameter page, Optional<String> searchTerm, Optional<Integer> year, Optional<List<UUID>> waterEntitiesFilter) {
        // TODO AThimel 13/01/2020 La page doit être gérée au niveau de la requête
        boolean orderDesc = true;
        if (!page.getOrderClauses().isEmpty()) {
            PaginationOrder order = page.getOrderClauses().get(0);
            orderDesc = order.isDesc();
        }
        List<Trip> entities = listMyTrips(userId, orderDesc, searchTerm, year,waterEntitiesFilter);
        PaginationResult<Trip> result = PaginationResult.fromFullList(entities, page);
        return result;
    }

    public PaginationResult<Trip> listMyTrips(UUID userId, PaginationParameter page, Optional<String> searchTerm) {
        PaginationResult<Trip> result = listMyTrips(userId, page, searchTerm, Optional.empty(), Optional.empty());
        return result;
    }

    public Trip getTrip(UUID tripId) {
        Trip trip = withDao(TripDao.class, dao -> dao.fetchOneById(tripId));
        return trip;
    }

    public Set<UUID> getTripSpecies(UUID tripId) {
        // Pour plus de performances, on ne charge pas l'objet complet mais on fait une projection
        Set<UUID> speciesIds = withContext(context -> context.selectFrom(Tables.TRIP_EXPECTED_SPECIES)
                .where(Tables.TRIP_EXPECTED_SPECIES.TRIP_ID.eq(tripId))
                .fetchSet(Tables.TRIP_EXPECTED_SPECIES.SPECIES_ID));
        return speciesIds;
    }

    public Set<UUID> getTripTechniques(UUID tripId) {
        // Pour plus de performances, on ne charge pas l'objet complet mais on fait une projection
        Set<UUID> techniqueIds = withContext(context -> context.selectFrom(Tables.TRIP_TECHNIQUES)
                .where(Tables.TRIP_TECHNIQUES.TRIP_ID.eq(tripId))
                .fetchSet(Tables.TRIP_TECHNIQUES.TECHNIQUE_ID));
        return techniqueIds;
    }

    public void updateTrip(Trip existingTrip) {
        withContextNoResult(context -> {
            TripRecord record = context.newRecord(Tables.TRIP, existingTrip);
            // begin/end/snapped_latitude/longitude are GENERATED ALWAYS AS ... STORED; see create().
            record.changed(Tables.TRIP.BEGIN_LATITUDE, false);
            record.changed(Tables.TRIP.BEGIN_LONGITUDE, false);
            record.changed(Tables.TRIP.END_LATITUDE, false);
            record.changed(Tables.TRIP.END_LONGITUDE, false);
            record.changed(Tables.TRIP.SNAPPED_LATITUDE, false);
            record.changed(Tables.TRIP.SNAPPED_LONGITUDE, false);
            record.update();
        });
    }

    protected void deleteTripSpecies(UUID tripId) {
        withContextNoResult(context -> context.deleteFrom(Tables.TRIP_EXPECTED_SPECIES).where(Tables.TRIP_EXPECTED_SPECIES.TRIP_ID.eq(tripId)).execute());
    }

    protected void deleteTripTechniques(UUID tripId) {
        withContextNoResult(context -> context.deleteFrom(Tables.TRIP_TECHNIQUES).where(Tables.TRIP_TECHNIQUES.TRIP_ID.eq(tripId)).execute());
    }

    public void delete(UUID tripId) {
        catchsDao.deleteByTrip(tripId);
        deleteTripSpecies(tripId);
        deleteTripTechniques(tripId);
        withDaoNoResult(TripDao.class, dao -> dao.deleteById(tripId));
    }

    public void hide(UUID tripId) {
        withContext(context -> context.update(Tables.TRIP)
                .set(Tables.TRIP.HIDDEN, true)
                .where(Tables.TRIP.ID.eq(tripId))
                .execute());
    }

    /** Pêcheurs ayant au moins une sortie dans l'un des départements donnés (#188). */
    public Set<UUID> findOwnerIdsInDepartments(Set<String> departments) {
        return withContext(context -> context.selectDistinct(Tables.TRIP.OWNER_ID)
                .from(Tables.TRIP)
                .where(Tables.TRIP.DEPARTMENT.in(departments))
                .and(Tables.TRIP.OWNER_ID.isNotNull())
                .fetchSet(Tables.TRIP.OWNER_ID));
    }

    public void unsetOwner(UUID userId) {
        withContext(context -> context.update(Tables.TRIP)
                .setNull(Tables.TRIP.OWNER_ID)
                .where(Tables.TRIP.OWNER_ID.eq(userId))
                .execute());
    }

    /**
     * Export CSV des captures. {@code allowedDepartments} vide = aucun filtre
     * (compte national) ; non vide = seules les captures de ces départements,
     * pour le staff régional (#159).
     */
    public String getTripsCSV(Set<String> allowedDepartments) {
        return withContext(context -> {
            List<Condition> conditions = new ArrayList<>();
            conditions.add(DSL.condition("a_exclure = 'non'"));
            if (!allowedDepartments.isEmpty()) {
                conditions.add(DSL.field(DSL.name("departement"), String.class).in(allowedDepartments));
            }
            return context.selectFrom(CATCHS_OPENADOM_EXPORT_VIEW)
                    .where(conditions)
                    .fetch()
                    .formatCSV(';');
        });
    }

    /**
     * Colonnes réellement exposées par la vue d'export, servant de liste blanche aux
     * noms de colonnes reçus du client (champ de tri, clés de filtre).
     *
     * Un nom de colonne n'est pas une valeur : il ne peut pas être lié en paramètre,
     * il doit donc être validé AVANT d'entrer dans la requête. La liste est dérivée
     * de la vue elle-même plutôt que recopiée à la main, car une liste figée
     * dériverait au fil des migrations et finirait par rejeter des filtres légitimes.
     *
     * Chargée à la première demande puis mémorisée : la vue ne change pas en cours
     * d'exécution.
     */
    private volatile Set<String> exportColumns;

    protected Set<String> getExportColumns(DSLContext context) {
        Set<String> result = exportColumns;
        if (result == null) {
            // LIMIT 0 : on ne veut que les métadonnées de colonnes, pas les lignes.
            Field<?>[] fields = context.selectFrom(CATCHS_OPENADOM_EXPORT_VIEW)
                    .limit(0)
                    .fetch()
                    .fields();
            result = Arrays.stream(fields)
                    .map(Field::getName)
                    .collect(Collectors.toUnmodifiableSet());
            exportColumns = result;
        }
        return result;
    }

    /**
     * Rend la colonne de la vue d'export portant ce nom, ou rejette la demande.
     * L'identifiant est rendu échappé ({@link DSL#name}), jamais concaténé en SQL brut.
     */
    protected Field<Object> checkedExportColumn(DSLContext context, String label, String columnName) {
        if (columnName == null || !getExportColumns(context).contains(columnName)) {
            throw new IllegalArgumentException(label + " inconnu(e) : " + columnName);
        }
        return DSL.field(DSL.name(columnName));
    }

    /**
     * Paginated view of catchs_openadom_export.
     */
    public PaginatedExportBean getExportPaginated(Integer offset, String orderBy, String direction,
                                                 MultivaluedMap<String, String> filters, Set<String> allowedDepartments) {
        return getExportPaginated(CATCHS_OPENADOM_EXPORT_VIEW, offset, orderBy, direction, filters, allowedDepartments,
                Optional.empty());
    }

    /**
     * File « Prises à valider » (#87) : interroge {@link #CATCHS_PENDING_VALIDATION_VIEW}
     * plutôt que la vue d'export, pour ne pas hériter de son embargo de 7 jours sur les
     * sorties saisies par le pêcheur (cf. V2.6.0) — sans quoi une capture incertaine
     * fraîchement saisie reste invisible de tout le staff, national comme régional,
     * pendant une semaine.
     */
    public PaginatedExportBean getPendingValidationPaginated(Integer offset, String orderBy, String direction,
                                                 MultivaluedMap<String, String> filters, Set<String> allowedDepartments) {
        return getExportPaginated(CATCHS_PENDING_VALIDATION_VIEW, offset, orderBy, direction, filters, allowedDepartments,
                Optional.of(DSL.condition("a_valider = 'oui'")));
    }

    /**
     * @param viewName vue interrogée ({@link #CATCHS_OPENADOM_EXPORT_VIEW} ou
     *                  {@link #CATCHS_PENDING_VALIDATION_VIEW}) ; les deux exposent le
     *                  même jeu de colonnes (cf. V2.6.0), la liste blanche de tri/filtre
     *                  dérivée de la vue d'export reste donc valable pour les deux.
     * @param extraCondition condition supplémentaire, non issue du client (#87 : file
     *                        « Prises à valider », restreinte à {@code a_valider = 'oui'}).
     */
    private PaginatedExportBean getExportPaginated(String viewName, Integer offset, String orderBy, String direction,
                                                 MultivaluedMap<String, String> filters, Set<String> allowedDepartments,
                                                 Optional<Condition> extraCondition) {
        int catchesPerPage = 15;
        if (offset == null || offset < 0) {
            throw new IllegalArgumentException("Numéro de page invalide : " + offset);
        }
        return withContext(context -> {
            PaginatedExportBean pcb = new PaginatedExportBean();
            // Compute sorting — nom de colonne et sens de tri sont des fragments de
            // requête, pas des valeurs : liste blanche stricte des deux côtés.
            Field<Object> sortColumn = checkedExportColumn(context, "Colonne de tri", orderBy);
            SortField<Object> orderByField;
            if ("asc".equals(direction)) {
                orderByField = sortColumn.asc();
            } else if ("desc".equals(direction)) {
                orderByField = sortColumn.desc();
            } else {
                throw new IllegalArgumentException("Sens de tri inconnu : " + direction);
            }

            // Compute filters — la CLÉ est un nom de colonne (liste blanche), la VALEUR
            // est liée en paramètre. Rien n'est concaténé dans le SQL.
            List<Condition> conditions = new ArrayList<>();
            for (Map.Entry<String, List<String>> filter: filters.entrySet()) {
                Field<Object> filterColumn = checkedExportColumn(context, "Colonne de filtre", filter.getKey());
                List<String> values = filter.getValue();
                String value = values == null || values.isEmpty() ? "" : values.get(0);
                if (EXACT_MATCH_EXPORT_COLUMNS.contains(filter.getKey())) {
                    conditions.add(DSL.condition("{0}::text = {1}", filterColumn, DSL.val(value)));
                } else {
                    conditions.add(DSL.condition("{0}::varchar(255) ILIKE {1}", filterColumn, DSL.val("%" + value + "%")));
                }
            }
            // Cloisonnement départemental du staff régional (#159) : vide = national, pas de filtre.
            if (!allowedDepartments.isEmpty()) {
                conditions.add(DSL.field(DSL.name("departement"), String.class).in(allowedDepartments));
            }
            extraCondition.ifPresent(conditions::add);

            // Execute paginated query
            pcb.elements = context.selectFrom(viewName)
                    .where(conditions)
                    .orderBy(orderByField)
                    .limit(catchesPerPage)
                    .offset(offset * catchesPerPage)
                    .fetchInto(ExportBean.class);
            pcb.offset = offset;
            pcb.total =  context.selectFrom(viewName).where(conditions).stream().count();
            pcb.totalTrips = context.select(DSL.countDistinct(DSL.field(DSL.name("id_sortie"))))
                    .from(viewName)
                    .where(conditions)
                    .fetchOne(0, Long.class);
            return pcb;
        });
    }


    public String getPersonalTripsCSV(UUID userId) {
        return withContext(context -> {
            String result = context.selectFrom("personal_catchs_export")
                    .where("id_login = ?", userId)
                    .fetch()
                    .formatCSV(';');
            return result;
        });
    }

    public int countTrips() {
        int result = withContext(context -> {
            // On compte les sorties des utilisateurs non exclus
            SelectConditionStep<Record1<UUID>> selectNonExcludedUsers = context.select(Tables.TRIP.ID)
                    .from(Tables.TRIP)
                    .innerJoin(Tables.FISHOLA_USER).on(Tables.FISHOLA_USER.ID.eq(Tables.TRIP.OWNER_ID))
                    .where(Tables.FISHOLA_USER.EXCLUDE_FROM_EXPORTS.eq(false));
            int countFromNonExcludedUsers = context.fetchCount(selectNonExcludedUsers);

            // On compte aussi les sorties dont l'utilisateur a été supprimé
            SelectConditionStep<Record1<UUID>> selectNoUser = context.select(Tables.TRIP.ID)
                    .from(Tables.TRIP)
                    .where(Tables.TRIP.OWNER_ID.isNull());
            int countNoUser = context.fetchCount(selectNoUser);

            return countFromNonExcludedUsers + countNoUser;
        });
        return result;
    }

    public List<Trip> findAll() {
        List<Trip> result = withDao(TripDao.class, TripDao::findAll);
        return result;
    }

    public List<PicturePerTripBean> getPicturesPerTripForYearAndWaterEntities(UUID userId, Integer year, Optional<List<UUID>> waterEntitiesFilter) {
        List<PicturePerTripBean> picturesPerTripForYear = new ArrayList<>();
        List<Trip> tripsForYear = this.listMyTrips(userId, true, Optional.empty(), Optional.of(year), waterEntitiesFilter);
        for(Trip trip : tripsForYear) {
            Set<UUID> catchIds = catchsDao.listCatchIds(trip.getId());
            PicturePerTripBean picturesForTrip = new PicturePerTripBean();
            picturesForTrip.pictureURLs = new ArrayList<>();
            picturesForTrip.tripDate = trip.getBeginTimestamp().toLocalDate();
            picturesForTrip.tripId = trip.getId();
            picturesForTrip.tripName = trip.getName();
            withDaoNoResult(WaterEntityDao.class, waterEntityDao -> picturesForTrip.tripWaterEntityName = waterEntityDao.findById(trip.getWaterEntityId()).getName());
            ListMultimap<UUID, Integer> catchsWithPictures = catchsDao.getPictureIndexes(catchIds);
            for (Map.Entry<UUID, Integer> catchWithPicture : catchsWithPictures.entries()) {
                picturesForTrip.pictureURLs.add("/v1/pictures/" + catchWithPicture.getKey() + "/preview/" + catchWithPicture.getValue());
            }
            Set<UUID> measurementPictures = catchsDao.getMeasurementPictures(catchIds);
            for (UUID measurementPictureCatchId: measurementPictures) {
                picturesForTrip.pictureURLs.add("/v1/pictures/measure/"+ measurementPictureCatchId+"/preview");
            }

            if (!picturesForTrip.pictureURLs.isEmpty()) {
                picturesPerTripForYear.add(picturesForTrip);
            }
        }
        return picturesPerTripForYear;
    }

}
