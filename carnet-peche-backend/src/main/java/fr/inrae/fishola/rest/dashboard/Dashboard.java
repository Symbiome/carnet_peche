package fr.inrae.fishola.rest.dashboard;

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

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import fr.inrae.fishola.ImmutableObject;
import fr.inrae.fishola.entities.enums.Maillage;
import fr.inrae.fishola.rest.trips.CatchBean;
import fr.inrae.fishola.rest.trips.PicturePerTripBean;
import org.apache.commons.lang3.tuple.Pair;

import java.time.Month;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@ImmutableObject
@JsonSerialize(as = ImmutableDashboard.class)
public interface Dashboard {

    Map<UUID, Integer> caughtSpeciesCount();

    Map<UUID, Double> caughtSpeciesDistribution();

    Map<UUID, Double> caughtAndReleasedSpeciesDistribution();

    List<DashboardLastTrip> latestTripsCatchs();

    Optional<Double> averageCatchsPerTrip();

    Map<UUID, List<CatchBean>> topBySize();

    Map<UUID, List<CatchBean>> topByWeight();

    Map<UUID, Set<String>> speciesAliases();

    List<Month> orderedMonths();

    Map<UUID, Map<Month, Double>> monthlySizes();

    Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> monthlySizesPerMaillage();

    /**
     * Nombre de poissons capturés par mois, toutes espèces confondues : toutes les
     * captures, mesurées ou non, pondérées par {@code quantity} (#370).
     */
    Map<Month, Integer> monthlyCatchsCount();

    /** Nombre de poissons capturés par espèce déclarée et par mois, comme {@link #monthlyCatchsCount()}. */
    Map<UUID, Map<Month, Integer>> monthlyCatchsCountPerSpecies();

    List<PicturePerTripBean> picturesPerTrip();

}
