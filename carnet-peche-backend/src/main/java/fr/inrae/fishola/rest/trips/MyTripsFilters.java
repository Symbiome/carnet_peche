package fr.inrae.fishola.rest.trips;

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

import java.util.List;
import java.util.UUID;

/**
 * Valeurs proposées pour filtrer « Mes sorties » (#416) : les sites pêchés et les années
 * où le pêcheur a au moins une sortie.
 *
 * @param spots sites pêchés, triés par nom
 * @param years années, de la plus récente à la plus ancienne
 */
public record MyTripsFilters(List<Spot> spots, List<Integer> years) {

    /**
     * Site pêché proposé dans le filtre.
     *
     * @param id   identifiant de l'entité hydrographique
     * @param name nom affiché au pêcheur
     */
    public record Spot(UUID id, String name) {
    }
}
