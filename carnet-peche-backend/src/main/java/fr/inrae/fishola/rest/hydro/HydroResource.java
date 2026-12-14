package fr.inrae.fishola.rest.hydro;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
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

import com.google.common.base.Preconditions;
import fr.inrae.fishola.database.HydroSearchDao;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.UserIdAndRenewal;
import jakarta.inject.Inject;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Spatial endpoints over the hydrographic network (water entities, river
 * sections, water surfaces). First spatial API of the backend — underpins the
 * "water bodies around me" user story (note Q1) and the trip hydrographic
 * validation (#9).
 */
@Path("/api/v1/waterEntities")
@Produces(MediaType.APPLICATION_JSON)
public class HydroResource extends AbstractCarnetResource {

    // Defaults / bounds mirrored in the parameter validation below.
    private static final double MAX_RADIUS_M = 20000.0;
    private static final int MAX_PAGE_SIZE = 100;
    // Bounds pageNumber so pageNumber * pageSize cannot overflow int (which would
    // yield a negative OFFSET rejected by PostgreSQL → 500 instead of 400).
    private static final int MAX_PAGE_NUMBER = 10000;
    private static final int MAX_SEARCH_LIMIT = 50;
    // Proposal + up to 3 alternatives for the trip attribution (#9).
    private static final int ATTRIBUTION_LIMIT = 4;

    @Inject
    protected HydroSearchDao hydroSearchDao;

    /**
     * Water entities near a point, ordered by distance. Authenticated (no
     * personal data, but avoids anonymous scraping of the referential).
     */
    @GET
    @Path("/nearby")
    public Response nearby(@QueryParam("lat") Double lat,
                           @QueryParam("lng") Double lng,
                           @QueryParam("radiusM") @DefaultValue("2000") double radiusM,
                           @QueryParam("kind") String kind,
                           @QueryParam("pageNumber") @DefaultValue("0") int pageNumber,
                           @QueryParam("pageSize") @DefaultValue("20") int pageSize) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();

        Preconditions.checkArgument(lat != null && lng != null,
                "Les paramètres lat et lng sont obligatoires.");
        Preconditions.checkArgument(lat >= -90 && lat <= 90,
                "lat doit être compris entre -90 et 90.");
        Preconditions.checkArgument(lng >= -180 && lng <= 180,
                "lng doit être compris entre -180 et 180.");
        Preconditions.checkArgument(radiusM > 0 && radiusM <= MAX_RADIUS_M,
                "radiusM doit être dans l'intervalle ]0, " + (long) MAX_RADIUS_M + "].");
        Preconditions.checkArgument(pageNumber >= 0 && pageNumber <= MAX_PAGE_NUMBER,
                "pageNumber doit être dans l'intervalle [0, " + MAX_PAGE_NUMBER + "].");
        Preconditions.checkArgument(pageSize > 0 && pageSize <= MAX_PAGE_SIZE,
                "pageSize doit être dans l'intervalle [1, " + MAX_PAGE_SIZE + "].");

        Optional<String> kindFilter = Optional.ofNullable(kind)
                .map(k -> k.trim().toUpperCase(Locale.ROOT))
                .filter(k -> !k.isEmpty());
        kindFilter.ifPresent(k -> Preconditions.checkArgument(
                k.equals("STILL") || k.equals("FLOWING"),
                "kind doit valoir STILL ou FLOWING."));

        int offset = pageNumber * pageSize;
        List<NearbyWaterEntity> result =
                hydroSearchDao.nearby(lat, lng, radiusM, kindFilter, pageSize, offset);
        return wrapEntity(result, userIdAndRenewal);
    }

    /**
     * Water entities in (or within {@code bufferM} of) a commune, ordered by
     * distance to the commune centroid. Authenticated.
     */
    @GET
    @Path("/byCommune")
    public Response byCommune(@QueryParam("insee") String insee,
                             @QueryParam("bufferM") @DefaultValue("500") double bufferM) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();

        Preconditions.checkArgument(insee != null && !insee.isBlank(),
                "Le paramètre insee est obligatoire.");
        Preconditions.checkArgument(bufferM >= 0 && bufferM <= MAX_RADIUS_M,
                "bufferM doit être dans l'intervalle [0, " + (long) MAX_RADIUS_M + "].");

        List<NearbyWaterEntity> result =
                hydroSearchDao.findWaterEntitiesByCommune(insee.trim(), bufferM);
        return wrapEntity(result, userIdAndRenewal);
    }

    /**
     * Water entities matching a textual query (accent-insensitive, typo-
     * tolerant), for the mobile autocomplete. Authenticated.
     */
    @GET
    @Path("/search")
    public Response search(@QueryParam("q") String q,
                           @QueryParam("kind") String kind,
                           @QueryParam("limit") @DefaultValue("15") int limit,
                           @QueryParam("lat") Double lat,
                           @QueryParam("lng") Double lng) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();

        Preconditions.checkArgument(q != null && q.trim().length() >= 2,
                "Le paramètre q doit contenir au moins 2 caractères.");
        Preconditions.checkArgument(limit > 0 && limit <= MAX_SEARCH_LIMIT,
                "limit doit être dans l'intervalle [1, " + MAX_SEARCH_LIMIT + "].");

        Optional<String> kindFilter = Optional.ofNullable(kind)
                .map(k -> k.trim().toUpperCase(Locale.ROOT))
                .filter(k -> !k.isEmpty());
        kindFilter.ifPresent(k -> Preconditions.checkArgument(
                k.equals("STILL") || k.equals("FLOWING"),
                "kind doit valoir STILL ou FLOWING."));

        List<WaterEntitySearchResult> result =
                hydroSearchDao.searchWaterEntities(q.trim(), kindFilter, limit, anglerPosition(lat, lng));
        return wrapEntity(result, userIdAndRenewal);
    }

    /**
     * Proposes the water entity to attach a fishing session to, from a point:
     * the closest one plus a few alternatives the user can pick instead. Feeds
     * the confirmation step of the trip hydrographic validation (#9).
     * Authenticated.
     */
    @GET
    @Path("/attribution")
    public Response attribution(@QueryParam("lat") Double lat,
                                @QueryParam("lng") Double lng) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();

        Preconditions.checkArgument(lat != null && lng != null,
                "Les paramètres lat et lng sont obligatoires.");
        Preconditions.checkArgument(lat >= -90 && lat <= 90,
                "lat doit être compris entre -90 et 90.");
        Preconditions.checkArgument(lng >= -180 && lng <= 180,
                "lng doit être compris entre -180 et 180.");

        List<WaterEntityAttribution> candidates =
                hydroSearchDao.attribution(lat, lng, ATTRIBUTION_LIMIT);
        AttributionResponse response = ImmutableAttributionResponse.builder()
                .proposal(candidates.stream().findFirst())
                .alternatives(candidates.stream().skip(1).toList())
                .build();
        return wrapEntity(response, userIdAndRenewal);
    }

    /**
     * Resolves a single water entity by id, enriched with commune and postal
     * code (#15). Lets the mobile show the commune/CP when the entity is chosen
     * outside textual search (map tap, "around me" list), where the referential
     * objects carry no commune. 404 if the id is unknown. Authenticated.
     *
     * <p>Declared last and with a UUID-typed path param so it never shadows the
     * literal sub-paths above (/nearby, /search…).
     */
    @GET
    @Path("/{id}")
    public Response getById(@PathParam("id") UUID id,
                            @QueryParam("lat") Double lat,
                            @QueryParam("lng") Double lng) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();

        Optional<WaterEntitySearchResult> entity = hydroSearchDao.findById(id, anglerPosition(lat, lng));
        return entity
                .map(e -> wrapEntity(e, userIdAndRenewal))
                .orElseGet(() -> Response.status(Response.Status.NOT_FOUND).build());
    }

    /**
     * Position facultative du pêcheur, qui situe un cours d'eau dans la commune où il
     * pêche (#371).
     *
     * @param lat latitude, ou null
     * @param lng longitude, ou null
     * @return la position si les deux coordonnées sont fournies et valides, sinon vide
     */
    private static Optional<GeoPoint> anglerPosition(Double lat, Double lng) {
        if (lat == null || lng == null) {
            return Optional.empty();
        }
        Preconditions.checkArgument(lat >= -90 && lat <= 90,
                "lat doit être compris entre -90 et 90.");
        Preconditions.checkArgument(lng >= -180 && lng <= 180,
                "lng doit être compris entre -180 et 180.");
        return Optional.of(ImmutableGeoPoint.builder().lat(lat).lng(lng).build());
    }
}
