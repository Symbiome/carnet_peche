package fr.inrae.fishola.database;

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

import fr.inrae.fishola.rest.commune.CommuneResult;
import fr.inrae.fishola.rest.commune.ImmutableCommuneResult;
import fr.inrae.fishola.rest.hydro.GeoPoint;
import fr.inrae.fishola.rest.hydro.ImmutableGeoPoint;
import fr.inrae.fishola.rest.hydro.ImmutableNearbyWaterEntity;
import fr.inrae.fishola.rest.hydro.ImmutableWaterEntityAttribution;
import fr.inrae.fishola.rest.hydro.ImmutableWaterEntitySearchResult;
import fr.inrae.fishola.rest.hydro.NearbyWaterEntity;
import fr.inrae.fishola.rest.hydro.WaterEntityAttribution;
import fr.inrae.fishola.rest.hydro.WaterEntitySearchResult;
import fr.inrae.fishola.rest.referential.ImmutableWaterEntityName;
import fr.inrae.fishola.rest.referential.WaterEntityName;
import jakarta.inject.Singleton;
import org.jooq.Record;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Spatial searches over the hydrographic network. Queries the fine geometries
 * ({@code river_section} lines, {@code water_surface} polygons) rather than the
 * water entity centroid, since a river centroid is often kilometres away from
 * the angler.
 */
@Singleton
public class HydroSearchDao extends AbstractCarnetDao {

    // Point (ou géométrie) d'un cours d'eau situé dans la liste « autour de moi » ou
    // par commune : le point de l'entité le plus proche de la position recherchée.
    private static final String CLOSEST_POINT = "ST_SetSRID(ST_MakePoint(r.cp_lng, r.cp_lat), 4326)";

    // Cours d'eau d'une recherche par nom ou par id (#371) : point le plus proche de la
    // position du pêcheur (CTE « pos ») ; sans position, sa géométrie entière, qui n'a
    // une commune que si elle tient dans une seule.
    private static final String CLOSEST_POINT_TO_ANGLER_OR_WHOLE_GEOMETRY =
            "COALESCE(ST_ClosestPoint(we.geom, pos.g), we.geom)";

    // Position facultative du pêcheur ; NULL sans position. Bind order: lng, lat.
    private static final String ANGLER_POSITION_CTE =
            "WITH pos AS (SELECT ST_SetSRID(ST_MakePoint(?::float8, ?::float8), 4326) AS g) ";

    /**
     * Jointure de la commune d'une entité hydrographique, alias {@code com}.
     *
     * <p>Plan d'eau : commune de son centroïde. Cours d'eau (#371) : son centroïde peut
     * tomber loin du lieu de pêche (celui de l'Ain est dans le Jura) ; on prend la commune
     * de {@code flowingGeometry}, qui dépend de la requête.
     *
     * @param flowingGeometry expression SQL de la géométrie dont on cherche la commune
     *                        pour un cours d'eau
     * @return le fragment SQL {@code LEFT JOIN LATERAL}
     */
    private static String communeJoin(String flowingGeometry) {
        return "LEFT JOIN LATERAL ( "
                + "  SELECT cm.name, cm.code_postal FROM commune cm "
                + "  WHERE ST_Contains(cm.geom, CASE WHEN we.kind = 'FLOWING' THEN " + flowingGeometry
                + "    ELSE ST_SetSRID(ST_MakePoint(we.longitude, we.latitude), 4326) END) "
                + "  LIMIT 1 "
                + ") com ON true ";
    }

    // Nearby search: candidate river sections and water surfaces within the
    // metric radius, aggregated to the closest one per water entity (DISTINCT ON
    // ... ORDER BY dist), joined to water_entity for name/kind, ordered by
    // distance, paged. The ST_DWithin(geom::geography, ...) filters are index-
    // accelerated by the functional geography GIST indexes added in V1.1.0, and
    // exact in metres (no latitude approximation). Bind order: lng, lat,
    // radiusM, radiusM, kind, kind, limit, offset.
    private static final String NEARBY_SQL = ""
            + "WITH pt AS (SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326) AS g), "
            + "candidates AS ( "
            + "  SELECT rs.water_entity_id AS weid, "
            + "         ST_Distance(rs.geom::geography, pt.g::geography) AS dist, "
            + "         ST_ClosestPoint(rs.geom, pt.g) AS cp, "
            + "         rs.persistent AS persistent "
            + "  FROM river_section rs, pt "
            + "  WHERE ST_DWithin(rs.geom::geography, pt.g::geography, ?) "
            + "  UNION ALL "
            + "  SELECT ws.water_entity_id, "
            + "         ST_Distance(ws.geom::geography, pt.g::geography), "
            + "         ST_ClosestPoint(ws.geom, pt.g), "
            + "         NULL::boolean "
            + "  FROM water_surface ws, pt "
            + "  WHERE ST_DWithin(ws.geom::geography, pt.g::geography, ?) "
            + "), "
            + "ranked AS ( "
            + "  SELECT DISTINCT ON (weid) weid, dist, "
            + "         ST_Y(cp) AS cp_lat, ST_X(cp) AS cp_lng, persistent "
            + "  FROM candidates WHERE weid IS NOT NULL "
            + "  ORDER BY weid, dist "
            + ") "
            + "SELECT r.weid AS water_entity_id, we.name AS name, we.kind::text AS kind, "
            + "       r.dist AS distance_m, r.cp_lat AS cp_lat, r.cp_lng AS cp_lng, "
            + "       r.persistent AS persistent, "
            + "       com.name AS commune, com.code_postal AS code_postal "
            + "FROM ranked r JOIN water_entity we ON we.id = r.weid "
            // Commune de l'entité (#6/#15/#134, désambiguïsation des homonymes dans
            // la liste "autour de moi") : centroïde d'un plan d'eau, point d'un cours
            // d'eau le plus proche du pêcheur (#371).
            + communeJoin(CLOSEST_POINT)
            + "WHERE (?::text IS NULL OR we.kind::text = ?) "
            + "ORDER BY r.dist "
            + "LIMIT ? OFFSET ?";

    /**
     * Water entities whose fine geometry lies within {@code radiusM} metres of
     * the point, ordered by ascending distance.
     *
     * @param lat     latitude of the queried point (WGS 84)
     * @param lng     longitude of the queried point (WGS 84)
     * @param radiusM search radius in metres
     * @param kind    optional filter on the entity kind (STILL / FLOWING)
     * @param limit   page size
     * @param offset  page offset (rows to skip)
     */
    public List<NearbyWaterEntity> nearby(double lat, double lng, double radiusM,
                                          Optional<String> kind, int limit, int offset) {
        String kindFilter = kind.orElse(null);
        return withContext(context -> context
                .fetch(NEARBY_SQL, lng, lat, radiusM, radiusM, kindFilter, kindFilter, limit, offset)
                .map(HydroSearchDao::toNearby));
    }

    // Search key of a name: unaccented, lower-case, every run of non-alphanumeric
    // characters (hyphen, apostrophe, space...) collapsed to one space, leading
    // article dropped, so that « chalon sur saone » and « Chalon-sur-Saône »
    // share the same key, as do « rhone » and « le Rhône » (BD TOPO names
    // carry their article: « l'Arve », « la Saône ») (#197).
    private static String searchKey(String expression) {
        return "regexp_replace(btrim(regexp_replace(lower(f_unaccent(" + expression + ")), "
                + "'[^a-z0-9]+', ' ', 'g')), '^(le|la|les|l) ', '')";
    }

    // Relevance ordering shared by every name search (#197): exact match, then
    // name starting with the query, then query found as a whole word, then any
    // other match; ties broken by trigram similarity then by the shortest name
    // (« Lyon » before « Lyons-la-Forêt »). Consumes RELEVANCE_BINDS binds of
    // the query.
    private static final int RELEVANCE_BINDS = 4;

    private static String relevanceOrderBy(String column) {
        String name = searchKey(column);
        String term = searchKey("?");
        return "ORDER BY CASE "
                + "  WHEN " + name + " = " + term + " THEN 0 "
                + "  WHEN " + name + " LIKE " + term + " || '%' THEN 1 "
                + "  WHEN ' ' || " + name + " || ' ' LIKE '% ' || " + term + " || ' %' THEN 2 "
                + "  ELSE 3 END, "
                + "similarity(f_unaccent(" + column + "), f_unaccent(?)) DESC, "
                + "length(" + column + "), " + column + " ";
    }

    // Accent-insensitive, typo-tolerant name search: a substring match
    // (ILIKE '%q%') OR a trigram-similar match (%), both on f_unaccent(name) so
    // they use the functional GIN index (V1.1.2), ranked by relevanceOrderBy.
    // Bind order: q (ILIKE where), q (% where), q x RELEVANCE_BINDS, limit.
    private static final String SEARCH_COMMUNES_SQL = ""
            + "SELECT insee_com, name, latitude, longitude "
            + "FROM commune "
            + "WHERE f_unaccent(name) ILIKE '%' || f_unaccent(?) || '%' "
            + "   OR f_unaccent(name) % f_unaccent(?) "
            + relevanceOrderBy("name")
            + "LIMIT ?";

    /**
     * Communes matching the textual query (accent-insensitive, typo-tolerant),
     * exact matches first, then prefix, whole-word and similar matches.
     */
    public List<CommuneResult> searchCommunes(String query, int limit) {
        String q = forSearch(query);
        return withContext(context -> context
                .fetch(SEARCH_COMMUNES_SQL, searchBinds(q, List.of(), limit))
                .map(rec -> (CommuneResult) ImmutableCommuneResult.builder()
                        .insee(rec.get("insee_com", String.class))
                        .name(rec.get("name", String.class))
                        .centroid(ImmutableGeoPoint.builder()
                                .lat(rec.get("latitude", Double.class))
                                .lng(rec.get("longitude", Double.class))
                                .build())
                        .build()));
    }

    // Départements traversés par un cours d'eau sans commune (#371), affichés à la
    // place de la commune. Contours exacts, pas water_entity_department qui inclut le
    // buffer staff ; calculés pour ces seuls cours d'eau, le coût dépendant de leur
    // longueur. Le département principal couvre un référentiel départements absent.
    private static final String DEPARTMENTS_COLUMN = "CASE WHEN we.kind = 'FLOWING' AND com.name IS NULL "
            + "THEN ARRAY(SELECT d.code FROM departement d WHERE ST_Intersects(d.geom, we.geom) "
            + "  UNION SELECT we.department WHERE we.department IS NOT NULL ORDER BY 1) "
            + "ELSE ARRAY[]::varchar[] END AS departments ";

    // Water entity name search, accent-insensitive and typo-tolerant (same
    // strategy as communes), with an optional kind filter and only entities that
    // have a geometry (so a centroid is available). Bind order: lng, lat (angler
    // position, nullable), q (ILIKE where), q (% where), kind, kind,
    // q x RELEVANCE_BINDS, limit.
    private static final String SEARCH_ENTITIES_SQL = ""
            + ANGLER_POSITION_CTE
            + "SELECT we.id, we.name, we.kind::text AS kind, we.latitude, we.longitude, "
            + "       we.department, com.name AS commune, com.code_postal AS code_postal, "
            + DEPARTMENTS_COLUMN
            + "FROM water_entity we CROSS JOIN pos "
            // Commune de l'entité (#6/#15, désambiguïsation des homonymes, #371 pour les
            // cours d'eau) ; NULL si le référentiel commune ne couvre pas la zone.
            + communeJoin(CLOSEST_POINT_TO_ANGLER_OR_WHOLE_GEOMETRY)
            + "WHERE we.geom IS NOT NULL "
            + "  AND (f_unaccent(we.name) ILIKE '%' || f_unaccent(?) || '%' "
            + "       OR f_unaccent(we.name) % f_unaccent(?)) "
            + "  AND (?::text IS NULL OR we.kind::text = ?) "
            + relevanceOrderBy("we.name")
            + "LIMIT ?";

    // Résolution commune/CP d'une entité par son id (#15, « résolution
    // universelle »). Même LATERAL join que la recherche, mais ciblé sur un id :
    // sert à afficher la commune quand l'entité est choisie hors recherche
    // (tap carte, mode liste). On exige lat/lng non nuls (centroïde requis par
    // le bean, et une entité tapable/proche a toujours une géométrie). Bind order:
    // lng, lat (angler position, nullable), id.
    private static final String FIND_BY_ID_SQL = ""
            + ANGLER_POSITION_CTE
            + "SELECT we.id, we.name, we.kind::text AS kind, we.latitude, we.longitude, "
            + "       we.department, com.name AS commune, com.code_postal AS code_postal, "
            + DEPARTMENTS_COLUMN
            + "FROM water_entity we CROSS JOIN pos "
            + communeJoin(CLOSEST_POINT_TO_ANGLER_OR_WHOLE_GEOMETRY)
            + "WHERE we.id = ? "
            + "  AND we.latitude IS NOT NULL AND we.longitude IS NOT NULL "
            + "LIMIT 1";

    /**
     * Resolves a single water entity by id, enriched with its commune and postal
     * code (#15). Empty if the id is unknown or the entity has no centroid.
     */
    public Optional<WaterEntitySearchResult> findById(UUID id, Optional<GeoPoint> anglerPosition) {
        return withContext(context -> context
                .fetch(FIND_BY_ID_SQL, lng(anglerPosition), lat(anglerPosition), id)
                .map(HydroSearchDao::toSearchResult))
                .stream().findFirst();
    }

    private static WaterEntitySearchResult toSearchResult(Record rec) {
        return ImmutableWaterEntitySearchResult.builder()
                .waterEntityId(rec.get("id", UUID.class))
                .name(rec.get("name", String.class))
                .kind(rec.get("kind", String.class))
                .centroid(ImmutableGeoPoint.builder()
                        .lat(rec.get("latitude", Double.class))
                        .lng(rec.get("longitude", Double.class))
                        .build())
                .commune(Optional.ofNullable(rec.get("commune", String.class)))
                .codePostal(Optional.ofNullable(rec.get("code_postal", String.class)))
                .department(Optional.ofNullable(rec.get("department", String.class)))
                .departments(List.of(rec.get("departments", String[].class)))
                .build();
    }

    private static Double lng(Optional<GeoPoint> position) {
        return position.map(GeoPoint::lng).orElse(null);
    }

    private static Double lat(Optional<GeoPoint> position) {
        return position.map(GeoPoint::lat).orElse(null);
    }

    /**
     * Water entities matching the textual query (accent-insensitive, typo-
     * tolerant), optionally filtered by kind, exact matches first, then
     * prefix, whole-word and similar matches.
     */
    public List<WaterEntitySearchResult> searchWaterEntities(String query, Optional<String> kind, int limit,
                                                             Optional<GeoPoint> anglerPosition) {
        String q = forSearch(query);
        String kindFilter = kind.orElse(null);
        List<Object> binds = new ArrayList<>(Arrays.asList(lng(anglerPosition), lat(anglerPosition)));
        binds.addAll(Arrays.asList(searchBinds(q, Arrays.<Object>asList(kindFilter, kindFilter), limit)));
        return withContext(context -> context
                .fetch(SEARCH_ENTITIES_SQL, binds.toArray())
                .map(HydroSearchDao::toSearchResult));
    }

    /**
     * Minimal (id + name only) variant of {@link #searchWaterEntities}, optionally
     * scoped to a set of departments (staff perimeter, #159, buffered #231). Backs the operator
     * back-office trip/catch entry forms, which reference the entity only by id
     * and never read kind/centroid/commune — unlike the mobile search, no
     * {@code geom IS NOT NULL} requirement either, for consistency with
     * {@link fr.inrae.fishola.database.ReferentialDao#listWaterEntityNames()}.
     *
     * @param departmentCodes empty means unrestricted (national admin)
     */
    public List<WaterEntityName> searchWaterEntityNames(String query, Set<String> departmentCodes, int limit) {
        return searchWaterEntityNames(query, departmentCodes, limit, null);
    }

    /**
     * Same as {@link #searchWaterEntityNames(String, Set, int)}, with the matching
     * favorites of a staff account ranked first (#236).
     *
     * @param departmentCodes empty means unrestricted (national admin)
     * @param favoritesOfAdminId staff account whose favorites come first, null for none
     */
    public List<WaterEntityName> searchWaterEntityNames(String query, Set<String> departmentCodes, int limit,
                                                        UUID favoritesOfAdminId) {
        String q = forSearch(query);
        boolean scoped = !departmentCodes.isEmpty();
        String departmentClause = scoped
                ? "AND EXISTS (SELECT 1 FROM water_entity_department wed WHERE wed.water_entity_id = we.id "
                        + "AND wed.department_code IN ("
                        + departmentCodes.stream().map(d -> "?").collect(Collectors.joining(",")) + ")) "
                : "";
        String sql = "SELECT we.id, we.name, we.department, com.name AS commune "
                + "FROM water_entity we "
                // Commune de l'entité : départage les homonymes d'un même département
                // (#230) ; un cours d'eau n'en a que s'il tient dans une seule (#371).
                + communeJoin("we.geom")
                + "LEFT JOIN fishola_admin_favorite_water_entity fav "
                + "  ON fav.water_entity_id = we.id AND fav.fishola_admin_id = ?::uuid "
                + "WHERE (f_unaccent(we.name) ILIKE '%' || f_unaccent(?) || '%' "
                + "       OR f_unaccent(we.name) % f_unaccent(?)) "
                + departmentClause
                + relevanceOrderBy("we.name").replaceFirst("ORDER BY ", "ORDER BY (fav.water_entity_id IS NULL), ")
                + "LIMIT ?";
        List<Object> binds = new ArrayList<>();
        binds.add(favoritesOfAdminId);
        binds.addAll(Arrays.asList(searchBinds(q, new ArrayList<>(departmentCodes), limit)));
        return withContext(context -> context
                .fetch(sql, binds.toArray())
                .map(rec -> (WaterEntityName) ImmutableWaterEntityName.builder()
                        .id(rec.get("id", UUID.class))
                        .name(rec.get("name", String.class))
                        .department(Optional.ofNullable(rec.get("department", String.class)))
                        .commune(Optional.ofNullable(rec.get("commune", String.class)))
                        .build()));
    }

    // Water entities intersecting a commune (or within `bufferM` of its boundary,
    // for anglers near the commune edge), closest section/surface per entity,
    // distance/closest point computed against the commune centroid for ordering.
    // Bind order: insee, bufferM (river), bufferM (surface).
    private static final String BY_COMMUNE_SQL = ""
            + "WITH c AS (SELECT geom, ST_Centroid(geom) AS ctr FROM commune WHERE insee_com = ?), "
            + "candidates AS ( "
            + "  SELECT rs.water_entity_id AS weid, "
            + "         ST_Distance(rs.geom::geography, c.ctr::geography) AS dist, "
            + "         ST_ClosestPoint(rs.geom, c.ctr) AS cp, "
            + "         rs.persistent AS persistent "
            + "  FROM river_section rs, c "
            + "  WHERE ST_DWithin(rs.geom::geography, c.geom::geography, ?) "
            + "  UNION ALL "
            + "  SELECT ws.water_entity_id, "
            + "         ST_Distance(ws.geom::geography, c.ctr::geography), "
            + "         ST_ClosestPoint(ws.geom, c.ctr), "
            + "         NULL::boolean "
            + "  FROM water_surface ws, c "
            + "  WHERE ST_DWithin(ws.geom::geography, c.geom::geography, ?) "
            + "), "
            + "ranked AS ( "
            + "  SELECT DISTINCT ON (weid) weid, dist, "
            + "         ST_Y(cp) AS cp_lat, ST_X(cp) AS cp_lng, persistent "
            + "  FROM candidates WHERE weid IS NOT NULL "
            + "  ORDER BY weid, dist "
            + ") "
            + "SELECT r.weid AS water_entity_id, we.name AS name, we.kind::text AS kind, "
            + "       r.dist AS distance_m, r.cp_lat AS cp_lat, r.cp_lng AS cp_lng, "
            + "       r.persistent AS persistent, "
            + "       com.name AS commune, com.code_postal AS code_postal "
            + "FROM ranked r JOIN water_entity we ON we.id = r.weid "
            // Commune de l'entité (#134) : peut différer de la commune recherchée,
            // une entité proche de sa frontière peut avoir son centroïde ailleurs. Pour
            // un cours d'eau, point le plus proche du centre de la commune recherchée (#371).
            // Alias "cm" (pas "c") : la CTE "c" ci-dessus est la commune recherchée.
            + communeJoin(CLOSEST_POINT)
            + "ORDER BY r.dist";

    /**
     * Water entities located in (or within {@code bufferM} of) the commune
     * identified by its INSEE code, ordered by distance to the commune centroid.
     */
    public List<NearbyWaterEntity> findWaterEntitiesByCommune(String insee, double bufferM) {
        return withContext(context -> context
                .fetch(BY_COMMUNE_SQL, insee, bufferM, bufferM)
                .map(HydroSearchDao::toNearby));
    }

    // Strips LIKE metacharacters (% _ \) from a user search term so it cannot
    // inject ILIKE wildcards; entity / commune names never contain them.
    private static String forSearch(String query) {
        return query == null ? "" : query.replaceAll("[%_\\\\]", "");
    }

    // Binds of a name search, in SQL order: q (ILIKE where), q (% where), the
    // query-specific filter binds, q x RELEVANCE_BINDS, limit.
    private static Object[] searchBinds(String q, List<Object> filterBinds, int limit) {
        List<Object> binds = new ArrayList<>();
        binds.add(q);
        binds.add(q);
        binds.addAll(filterBinds);
        binds.addAll(Collections.nCopies(RELEVANCE_BINDS, q));
        binds.add(limit);
        return binds.toArray();
    }

    // Mapbox Vector Tile of the hydrographic network for a slippy-map tile
    // (z/x/y). Two layers in one tile: river_section (lines: entity id, name,
    // persistent) and water_surface (polygons: entity id, name). PostGIS builds
    // each layer with ST_AsMVT and the two single-layer tiles are concatenated
    // (valid per the MVT/protobuf repeated-Layer encoding). The bounding-box
    // prefilter is expressed in 4326 (r.geom && ST_Transform(env,4326)) so it
    // uses the existing GIST(geom) index; ST_AsMVTGeom then works in 3857.
    // LEFT JOIN water_entity (not INNER): most of the imported BD TOPO network
    // has no resolved water_entity_id yet (referential linking is a separate,
    // incomplete step), and an INNER JOIN silently dropped that majority from
    // the tile entirely — rendering it invisible and untappable on the map.
    // Unlinked features carry a NULL water_entity_id/name (ST_AsMVT omits NULL
    // properties, so the client sees them as absent); the click handler already
    // treats a missing id as a free point and routes it through the attribution
    // flow, and the hover tooltip already falls back to "Sans nom".
    // Bind order: z, x, y.
    private static final String HYDRO_TILE_SQL = ""
            + "WITH env AS (SELECT ST_TileEnvelope(?, ?, ?) AS g), "
            + "rs AS ( "
            + "  SELECT ST_AsMVTGeom(ST_Transform(r.geom, 3857), env.g, 4096, 64, true) AS geom, "
            + "         r.water_entity_id::text AS water_entity_id, we.name AS name, r.persistent AS persistent "
            + "  FROM river_section r LEFT JOIN water_entity we ON we.id = r.water_entity_id, env "
            + "  WHERE r.geom && ST_Transform(env.g, 4326) "
            + "), "
            + "ws AS ( "
            + "  SELECT ST_AsMVTGeom(ST_Transform(s.geom, 3857), env.g, 4096, 64, true) AS geom, "
            + "         s.water_entity_id::text AS water_entity_id, we.name AS name "
            + "  FROM water_surface s LEFT JOIN water_entity we ON we.id = s.water_entity_id, env "
            + "  WHERE s.geom && ST_Transform(env.g, 4326) "
            + ") "
            + "SELECT coalesce((SELECT ST_AsMVT(rs.*, 'river_section') FROM rs WHERE geom IS NOT NULL), ''::bytea) "
            + "    || coalesce((SELECT ST_AsMVT(ws.*, 'water_surface') FROM ws WHERE geom IS NOT NULL), ''::bytea) AS tile";

    /**
     * Mapbox Vector Tile (protobuf) of the hydro network for the given slippy-map
     * tile. Empty (zero-length) when the tile covers no feature.
     */
    public byte[] getHydroTile(int z, int x, int y) {
        return withContext(context -> {
            Record rec = context.fetchOne(HYDRO_TILE_SQL, z, x, y);
            byte[] tile = rec == null ? null : rec.get("tile", byte[].class);
            return tile == null ? new byte[0] : tile;
        });
    }

    // Shared mapping of a nearby/by-commune result row to the DTO.
    // ----- Trip hydrographic attribution (#9) -------------------------------

    // Generous fixed radius for the attribution proposal: the angler's pin is
    // expected close to the water, but GPS drift / bank distance warrant slack.
    private static final double ATTRIBUTION_RADIUS_M = 5000.0;

    // Same spatial logic as NEARBY_SQL but (a) carries the closest river_section
    // id (to fill trip.river_section_id), (b) no kind filter, (c) fixed radius.
    // Bind order: lng, lat, radius, radius, limit.
    private static final String ATTRIBUTION_SQL = ""
            + "WITH pt AS (SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326) AS g), "
            + "candidates AS ( "
            + "  SELECT rs.water_entity_id AS weid, rs.id AS rsid, "
            + "         ST_Distance(rs.geom::geography, pt.g::geography) AS dist, "
            + "         ST_ClosestPoint(rs.geom, pt.g) AS cp, "
            + "         rs.persistent AS persistent "
            + "  FROM river_section rs, pt "
            + "  WHERE ST_DWithin(rs.geom::geography, pt.g::geography, ?) "
            + "  UNION ALL "
            + "  SELECT ws.water_entity_id, NULL::uuid, "
            + "         ST_Distance(ws.geom::geography, pt.g::geography), "
            + "         ST_ClosestPoint(ws.geom, pt.g), "
            + "         NULL::boolean "
            + "  FROM water_surface ws, pt "
            + "  WHERE ST_DWithin(ws.geom::geography, pt.g::geography, ?) "
            + "), "
            + "ranked AS ( "
            + "  SELECT DISTINCT ON (weid) weid, rsid, dist, "
            + "         ST_Y(cp) AS cp_lat, ST_X(cp) AS cp_lng, persistent "
            + "  FROM candidates WHERE weid IS NOT NULL "
            + "  ORDER BY weid, dist "
            + ") "
            + "SELECT r.weid AS water_entity_id, we.name AS name, we.kind::text AS kind, "
            + "       r.dist AS distance_m, r.cp_lat AS cp_lat, r.cp_lng AS cp_lng, "
            + "       r.persistent AS persistent, r.rsid AS river_section_id "
            + "FROM ranked r JOIN water_entity we ON we.id = r.weid "
            + "ORDER BY r.dist "
            + "LIMIT ?";

    // Snap a point onto the CHOSEN entity's geometry: closest point + closest
    // river section (null for still waters). Candidates are rows explicitly
    // linked to the chosen entity, PLUS unlinked rows (water_entity_id IS NULL):
    // referential linking only resolved a minority of the imported BD TOPO
    // network (~35% of river_sections, ~6% of water_surfaces), so the segment
    // actually under the user's tap is very often unlinked even though it is
    // the same physical watercourse as the chosen (named) entity. Excluding a
    // DIFFERENT entity's own linked rows keeps this safe for the OVERRIDDEN
    // case (the user's explicit alternative choice is never overridden back
    // onto the algorithm's top pick). Bounded by the SAME radius as the
    // proposal (a) so the ST_DWithin is index-accelerated by the geography
    // GIST (no France-scale seq scan), and (b) so an entity too far to be
    // proposed is not snapped onto with an aberrant projected point — beyond
    // the radius the trip keeps NULL hydro fields, consistent with the
    // CONFIRMED/OVERRIDDEN decision below.
    // Bind: lng, lat, entityId, radius, entityId, radius.
    private static final String SNAP_FOR_ENTITY_SQL = ""
            + "WITH pt AS (SELECT ST_SetSRID(ST_MakePoint(?, ?), 4326) AS g), "
            + "candidates AS ( "
            + "  SELECT rs.id AS rsid, "
            + "         ST_Distance(rs.geom::geography, pt.g::geography) AS dist, "
            + "         ST_ClosestPoint(rs.geom, pt.g) AS cp "
            + "  FROM river_section rs, pt "
            + "  WHERE (rs.water_entity_id = ? OR rs.water_entity_id IS NULL) "
            + "    AND ST_DWithin(rs.geom::geography, pt.g::geography, ?) "
            + "  UNION ALL "
            + "  SELECT NULL::uuid, "
            + "         ST_Distance(ws.geom::geography, pt.g::geography), "
            + "         ST_ClosestPoint(ws.geom, pt.g) "
            + "  FROM water_surface ws, pt "
            + "  WHERE (ws.water_entity_id = ? OR ws.water_entity_id IS NULL) "
            + "    AND ST_DWithin(ws.geom::geography, pt.g::geography, ?) "
            + ") "
            + "SELECT rsid, ST_Y(cp) AS cp_lat, ST_X(cp) AS cp_lng, dist "
            + "FROM candidates ORDER BY dist LIMIT 1";

    /**
     * Closest water entities to a point (proposal + alternatives), within
     * {@link #ATTRIBUTION_RADIUS_M}, ordered by distance. The caller takes the
     * first as the proposal and the rest as alternatives (#9).
     */
    public List<WaterEntityAttribution> attribution(double lat, double lng, int limit) {
        return withContext(context -> context
                .fetch(ATTRIBUTION_SQL, lng, lat, ATTRIBUTION_RADIUS_M, ATTRIBUTION_RADIUS_M, limit)
                .map(HydroSearchDao::toAttribution));
    }

    /**
     * Server-side recompute of a trip's hydrographic attribution (#9): snaps the
     * saved point onto the chosen entity (projected point + river section), and
     * marks the choice CONFIRMED when the chosen entity is also the closest one,
     * OVERRIDDEN otherwise. Empty when the chosen entity has no geometry at all
     * (nothing to snap onto) — the trip then keeps NULL hydro fields.
     */
    public Optional<TripAttribution> computeTripAttribution(double lat, double lng, UUID chosenEntityId) {
        List<EntitySnap> snaps = withContext(context -> context
                .fetch(SNAP_FOR_ENTITY_SQL, lng, lat,
                        chosenEntityId, ATTRIBUTION_RADIUS_M, chosenEntityId, ATTRIBUTION_RADIUS_M)
                .map(HydroSearchDao::toEntitySnap));
        if (snaps.isEmpty()) {
            return Optional.empty();
        }
        EntitySnap snap = snaps.get(0);
        Optional<UUID> nearest = attribution(lat, lng, 1).stream()
                .findFirst()
                .map(WaterEntityAttribution::waterEntityId);
        String validation = nearest.map(chosenEntityId::equals).orElse(false)
                ? "CONFIRMED" : "OVERRIDDEN";
        return Optional.of(new TripAttribution(snap.lat(), snap.lng(), snap.riverSectionId(), validation));
    }

    private static WaterEntityAttribution toAttribution(Record rec) {
        return ImmutableWaterEntityAttribution.builder()
                .waterEntityId(rec.get("water_entity_id", UUID.class))
                .name(rec.get("name", String.class))
                .kind(rec.get("kind", String.class))
                .distanceM(rec.get("distance_m", Double.class))
                .closestPoint(ImmutableGeoPoint.builder()
                        .lat(rec.get("cp_lat", Double.class))
                        .lng(rec.get("cp_lng", Double.class))
                        .build())
                .riverSectionId(Optional.ofNullable(rec.get("river_section_id", UUID.class)))
                .persistent(Optional.ofNullable(rec.get("persistent", Boolean.class)))
                .build();
    }

    private static EntitySnap toEntitySnap(Record rec) {
        return new EntitySnap(
                rec.get("cp_lat", Double.class),
                rec.get("cp_lng", Double.class),
                rec.get("rsid", UUID.class));
    }

    /**
     * Code of the department containing a point (spatial join on {@code departement.geom}),
     * empty outside every department. Same rule as the trip department stamping (#159).
     */
    public Optional<String> departmentAt(double lat, double lng) {
        return withContext(context -> context
                .fetchOptional("SELECT d.code FROM departement d"
                                + " WHERE ST_Contains(d.geom, ST_SetSRID(ST_MakePoint(?, ?), 4326)) LIMIT 1",
                        lng, lat)
                .map(rec -> rec.get("code", String.class)));
    }

    /** A point snapped onto a chosen entity ({@code riverSectionId} null for still waters). */
    public record EntitySnap(double lat, double lng, UUID riverSectionId) {}

    /** Result of the server-side trip attribution recompute (#9). */
    public record TripAttribution(double snappedLat, double snappedLng,
                                  UUID riverSectionId, String hydroValidation) {}

    private static NearbyWaterEntity toNearby(Record rec) {
        return ImmutableNearbyWaterEntity.builder()
                .waterEntityId(rec.get("water_entity_id", UUID.class))
                .name(rec.get("name", String.class))
                .kind(rec.get("kind", String.class))
                .distanceM(rec.get("distance_m", Double.class))
                .closestPoint(ImmutableGeoPoint.builder()
                        .lat(rec.get("cp_lat", Double.class))
                        .lng(rec.get("cp_lng", Double.class))
                        .build())
                .persistent(Optional.ofNullable(rec.get("persistent", Boolean.class)))
                .commune(Optional.ofNullable(rec.get("commune", String.class)))
                .codePostal(Optional.ofNullable(rec.get("code_postal", String.class)))
                .build();
    }
}
