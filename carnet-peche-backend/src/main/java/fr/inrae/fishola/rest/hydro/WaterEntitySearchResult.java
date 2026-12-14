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

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import fr.inrae.fishola.ImmutableObject;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * A water entity matched by textual search. Result item of
 * {@code GET /api/v1/waterEntities/search}. Carries the centroid so the mobile
 * can centre the map on selection without a second request.
 */
@ImmutableObject
@JsonSerialize(as = ImmutableWaterEntitySearchResult.class)
public interface WaterEntitySearchResult {

    UUID waterEntityId();

    String name();

    /** STILL or FLOWING. */
    String kind();

    /** Centroid of the entity geometry. */
    GeoPoint centroid();

    /**
     * Commune de l'entité (#6), pour départager les homonymes dans l'autocomplete :
     * celle du centroïde d'un plan d'eau ; pour un cours d'eau (#371), celle de son
     * point le plus proche du pêcheur, ou sans position celle qui le contient en
     * entier. Empty si aucune commune ne correspond (référentiel partiel, cours
     * d'eau traversant plusieurs communes sans position du pêcheur).
     */
    Optional<String> commune();

    /** Code postal principal de la commune (#15). Empty si non couvert. */
    Optional<String> codePostal();

    /**
     * Département de l'entité ({@code water_entity.department}), affiché à côté
     * du nom des homonymes (#230). Empty si inconnu.
     */
    Optional<String> department();

    /**
     * Départements traversés par l'entité ({@code water_entity_department}),
     * affichés pour un cours d'eau sans commune (#371). Vide si inconnus.
     */
    List<String> departments();
}
