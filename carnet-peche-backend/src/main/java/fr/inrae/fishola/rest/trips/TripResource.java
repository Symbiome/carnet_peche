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

import com.google.common.base.Joiner;
import com.google.common.base.Preconditions;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Maps;
import com.google.common.collect.Ordering;
import com.google.common.collect.Sets;
import fr.inrae.fishola.database.CatchsDao;
import fr.inrae.fishola.database.HydroSearchDao;
import fr.inrae.fishola.database.ReferentialDao;
import fr.inrae.fishola.database.RunningTripDraftsDao;
import fr.inrae.fishola.database.TripsDao;
import fr.inrae.fishola.entities.enums.DeviceType;
import fr.inrae.fishola.entities.enums.IdentificationCertainty;
import fr.inrae.fishola.entities.enums.Maillage;
import fr.inrae.fishola.entities.tables.pojos.Catch;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.exceptions.AccessDeniedException;
import fr.inrae.fishola.gamification.GamificationEngine;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.UserIdAndRenewal;
import fr.inrae.fishola.rest.audit.Audited;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriBuilder;
import jakarta.ws.rs.core.UriInfo;
import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang3.StringUtils;
import org.nuiton.util.pagination.PaginationParameter;
import org.nuiton.util.pagination.PaginationResult;

import java.net.URI;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Path("/api/v1/trips")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TripResource extends AbstractCarnetResource {

    private static final Ordering<CatchBean> CATCH_ORDERING_ON_CAUGHT_AT = Ordering.natural()
            .nullsFirst()
            .onResultOf(c -> c.caughtAt.map(time -> c.caughtOn.map(day -> day + "T").orElse("") + time).orElse(null));

    private static final Pattern UUID_PATTERN = Pattern.compile("([a-f0-9]{8}(-[a-f0-9]{4}){4}[a-f0-9]{8})");
    public static final String HOURS_AND_MINUTES = "HH:mm";

    @Inject
    protected ReferentialDao referentialDao;

    @Inject
    protected TripsDao tripsDao;

    @Inject
    protected CatchsDao catchsDao;

    @Inject
    protected GamificationEngine gamificationEngine;

    @Inject
    protected HydroSearchDao hydroSearchDao;

    @Inject
    protected RunningTripDraftsDao runningTripDraftsDao;

    @GET
    @Path("/")
    public Response getMyTrips(@QueryParam("pageNumber") int pageNumber,
                               @QueryParam("pageSize") int pageSize,
                               @QueryParam("desc") boolean desc,
                               @QueryParam("term") String term,
                               @QueryParam("waterEntityId") UUID waterEntityId,
                               @QueryParam("year") Integer year) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        PaginationParameter page = PaginationParameter.of(pageNumber, pageSize, "date", desc);
        Optional<String> searchTerm = Optional.ofNullable(StringUtils.trimToNull(term));
        Optional<List<UUID>> spotFilter = Optional.ofNullable(waterEntityId).map(List::of);
        PaginationResult<Trip> entities = tripsDao.listMyTrips(userId, page, searchTerm,
                Optional.ofNullable(year), spotFilter);
        PaginationResult<TripLight> result = entities.transform(this::toTripLight);
        Response response = wrapEntity(result, userIdAndRenewal);
        return response;
    }

    /**
     * Sites pêchés et années proposés pour filtrer « Mes sorties » avant un export PDF (#416).
     *
     * @return les filtres du pêcheur connecté
     */
    @GET
    @Path("/filters")
    public Response getMyTripsFilters() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        MyTripsFilters result = tripsDao.listMyTripsFilters(userIdAndRenewal.userId());
        return wrapEntity(result, userIdAndRenewal);
    }

    @GET
    @Path("/count")
    public Response countMyTrips() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        int result = tripsDao.countMyTrips(userId);
        Response response = wrapEntity(result, userIdAndRenewal);
        return response;
    }

    protected TripLight toTripLight(Trip trip) {

        UUID tripId = trip.getId();
        int catchsCount = catchsDao.countCatchs(tripId);

        LocalDateTime beginTimestamp = trip.getBeginTimestamp();
        LocalDateTime endTimestamp = trip.getEndTimestamp();
        long durationInSeconds = Duration.between(beginTimestamp, endTimestamp).toSeconds();
        long fishingDurationInSeconds = Math.max(0, durationInSeconds - pauseSeconds(trip));

        ImmutableTripLight.Builder builder = ImmutableTripLight.builder()
                .catchsCount(catchsCount)
                .date(beginTimestamp.toLocalDate())
                .endDate(endTimestamp.toLocalDate())
                .id(tripId)
                .waterEntityId(trip.getWaterEntityId())
                .name(trip.getName())
                .durationInSeconds(durationInSeconds)
                .fishingDurationInSeconds(fishingDurationInSeconds);

        boolean stillModifiable = isStillModifiable(trip);
        builder.modifiable(stillModifiable);
        builder.deletable(isStillDeletable(trip));

        TripLight result = builder.build();
        return result;
    }

    private static long pauseSeconds(Trip trip) {
        return trip.getPauseMinutes() == null ? 0 : trip.getPauseMinutes() * 60L;
    }

    protected boolean isStillModifiable(Trip trip, LocalDateTime now) {
        Optional<LocalDateTime> modifiableUntil = getModifiableUntil(trip, now);
        boolean stillModifiable = modifiableUntil.isPresent();
        return stillModifiable;
    }

    protected boolean isStillModifiable(Trip trip) {
        boolean stillModifiable = isStillModifiable(trip, LocalDateTime.now());
        return stillModifiable;
    }

    protected Optional<LocalDateTime> getModifiableUntil(Trip trip) {
        Optional<LocalDateTime> result = getModifiableUntil(trip, LocalDateTime.now());
        return result;
    }

    /**
     * Espèces recherchées à enregistrer : celles choisies, plus les « Autre » créées au
     * besoin ; aucune pour « Toutes espèces » (#305), qui exclut les espèces choisies.
     */
    protected Set<UUID> expectedSpeciesIds(TripBean trip) {
        if (trip.allSpecies) {
            return Set.of();
        }
        Set<UUID> otherSpeciesIds = referentialDao.checkSpeciesOrCreateIfNecessary(trip.otherSpecies);
        return Sets.union(trip.speciesIds, otherSpeciesIds);
    }

    /**
     * Fin du délai de suppression d'une sortie par le pêcheur (30 jours par défaut).
     *
     * @return la date limite, vide si elle est dépassée
     */
    protected Optional<LocalDateTime> getDeletableUntil(Trip trip) {
        LocalDateTime deletableUntil = trip.getCreatedOn().plusHours(config.tripDeletableHours());
        return deletableUntil.isAfter(LocalDateTime.now()) ? Optional.of(deletableUntil) : Optional.empty();
    }

    /** @return {@code true} si le pêcheur peut encore supprimer la sortie */
    protected boolean isStillDeletable(Trip trip) {
        return getDeletableUntil(trip).isPresent();
    }

    protected Optional<LocalDateTime> getModifiableUntil(Trip trip, LocalDateTime now) {
        LocalDateTime modifiableUntil = trip.getCreatedOn().plusHours(config.tripModifiableHours());
        boolean canBeModified = modifiableUntil.isAfter(now);
        Optional<LocalDateTime> result = canBeModified ? Optional.of(modifiableUntil) : Optional.empty();
        return result;
    }

    @POST
    @Path("/")
    public Response createTrip(TripBean trip) {

        Map<String, UUID> replacements = new HashMap<>();

        // TODO: 30/12/2019 Détection des doublons

        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();

        if (log.isDebugEnabled()) {
            log.debugf("Nouvelle sortie à persister : id=%s; owner=%s", trip.id, userId);
        }

        if (log.isTraceEnabled()) {
            log.tracef("Détails de la sortie : %s", trip);
        }

        Trip entity = new Trip();
        entity.setCreatedOn(LocalDateTime.now());
        TripPeriod period = toValidTripPeriod(trip);
        LocalDateTime beginTimestamp = period.begin();
        LocalDateTime endTimestamp = period.end();
        entity.setBeginTimestamp(beginTimestamp);
        entity.setEndTimestamp(endTimestamp);
        entity.setPauseMinutes(period.pauseMinutes());
        entity.setWaterEntityId(trip.waterEntityId);
        entity.setName(trip.name);
        entity.setType(trip.type);
        entity.setMode(trip.mode);
        entity.setOwnerId(userId);
        entity.setAllSpecies(trip.allSpecies);

        // Pour rester rétro-compatible, on considère que tous les appels qui n'envoient pas le champ sont des applications <= 1.0.4
        entity.setSource(Optional.ofNullable(trip.source).orElse(DeviceType.application));
        entity.setFrontendVersion(trip.frontendVersion.orElse(null));

        trip.weatherId.ifPresent(entity::setWeatherId);

        String beginWkt = (trip.beginLatitude.isPresent() && trip.beginLongitude.isPresent())
                ? toWktPoint(trip.beginLongitude.get(), trip.beginLatitude.get()) : null;
        String endWkt = (trip.endLatitude.isPresent() && trip.endLongitude.isPresent())
                ? toWktPoint(trip.endLongitude.get(), trip.endLatitude.get()) : null;

        UUID tripId = tripsDao.create(entity);
        tripsDao.setPauses(tripId, period.pauses());
        if (beginWkt != null || endWkt != null) {
            tripsDao.updatePositions(tripId, beginWkt, endWkt);
        }
        // Validation hydrographique (#9) : quand la sortie est saisie sur la carte
        // (point de départ fourni), le serveur recalcule l'attribution pour
        // l'entité choisie — point projeté, tronçon, CONFIRMED/OVERRIDDEN — sans
        // faire confiance au client. Sortie sans position : champs hydro NULL.
        if (beginWkt != null && trip.waterEntityId != null) {
            hydroSearchDao.computeTripAttribution(
                    trip.beginLatitude.get(), trip.beginLongitude.get(), trip.waterEntityId)
                    .ifPresent(attr -> tripsDao.updateHydroAttribution(tripId,
                            toWktPoint(attr.snappedLng(), attr.snappedLat()),
                            attr.riverSectionId(), attr.hydroValidation()));
        }
        // Département où s'est déroulée la sortie (#159) : après les positions et
        // l'attribution hydro, avant les captures (qui en héritent à défaut de GPS).
        tripsDao.stampDepartment(tripId);
        replacements.put(trip.id, tripId);
        if (log.isDebugEnabled()) {
            log.debugf("Sortie en cours de création : %s -> %s", trip.id, tripId);
        }

        Set<UUID> speciesIds = expectedSpeciesIds(trip);

        int created = tripsDao.setSpecies(tripId, speciesIds);
        if (log.isDebugEnabled()) {
            log.debugf("%d espèce(s) recherchée(s) : %s", created, speciesIds);
        }

        int techniquesCreated = tripsDao.setTechniques(tripId, trip.techniqueIds);
        if (log.isDebugEnabled()) {
            log.debugf("%d technique(s) utilisée(s) : %s", techniquesCreated, trip.techniqueIds);
        }

        Collection<CatchBean> catchBeans = CollectionUtils.emptyIfNull(trip.catchs);
        for (CatchBean aCatch : catchBeans) {
            if (log.isTraceEnabled()) {
                log.tracef("Détails de la capture : %s", aCatch);
            }

            UUID catchId = createCatch(trip.waterEntityId, tripId, aCatch, period);
            replacements.put(aCatch.id, catchId);
            if (log.isDebugEnabled()) {
                log.debugf("Capture créée : %s -> %s", aCatch.id, catchId);
            }
        }

        Set<String> sampleIds = catchBeans.stream()
                .map(catchBean -> catchBean.sampleId)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());
        if (!sampleIds.isEmpty()) {
            // On reçoit un échantillon, on incrémente l'identifiant de l'utilisateur
            usersDao.increaseSampleBaseId(userId);
        }

        // La sortie en cours sauvegardée pendant la saisie (#378) devient cette sortie.
        trip.runningDraftId.ifPresent(draftId -> runningTripDraftsDao.delete(userId, draftId));

        // Réévaluation des badges (#146) : toutes les captures de la sortie sont
        // désormais persistées.
        gamificationEngine.evaluateForUser(userId);

        URI uri = UriBuilder.fromPath("/api/v1/trips/" + tripId).build();
        if (log.isDebugEnabled()) {
            log.debugf("URI de la sortie : %s", uri);
        }

        Response.ResponseBuilder responseBuilder = Response.created(uri).entity(replacements);
        Response response = buildResponse(responseBuilder, userIdAndRenewal);
        return response;
    }

    @PUT
    @Path("/{tripId}")
    public Response updateTrip(@PathParam("tripId") UUID tripId, TripBean trip) {

        Map<String, UUID> replacements = new HashMap<>();

        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();

        if (log.isDebugEnabled()) {
            log.debugf("Sortie à mettre à jour : id=%s, owner=%s", tripId, userId);
        }

        if (log.isTraceEnabled()) {
            log.tracef("Détails de la sortie : %s", trip);
        }

        Trip existingTrip = tripsDao.getTrip(UUID.fromString(trip.id));
        Preconditions.checkState(existingTrip != null, "Impossible de mettre à jour une sortie qui n'existe pas : " + tripId);
        AccessDeniedException.check(existingTrip.getOwnerId().equals(userId), "L'utilisateur n'est pas le propriétaire de la sortie");

        boolean stillModifiable = isStillModifiable(existingTrip);
        if (!stillModifiable && trip.saveDelayMarker.isPresent()) {
            log.warn("La sortie n'est plus modifiable. On vérifie si elle l'était à sa dernière sauvegarde");
            stillModifiable = isStillModifiable(existingTrip, trip.saveDelayMarker.get());
        }
        AccessDeniedException.check(stillModifiable, "Il n'est plus possible de modifier la sortie");

        keepStoredPausesForLegacyClients(existingTrip, trip);
        TripPeriod period = toValidTripPeriod(trip);
        existingTrip.setBeginTimestamp(period.begin());
        existingTrip.setEndTimestamp(period.end());
        existingTrip.setPauseMinutes(period.pauseMinutes());
        existingTrip.setWaterEntityId(trip.waterEntityId);
        existingTrip.setName(trip.name);
        existingTrip.setType(trip.type);
        existingTrip.setMode(trip.mode);
        existingTrip.setOwnerId(userId);
        existingTrip.setAllSpecies(trip.allSpecies);
        existingTrip.setWeatherId(trip.weatherId.orElse(null));

        tripsDao.updateTrip(existingTrip);
        tripsDao.setPauses(tripId, period.pauses());

        updatePositionsAndHydroAttribution(tripId, existingTrip, trip);
        // L'entité rattachée a pu changer : on ré-estampille le département (#159)
        // avant de traiter les captures, qui en héritent à défaut de GPS propre.
        tripsDao.stampDepartment(tripId);

        if (log.isDebugEnabled()) {
            log.debugf("Sortie mise à jour : %s", tripId);
        }

        Set<UUID> speciesIds = expectedSpeciesIds(trip);

        tripsDao.setSpecies(tripId, speciesIds);

        tripsDao.setTechniques(tripId, trip.techniqueIds);

        List<Catch> existingCatchs = catchsDao.listCatchs(tripId);
        ImmutableMap<UUID, Catch> existingCatchsIndex = Maps.uniqueIndex(existingCatchs, Catch::getId);
        Set<String> existingSampleIds = existingCatchs.stream()
                .map(Catch::getSampleId)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());

        Set<UUID> updatedCatchsIds = new LinkedHashSet<>();
        Collection<CatchBean> incomingCatchBeans = CollectionUtils.emptyIfNull(trip.catchs);
        updateAndCreateFromIncomingCatchBeans(tripId, trip, incomingCatchBeans, existingCatchsIndex, updatedCatchsIds,
                replacements, period);

        Sets.SetView<UUID> toDeleteCatchsIds = Sets.difference(existingCatchsIndex.keySet(), updatedCatchsIds);
        toDeleteCatchsIds.forEach(catchId -> {
            catchsDao.delete(catchId);
            if (log.isDebugEnabled()) {
                log.debugf("Capture supprimée : %s", catchId);
            }
        });

        Set<String> incomingSampleIds = incomingCatchBeans.stream()
                .map(catchBean -> catchBean.sampleId)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(StringUtils::isNotEmpty)
                .collect(Collectors.toSet());
        Set<String> newSampleIds = Sets.difference(incomingSampleIds, existingSampleIds);
        if (!newSampleIds.isEmpty()) {
            log.warnf("Nouveaux échantillons: %s", newSampleIds);
            // On reçoit un échantillon, on incrémente l'identifiant de l'utilisateur
            usersDao.increaseSampleBaseId(userId);
        }

        // Réévaluation des badges (#146) : la sortie mise à jour peut désormais
        // satisfaire (ou, pour les badges "record", améliorer) une règle.
        gamificationEngine.evaluateForUser(userId);

        Response response = wrapEntity(replacements, userIdAndRenewal);
        return response;
    }

    /**
     * Points de début et de fin déplacés sur la carte de la sortie (#380) : un point
     * absent de la requête est conservé. L'attribution hydrographique (#9) est
     * recalculée depuis le point de début, qui a pu bouger, et pour l'entité
     * rattachée, qui a pu être corrigée ; elle est vidée si l'entité est trop loin.
     *
     * @param tripId       sortie mise à jour
     * @param existingTrip sortie avant la mise à jour
     * @param trip         sortie reçue
     */
    private void updatePositionsAndHydroAttribution(UUID tripId, Trip existingTrip, TripBean trip) {
        String beginWkt = (trip.beginLatitude.isPresent() && trip.beginLongitude.isPresent())
                ? toWktPoint(trip.beginLongitude.get(), trip.beginLatitude.get()) : null;
        String endWkt = (trip.endLatitude.isPresent() && trip.endLongitude.isPresent())
                ? toWktPoint(trip.endLongitude.get(), trip.endLatitude.get()) : null;
        if (beginWkt != null || endWkt != null) {
            tripsDao.updatePositions(tripId, beginWkt, endWkt);
        }
        Double beginLat = beginWkt != null ? trip.beginLatitude.get() : existingTrip.getBeginLatitude();
        Double beginLng = beginWkt != null ? trip.beginLongitude.get() : existingTrip.getBeginLongitude();
        if (beginLat != null && beginLng != null && trip.waterEntityId != null) {
            hydroSearchDao.computeTripAttribution(beginLat, beginLng, trip.waterEntityId)
                    .ifPresentOrElse(
                            attr -> tripsDao.updateHydroAttribution(tripId,
                                    toWktPoint(attr.snappedLng(), attr.snappedLat()),
                                    attr.riverSectionId(), attr.hydroValidation()),
                            () -> tripsDao.clearHydroAttribution(tripId));
        }
    }

    /**
     * Pauses d'une sortie mise à jour par une appli antérieure à #381, qui n'envoie ni
     * pauses ni durée de pause : celles déjà enregistrées sont conservées.
     *
     * @param existingTrip sortie avant la mise à jour
     * @param trip         sortie reçue, complétée des pauses enregistrées
     */
    private void keepStoredPausesForLegacyClients(Trip existingTrip, TripBean trip) {
        if (trip.pauses.isPresent() || trip.pauseMinutes.isPresent()) {
            return;
        }
        trip.pauses = Optional.of(toPauseBeans(tripsDao.getPauses(existingTrip.getId())));
        trip.pauseMinutes = Optional.ofNullable(existingTrip.getPauseMinutes());
    }

    private void updateAndCreateFromIncomingCatchBeans(UUID tripId, TripBean trip, Collection<CatchBean> incomingCatchBeans, ImmutableMap<UUID, Catch> existingCatchsIndex, Set<UUID> updatedCatchsIds, Map<String, UUID> replacements, TripPeriod period) {
        for (CatchBean aCatch : incomingCatchBeans) {

            if (log.isTraceEnabled()) {
                log.tracef("Détails de la capture : %s", aCatch);
            }

            Optional<UUID> parsedCatchId = tryToParseUUID(aCatch.id);
            if (parsedCatchId.isPresent() && existingCatchsIndex.containsKey(parsedCatchId.get())) {
                Catch existingCatch = existingCatchsIndex.get(parsedCatchId.get());
                updateCatch(trip.waterEntityId, existingCatch, aCatch, period);
                updatedCatchsIds.add(parsedCatchId.get());
                if (log.isDebugEnabled()) {
                    log.debugf("Capture mise à jour : %s", parsedCatchId.get());
                }
            } else {
                UUID catchId = createCatch(trip.waterEntityId, tripId, aCatch, period);
                replacements.put(aCatch.id, catchId);
                if (log.isDebugEnabled()) {
                    log.debugf("Capture créée : %s -> %s", aCatch.id, catchId);
                }
            }
        }
    }

    @DELETE
    @Path("/{tripId}")
    public void deleteTrip(@PathParam("tripId") UUID tripId) {

        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();

        if (log.isDebugEnabled()) {
            log.debugf("Suppression de la sortie : id=%s", tripId);
        }

        deleteTrip(tripId, userId);
    }

    protected void deleteTrip(UUID tripId, UUID userId) {
        Trip existingTrip = checkDeletable(tripId, userId);
        tripsDao.delete(existingTrip.getId());
        if (log.isDebugEnabled()) {
            log.debugf("Sortie supprimée : %s", tripId);
        }
    }

    /**
     * Vérifie que la sortie appartient au pêcheur et qu'elle a moins de 30 jours.
     *
     * @return la sortie à supprimer
     */
    protected Trip checkDeletable(UUID tripId, UUID userId) {
        Trip existingTrip = tripsDao.getTrip(tripId);
        Preconditions.checkState(existingTrip != null, "Impossible de supprimer une sortie qui n'existe pas : " + tripId);
        AccessDeniedException.check(existingTrip.getOwnerId().equals(userId));
        AccessDeniedException.check(isStillDeletable(existingTrip),
                "Il n'est plus possible de supprimer la sortie : délai de %d jours dépassé"
                        .formatted(config.tripDeletableHours() / 24));
        return existingTrip;
    }

    /**
     * Supprime plusieurs sorties : rien n'est supprimé si l'une d'elles n'est plus supprimable.
     */
    @DELETE
    @Path("/")
    public void deleteTrip(List<UUID> tripIds) {

        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();

        tripIds.forEach(tripId -> checkDeletable(tripId, userId));
        for (UUID tripId : tripIds) {
            deleteTrip(tripId, userId);
        }
    }

    protected UUID createCatch(UUID waterEntityId, UUID tripId, CatchBean aCatch, TripPeriod period) {
        Catch catchPojo = new Catch();
        catchPojo.setTripId(tripId);
        catchPojo.setCreatedOn(LocalDateTime.now());
        catchPojo.setCatchTimestamp(resolveCatchTimestamp(aCatch, period));
        UUID speciesId = checkSpeciesOrCreateIfNecessary(aCatch.speciesId, aCatch.otherSpecies);
        catchPojo.setSpeciesId(speciesId);
        catchPojo.setTechniqueId(aCatch.techniqueId);
        aCatch.size.ifPresent(catchPojo::setSize);
        aCatch.automaticMeasure.ifPresent(catchPojo::setAutomaticMeasure);
        aCatch.weight.ifPresent(catchPojo::setWeight);
        catchPojo.setQuantity(Math.max(1, aCatch.quantity));
        applyLotSizeClass(catchPojo, aCatch);
        catchPojo.setKept(aCatch.keep);
        if (!aCatch.keep) {
            aCatch.releasedStateId.ifPresent(catchPojo::setReleasedFishStateId);
        }
        aCatch.description.ifPresent(catchPojo::setDescription);
        String positionWkt = (aCatch.latitude.isPresent() && aCatch.longitude.isPresent())
                ? toWktPoint(aCatch.longitude.get(), aCatch.latitude.get()) : null;
        aCatch.sampleId.ifPresent(catchPojo::setSampleId);
        // Certitude d'identification (#87) : si absente (ancienne appli), CatchsDao.create()
        // applique le défaut CERTAIN.
        aCatch.certainty.ifPresent(catchPojo::setCertainty);

        // Get min size to determine if catch is maillee or not
        Optional<Integer> minSize = this.referentialDao.getMinSize(waterEntityId, speciesId);
        catchPojo.setMaillee(computeMaillage(catchPojo, minSize));
        UUID catchId = catchsDao.create(catchPojo);
        if (positionWkt != null) {
            catchsDao.updatePosition(catchId, positionWkt);
        }
        // Département de la prise (#159) : après sa position, hérite de la sortie à défaut.
        catchsDao.stampDepartment(catchId);

        return catchId;
    }

    protected void updateCatch(UUID waterEntityId, Catch existingCatch, CatchBean aCatch, TripPeriod period) {

        existingCatch.setCatchTimestamp(resolveCatchTimestamp(aCatch, period));
        UUID speciesId = checkSpeciesOrCreateIfNecessary(aCatch.speciesId, aCatch.otherSpecies);
        existingCatch.setSpeciesId(speciesId);
        existingCatch.setTechniqueId(aCatch.techniqueId);
        existingCatch.setSize(aCatch.size.orElse(null));
        existingCatch.setAutomaticMeasure(aCatch.automaticMeasure.orElse(null));
        existingCatch.setWeight(aCatch.weight.orElse(null));
        existingCatch.setQuantity(Math.max(1, aCatch.quantity));
        applyLotSizeClass(existingCatch, aCatch);
        existingCatch.setKept(aCatch.keep);
        String positionWkt = (aCatch.latitude.isPresent() && aCatch.longitude.isPresent())
                ? toWktPoint(aCatch.longitude.get(), aCatch.latitude.get()) : null;
        existingCatch.setReleasedFishStateId(!aCatch.keep ? aCatch.releasedStateId.orElse(null) : null);
        existingCatch.setDescription(aCatch.description.map(StringUtils::trimToNull).orElse(null));
        existingCatch.setSampleId(aCatch.sampleId.orElse(null));
        // Certitude d'identification (#87) : contrairement à create(), update() n'a pas de
        // logique de valeur par défaut -- la colonne est NOT NULL, donc CERTAIN ici si absente.
        existingCatch.setCertainty(aCatch.certainty.orElse(IdentificationCertainty.CERTAIN));

        // Get min size to determine if catch is maillee or not
        Optional<Integer> minSize = this.referentialDao.getMinSize(waterEntityId, speciesId);
        existingCatch.setMaillee(computeMaillage(existingCatch, minSize));
        catchsDao.update(existingCatch);
        if (positionWkt != null) {
            catchsDao.updatePosition(existingCatch.getId(), positionWkt);
        }
        // La position de la prise a pu être ajoutée/retirée : on ré-estampille (#159).
        catchsDao.stampDepartment(existingCatch.getId());

    }

    /**
     * Classe de taille d'un lot (#196) : un lot de plusieurs poissons peut porter une taille
     * min–max plutôt qu'une taille exacte. La taille exacte est alors vidée, pour que les
     * records personnels et les statistiques de taille ne prennent pas une borne de classe
     * pour une taille mesurée. Hors lot, ou sans aucune borne, la classe est effacée.
     */
    protected static void applyLotSizeClass(Catch target, CatchBean aCatch) {
        if (aCatch.quantity <= 1 || (aCatch.lotMinSize.isEmpty() && aCatch.lotMaxSize.isEmpty())) {
            setLotSizeClass(target, null, null);
            return;
        }
        Preconditions.checkArgument(aCatch.lotMinSize.isPresent() && aCatch.lotMaxSize.isPresent(),
                "Classe de taille incomplète : taille min et taille max sont requises");
        int lotMinSize = aCatch.lotMinSize.get();
        int lotMaxSize = aCatch.lotMaxSize.get();
        Preconditions.checkArgument(lotMinSize >= 0 && lotMinSize <= lotMaxSize && lotMaxSize > 0,
                "Classe de taille invalide : %s-%s cm", lotMinSize, lotMaxSize);
        target.setSize(null);
        setLotSizeClass(target, lotMinSize, lotMaxSize);
    }

    /**
     * Renseigne les bornes du lot et leur libellé {@code size_class} (« 40-50 »), au même
     * format que l'import opérateur ({@code ImportDao}).
     */
    private static void setLotSizeClass(Catch target, Integer lotMinSize, Integer lotMaxSize) {
        target.setLotMinSizeCm(lotMinSize == null ? null : lotMinSize.shortValue());
        target.setLotMaxSizeCm(lotMaxSize == null ? null : lotMaxSize.shortValue());
        target.setSizeClass(lotMinSize == null ? null : lotMinSize + "-" + lotMaxSize);
    }

    /**
     * Maillage au regard de la taille légale minimale : sur la taille exacte, ou pour une
     * classe de taille (#196) seulement si toute la classe est du même côté de la taille
     * légale ; une classe qui la chevauche reste {@link Maillage#NON_DEFINI}.
     */
    protected static Maillage computeMaillage(Catch aCatch, Optional<Integer> legalMinSize) {
        if (legalMinSize.isEmpty() || legalMinSize.get() <= 0) {
            return Maillage.NON_DEFINI;
        }
        int legal = legalMinSize.get();
        Integer smallest = aCatch.getSize() != null ? aCatch.getSize() : toInteger(aCatch.getLotMinSizeCm());
        Integer largest = aCatch.getSize() != null ? aCatch.getSize() : toInteger(aCatch.getLotMaxSizeCm());
        if (smallest != null && smallest >= legal) {
            return Maillage.MAILLEE;
        }
        if (largest != null && largest < legal) {
            return Maillage.NON_MAILLEE;
        }
        return Maillage.NON_DEFINI;
    }

    private static Integer toInteger(Short value) {
        return value == null ? null : value.intValue();
    }

    protected Optional<UUID> tryToParseUUID(String input) {
        try {
            UUID uuid = UUID.fromString(input);
            return Optional.of(uuid);
        } catch (Exception eee) {
            return Optional.empty();
        }
    }

    @GET
    @Path("/{tripId}")
    public Response getTrip(@PathParam("tripId") UUID tripId) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        Trip entity = tripsDao.getTrip(tripId);
        AccessDeniedException.check(userId.equals(entity.getOwnerId()), "Vous ne pouvez consulter que les sorties vous appartenant");

        TripBean result = doGetTrip(tripId, entity);
        Response response = wrapEntity(result, userIdAndRenewal);
        return response;
    }

    @GET
    @Path("/markers")
    public  Response catchMap() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        UUID userId = userIdAndRenewal.userId();
        List<CatchMarker> markers = catchsDao.catchMarkersForUser(userId);
        Response response = wrapEntity(markers, userIdAndRenewal);
        return response;
    }


    @GET
    @Path("/export")
    @Produces("text/csv")
    @Audited("trip.export")
    public Response getTripsCSV() {
        // #188 (E5) : liste et export ouverts à l'opérateur, bornés à son périmètre départemental.
        checkIsStaff();
        String csv = tripsDao.getTripsCSV(getAllowedAdminDepartments());
        String dateFormatted = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String disposition = String.format("filename=\"CarnetDePeche_Export_%s.csv\"", dateFormatted);
        Response response = Response.ok(csv)
            .header("Content-Disposition", disposition)
            .build();
        return response;
    }


    @GET
    @Path("/export/{pageOffset}/{sortField}/{sortDirection}")
    @Audited("trip.export")
    public PaginatedExportBean getExportPaginated(
            @PathParam("pageOffset") Integer pageOffset,
            @PathParam("sortField") String sortField,
            @PathParam("sortDirection") String sortDirection,
            @Context UriInfo uriInfo
    ) {
        checkIsStaff();
        MultivaluedMap<String, String> queryParameters = uriInfo.getQueryParameters();
        PaginatedExportBean result = tripsDao.getExportPaginated(pageOffset, sortField, sortDirection,
                queryParameters, getAllowedAdminDepartments());
        return result;
    }

    @GET
    @Path("/catches/{catchId}")
    public TripBean getTripFromCatchId( @PathParam("catchId") UUID catchId) {
        // #87 : un opérateur doit pouvoir ouvrir une prise à valider, pas seulement un admin.
        checkIsStaff();
        Catch aCatch = catchsDao.getCatch(catchId);
        Preconditions.checkNotNull(aCatch);
        assertCatchInAllowedDepartments(aCatch);
        Trip trip = tripsDao.getTrip(aCatch.getTripId());
        Preconditions.checkNotNull(trip);

        TripBean tripBean = doGetTrip(trip.getId(), trip);
        return tripBean;
    }

    @GET
    @Path("/catches/pending-validation/{pageOffset}/{sortField}/{sortDirection}")
    public PaginatedExportBean getCatchesPendingValidation(
            @PathParam("pageOffset") Integer pageOffset,
            @PathParam("sortField") String sortField,
            @PathParam("sortDirection") String sortDirection,
            @Context UriInfo uriInfo
    ) {
        // « Prises à valider » (#87) : PROBABLE/UNCERTAIN pas encore revues par un opérateur
        // (a_valider = 'oui', cf. vue catchs_pending_validation, V2.6.0 — sans l'embargo de
        // 7 jours de la vue d'export, qui masquait sinon toute capture incertaine
        // fraîchement saisie par un pêcheur, pour tout le staff). Ouvert à l'opérateur,
        // borné à son périmètre départemental comme le reste des écrans de saisie/import.
        checkIsStaff();
        MultivaluedMap<String, String> queryParameters = uriInfo.getQueryParameters();
        PaginatedExportBean result = tripsDao.getPendingValidationPaginated(pageOffset, sortField, sortDirection,
                queryParameters, getAllowedAdminDepartments());
        return result;
    }

    @PUT
    @Path("/catches/{catchId}")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    @Audited(value = "catch.update", entityType = "catch", entityIdParam = "catchId")
    public CatchBean putCatch(@PathParam("catchId") UUID catchId, CatchBean updatedCatch) {
        // #87 : cette correction (espèce/taille/poids/exclusion) est aussi le geste de
        // validation opérateur -- checkIsStaff() plutôt que checkIsAdmin() pour l'ouvrir
        // à l'opérateur, qui stampe validatedBy/validatedAt ci-dessous. L'opérateur est
        // limité aux prises à valider (#188).
        FisholaAdmin staff = checkIsStaff();
        Catch aCatch = catchsDao.getCatch(catchId);
        Preconditions.checkNotNull(aCatch);
        assertCatchInAllowedDepartments(aCatch);
        assertOperatorOnlyValidatesPendingCatch(staff, aCatch);
        if (updatedCatch.editedSize.isPresent()) {
            aCatch.setEditedSize(updatedCatch.editedSize.get());
        }
        if (updatedCatch.editedWeight.isPresent()) {
            aCatch.setEditedWeight(updatedCatch.editedWeight.get());
        }
        if (updatedCatch.editedSpeciesId.isPresent()) {
            aCatch.setEditedSpeciesId(updatedCatch.editedSpeciesId.get());
        }
        if (aCatch.getQuantity() > 1) {
            updatedCatch.quantity = aCatch.getQuantity();
            applyLotSizeClass(aCatch, updatedCatch);
        }
        aCatch.setExcludeFromExports(updatedCatch.excludeFromExport);
        aCatch.setValidatedBy(staff.getId());
        aCatch.setValidatedAt(LocalDateTime.now());
        catchsDao.update(aCatch);
        catchsDao.stampDepartment(catchId);
        return updatedCatch;
    }

    /**
     * Matrice des droits (#188, E8) : l'opérateur valide / corrige une prise incertaine
     * (L26) mais ne modifie pas les autres (L23). Une prise est à valider tant que son
     * identification n'est pas certaine et qu'elle n'a pas été validée (cf. a_valider).
     */
    private void assertOperatorOnlyValidatesPendingCatch(FisholaAdmin staff, Catch aCatch) {
        boolean pendingValidation = aCatch.getCertainty() != IdentificationCertainty.CERTAIN
                && aCatch.getValidatedAt() == null;
        if (Boolean.TRUE.equals(staff.getIsOperator()) && !pendingValidation) {
            throw new ForbiddenException("Un opérateur ne peut corriger qu'une prise à valider");
        }
    }

    /**
     * Cloisonnement départemental (#159) : un staff régional ne consulte / n'édite
     * que les prises de ses départements. Un compte national (périmètre vide) passe.
     */
    private void assertCatchInAllowedDepartments(Catch aCatch) {
        Set<String> allowedDepartments = getAllowedAdminDepartments();
        if (!allowedDepartments.isEmpty() && !allowedDepartments.contains(aCatch.getDepartment())) {
            throw new ForbiddenException("Cette prise est hors de votre périmètre départemental");
        }
    }

    protected UUID checkSpeciesOrCreateIfNecessary(Optional<String> speciesId, Optional<String> otherSpecies) {
        if (speciesId.isPresent()) {
            if (UUID_PATTERN.matcher(speciesId.get()).matches()) {
                Optional<UUID> speciesUuid = speciesId.map(UUID::fromString);
                return checkSpeciesOrCreateIfNecessarySwitched(speciesUuid, otherSpecies);
            } else {
                // On rajoute l'espèce à la liste des autres espèces
                Optional<String> otherSpeciesFixed = Optional.of(Joiner.on(",").skipNulls().join(speciesId.get(), otherSpecies.orElse(null)));
                return checkSpeciesOrCreateIfNecessarySwitched(Optional.empty(), otherSpeciesFixed);
            }
        } else {
            return checkSpeciesOrCreateIfNecessarySwitched(Optional.empty(), otherSpecies);
        }
    }

    protected UUID checkSpeciesOrCreateIfNecessarySwitched(Optional<UUID> speciesId, Optional<String> otherSpecies) {
        Preconditions.checkArgument(speciesId.isPresent() || otherSpecies.isPresent(), "Il faut au moins une espèce");
        if (speciesId.isPresent()) {
            return speciesId.get();
        }
        Set<UUID> uuidSet = referentialDao.checkSpeciesOrCreateIfNecessary(otherSpecies.get());
        Preconditions.checkArgument(uuidSet.size() == 1, "Il faut exactement 1 espèce : " + otherSpecies.get());
        UUID result = uuidSet.iterator().next();
        return result;
    }

    private static String toWktPoint(double longitude, double latitude) {
        return "POINT(" + longitude + " " + latitude + ")";
    }

    /**
     * Début, fin et pauses (#381) d'une sortie reçue d'un client.
     *
     * @param begin        début de la sortie
     * @param end          fin de la sortie
     * @param pauses       pauses horodatées, triées par début
     * @param pauseMinutes durée totale des pauses, en minutes
     */
    protected record TripPeriod(LocalDateTime begin, LocalDateTime end, List<TripTimestamps.Pause> pauses,
                                int pauseMinutes) {}

    /**
     * Début et fin de la sortie reçue (#237), après validation de ses dates et de celles de
     * ses captures, avant toute écriture en base.
     *
     * <p>Fin postérieure au début et dates non futures ne sont exigées que des clients qui
     * envoient la date de fin : les applis antérieures ont encore des sorties hors-ligne en
     * attente de synchro, qu'il ne faut pas bloquer. La borne « pas dans le futur » tolère
     * un jour : une sortie en direct finie juste après minuit sur l'appareil peut arriver
     * sur un serveur dont le fuseau est encore la veille.
     *
     * <p>Les pauses horodatées (sortie en direct, #381) doivent tomber dans la sortie et
     * fixent la durée totale des pauses ; sans elles, la durée de pause saisie après coup
     * doit laisser un temps de pêche. Aucune capture ne peut tomber pendant une pause.
     *
     * @param trip sortie reçue
     * @return le début, la fin et les pauses de la sortie
     * @throws IllegalArgumentException (400) si une date de la sortie, d'une pause ou d'une
     *                                  capture est invalide
     */
    protected static TripPeriod toValidTripPeriod(TripBean trip) {
        LocalTime beginTime = LocalTime.parse(trip.startedAt);
        LocalDateTime begin = LocalDateTime.of(trip.date, beginTime);
        LocalDateTime end = TripTimestamps.endTimestamp(trip.date, beginTime, trip.endDate.orElse(null),
                LocalTime.parse(trip.finishedAt));
        if (trip.endDate.isPresent()) {
            Preconditions.checkArgument(end.isAfter(begin), TripTimestamps.END_NOT_AFTER_BEGIN);
            LocalDate latestAllowedDay = LocalDate.now().plusDays(1);
            Preconditions.checkArgument(!trip.date.isAfter(latestAllowedDay)
                    && !trip.endDate.get().isAfter(latestAllowedDay), TripTimestamps.DATE_IN_FUTURE);
        }
        TripPeriod period = withPauses(trip, begin, end);
        CollectionUtils.emptyIfNull(trip.catchs).forEach(aCatch -> resolveCatchTimestamp(aCatch, period));
        return period;
    }

    private static TripPeriod withPauses(TripBean trip, LocalDateTime begin, LocalDateTime end) {
        List<TripTimestamps.Pause> pauses = TripTimestamps.validPauses(
                CollectionUtils.emptyIfNull(trip.pauses.orElse(null)), begin, end);
        if (!pauses.isEmpty()) {
            return new TripPeriod(begin, end, pauses, TripTimestamps.pauseMinutes(pauses));
        }
        int pauseMinutes = trip.pauseMinutes.orElse(0);
        if (pauseMinutes != 0) {
            TripTimestamps.checkPauseMinutes(pauseMinutes, begin, end);
        }
        return new TripPeriod(begin, end, pauses, pauseMinutes);
    }

    /**
     * Horodatage d'une capture (cf. {@link TripTimestamps#catchTimestamp}).
     *
     * @param aCatch capture reçue
     * @param period début, fin et pauses de la sortie
     * @return l'horodatage de la capture, {@code null} si elle n'a pas d'heure
     * @throws IllegalArgumentException (400) si la capture ne tombe pas dans la sortie ou
     *                                  tombe pendant une pause (#381)
     */
    private static LocalDateTime resolveCatchTimestamp(CatchBean aCatch, TripPeriod period) {
        if (aCatch.caughtAt.isEmpty()) {
            return null;
        }
        LocalDateTime catchTimestamp = TripTimestamps.catchTimestamp(aCatch.caughtOn.orElse(null),
                        LocalTime.parse(aCatch.caughtAt.get()), period.begin(), period.end())
                .orElseThrow(() -> new IllegalArgumentException(TripTimestamps.CATCH_OUT_OF_TRIP));
        TripTimestamps.pauseContaining(catchTimestamp, period.pauses()).ifPresent(pause -> {
            throw new IllegalArgumentException(TripTimestamps.catchDuringPauseMessage(pause));
        });
        return catchTimestamp;
    }

    /**
     * Pauses au format de l'API (#381).
     *
     * @param pauses pauses enregistrées
     * @return les pauses, début et fin en date et heure locales ISO 8601
     */
    private static List<TripPauseBean> toPauseBeans(List<TripTimestamps.Pause> pauses) {
        return pauses.stream().map(pause -> {
            TripPauseBean bean = new TripPauseBean();
            bean.begin = pause.begin().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            bean.end = pause.end().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
            return bean;
        }).toList();
    }

    public static CatchBean toCatchBean(Catch aCatch,
                                        ListMultimap<UUID, Integer> catchsWithPictures,
                                        Set<UUID> catchsWithMeasurementPicture) {
        CatchBean result = new CatchBean();
        result.tripId = Optional.of(aCatch.getTripId());
        UUID catchId = aCatch.getId();
        result.id = catchId.toString();
        result.speciesId = Optional.of(aCatch.getSpeciesId().toString());
        result.size = Optional.ofNullable(aCatch.getSize());
        result.automaticMeasure = Optional.ofNullable(aCatch.getAutomaticMeasure());
        result.weight = Optional.ofNullable(aCatch.getWeight());
        // Colonne NOT NULL DEFAULT 1 : jamais nulle en base, comme getKept() ci-dessous.
        result.quantity = aCatch.getQuantity();
        result.lotMinSize = Optional.ofNullable(toInteger(aCatch.getLotMinSizeCm()));
        result.lotMaxSize = Optional.ofNullable(toInteger(aCatch.getLotMaxSizeCm()));
        result.keep = aCatch.getKept();
        result.releasedStateId = Optional.ofNullable(aCatch.getReleasedFishStateId());
        result.techniqueId = aCatch.getTechniqueId();
        result.description = Optional.ofNullable(aCatch.getDescription());
        result.caughtAt = Optional.ofNullable(aCatch.getCatchTimestamp()).map(t -> t.toLocalTime().format(DateTimeFormatter.ofPattern(HOURS_AND_MINUTES)));
        result.caughtOn = Optional.ofNullable(aCatch.getCatchTimestamp()).map(LocalDateTime::toLocalDate);
        result.latitude = Optional.ofNullable(aCatch.getLatitude());
        result.longitude = Optional.ofNullable(aCatch.getLongitude());
        List<Integer> pictureIndexes = catchsWithPictures != null ? catchsWithPictures.get(catchId) : new ArrayList<>();
        result.pictureOrders = pictureIndexes;
        result.hasPicture = !pictureIndexes.isEmpty();
        result.hasMeasurementPicture = catchsWithMeasurementPicture.contains(catchId);
        result.sampleId = Optional.ofNullable(aCatch.getSampleId());
        result.excludeFromExport = aCatch.getExcludeFromExports();
        result.editedSize = Optional.ofNullable(aCatch.getEditedSize());
        result.editedSpeciesId = Optional.ofNullable(aCatch.getEditedSpeciesId());
        result.editedWeight = Optional.ofNullable(aCatch.getEditedWeight());
        result.certainty = Optional.ofNullable(aCatch.getCertainty());
        result.validatedBy = Optional.ofNullable(aCatch.getValidatedBy());
        result.validatedAt = Optional.ofNullable(aCatch.getValidatedAt());
        return result;
    }

    private TripBean doGetTrip(UUID tripId, Trip entity) {
        TripBean result = new TripBean();
        result.createdOn = Optional.ofNullable(entity.getCreatedOn());
        result.id = entity.getId().toString();
        result.name = entity.getName();
        result.mode = entity.getMode();
        result.type = entity.getType();
        result.waterEntityId = entity.getWaterEntityId();
        // Points GPS de début/fin de sortie (#86) — champs NULL pour les sorties sans position.
        result.beginLatitude = Optional.ofNullable(entity.getBeginLatitude());
        result.beginLongitude = Optional.ofNullable(entity.getBeginLongitude());
        result.endLatitude = Optional.ofNullable(entity.getEndLatitude());
        result.endLongitude = Optional.ofNullable(entity.getEndLongitude());
        // Attribution hydrographique (#9) — champs NULL pour les sorties sans position.
        result.riverSectionId = Optional.ofNullable(entity.getRiverSectionId());
        result.snappedLatitude = Optional.ofNullable(entity.getSnappedLatitude());
        result.snappedLongitude = Optional.ofNullable(entity.getSnappedLongitude());
        result.hydroValidation = Optional.ofNullable(entity.getHydroValidation());
        result.date = entity.getBeginTimestamp().toLocalDate();
        result.startedAt = entity.getBeginTimestamp().toLocalTime().format(DateTimeFormatter.ofPattern(HOURS_AND_MINUTES));
        result.endDate = Optional.of(entity.getEndTimestamp().toLocalDate());
        result.finishedAt = entity.getEndTimestamp().toLocalTime().format(DateTimeFormatter.ofPattern(HOURS_AND_MINUTES));
        result.pauses = Optional.of(toPauseBeans(tripsDao.getPauses(tripId)));
        result.pauseMinutes = Optional.ofNullable(entity.getPauseMinutes());
        result.weatherId = Optional.ofNullable(entity.getWeatherId());

        result.speciesIds = tripsDao.getTripSpecies(tripId);
        result.allSpecies = Boolean.TRUE.equals(entity.getAllSpecies());
        result.techniqueIds = tripsDao.getTripTechniques(tripId);

        result.modifiableUntil = getModifiableUntil(entity);
        result.deletableUntil = getDeletableUntil(entity);

        List<Catch> catchs = catchsDao.listCatchs(tripId);
        Set<UUID> catchIds = catchs.stream()
                .map(Catch::getId)
                .collect(Collectors.toSet());
        ListMultimap<UUID, Integer> catchsWithPictures = catchsDao.getPictureIndexes(catchIds);
        Set<UUID> measurementPictures = catchsDao.getMeasurementPictures(catchIds);
        result.catchs = catchs.stream()
                .map(aCatch -> toCatchBean(aCatch, catchsWithPictures, measurementPictures))
                .sorted(CATCH_ORDERING_ON_CAUGHT_AT)
                .toList();
        return result;
    }
}
