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

import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSortedSet;
import com.google.common.collect.ListMultimap;
import com.google.common.collect.Maps;
import com.google.common.collect.Multimap;
import com.google.common.collect.Multimaps;
import com.google.common.collect.Ordering;
import fr.inrae.fishola.entities.enums.Maillage;
import fr.inrae.fishola.entities.tables.pojos.Catch;
import fr.inrae.fishola.entities.tables.pojos.SpeciesByWaterEntity;
import fr.inrae.fishola.entities.tables.pojos.Trip;
import fr.inrae.fishola.rest.dashboard.Dashboard;
import fr.inrae.fishola.rest.dashboard.DashboardLastTrip;
import fr.inrae.fishola.rest.dashboard.GlobalDashboard;
import fr.inrae.fishola.rest.dashboard.ImmutableDashboard;
import fr.inrae.fishola.rest.dashboard.ImmutableDashboardLastTrip;
import fr.inrae.fishola.rest.dashboard.ImmutableGlobalDashboard;
import fr.inrae.fishola.rest.trips.CatchBean;
import fr.inrae.fishola.rest.trips.PicturePerTripBean;
import fr.inrae.fishola.rest.trips.TripResource;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.apache.commons.lang3.tuple.Pair;
import org.nuiton.util.pagination.PaginationParameter;
import org.nuiton.util.pagination.PaginationResult;

import java.time.LocalDateTime;
import java.time.Month;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

@Singleton
public class DashboardDao  extends AbstractCarnetDao {

    @Inject
    protected CatchsDao catchsDao;
    @Inject
    protected ReferentialDao referentialDao;
    @Inject
    protected TripsDao tripsDao;


    public Dashboard getPersonalDashboard(UUID userId, Optional<Integer> yearFilter, Optional<List<UUID>> waterEntitiesFilter) {
        ImmutableDashboard.Builder builder = ImmutableDashboard.builder();
        Multimap<Month, Catch> monthlyCatchs = catchsDao.findMonthlyByUserId(userId, yearFilter, waterEntitiesFilter);

        Collection<Catch> allCatches = monthlyCatchs.values();
        int allCatchsCount = countFish(allCatches);

        Map<UUID, Integer> caughtSpeciesCount = computeDistribution(false, allCatches, aCatch -> true);
        builder.caughtSpeciesCount(caughtSpeciesCount);

        Map<UUID, Double> caughtSpeciesDistribution = Maps.transformValues(caughtSpeciesCount, count -> count * 100d / allCatchsCount);
        builder.caughtSpeciesDistribution(caughtSpeciesDistribution);

        Map<UUID, Integer> caughtAndReleasedSpeciesCount = computeDistribution(false, allCatches, aCatch -> !aCatch.getKept());
        Map<UUID, Double> caughtAndReleasedSpeciesDistribution = Maps.transformValues(caughtAndReleasedSpeciesCount, count -> count * 100d / allCatchsCount);
        builder.caughtAndReleasedSpeciesDistribution(caughtAndReleasedSpeciesDistribution);

        PaginationResult<DashboardLastTrip> latestTrips = computeLatestTrips(userId, allCatches, yearFilter, waterEntitiesFilter);
        builder.latestTripsCatchs(latestTrips.getElements());
        int allTripsCount = (int) latestTrips.getCount();
        if (allTripsCount > 0) {
            double averageCatchsPerTrip = 1d * allCatchsCount / allTripsCount;
            builder.averageCatchsPerTrip(averageCatchsPerTrip);
        }

        Set<UUID> catchIds = allCatches.stream()
                .map(Catch::getId)
                .collect(Collectors.toSet());
        ListMultimap<UUID, Integer> catchsWithPictures = catchsDao.getPictureIndexes(catchIds);
        Set<UUID> measurementPictures = catchsDao.getMeasurementPictures(catchIds);
        Map<UUID, List<CatchBean>> topBySize = computeTopCatchs(allCatches, catchsWithPictures, measurementPictures, Catch::getSize);
        builder.topBySize(topBySize);

        Map<UUID, List<CatchBean>> topByWeight = computeTopCatchs(allCatches, catchsWithPictures, measurementPictures, Catch::getWeight);
        builder.topByWeight(topByWeight);

        List<SpeciesByWaterEntity> speciesByWaterEntities = referentialDao.listSpeciesWithAliases();
        Multimap<UUID, SpeciesByWaterEntity> speciesWithAliasesIndex = Multimaps.index(speciesByWaterEntities, SpeciesByWaterEntity::getSpeciesId);
        speciesWithAliasesIndex.asMap().forEach((speciesId, speciesWithAlias) -> {
            Set<String> aliases = speciesWithAlias.stream()
                    .map(SpeciesByWaterEntity::getAlias)
                    .collect(ImmutableSortedSet.toImmutableSortedSet(Ordering.natural()));
            builder.putSpeciesAliases(speciesId, aliases);
        });

        builder.addOrderedMonths(Month.values());

        List<UUID> mostCaughtSpecies = get5MostCaughtSpecies(caughtSpeciesCount);

        Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> monthlySizes = computeMonthlySizes(false, waterEntitiesFilter, mostCaughtSpecies, monthlyCatchs);
        builder.monthlySizesPerMaillage(monthlySizes);
        // Legacy field for old applications that do not know maillage
        // This legacy field may be deleted in a few versions.
        builder.monthlySizes(getLegacyMonthlySizesWithoutMaillage(monthlySizes));
        builder.monthlyCatchsCount(computeMonthlyCounts(monthlyCatchs));
        builder.monthlyCatchsCountPerSpecies(computeMonthlyCountsPerSpecies(monthlyCatchs));


        Integer year = LocalDateTime.now().getYear();
        if (yearFilter.isPresent()) {
            year = yearFilter.get();
        }
        List<PicturePerTripBean> picturePerTrip = tripsDao.getPicturesPerTripForYearAndWaterEntities(userId, year, waterEntitiesFilter);
        builder.picturesPerTrip(picturePerTrip);

        Dashboard result = builder.build();
        return result;
    }

    private Map<UUID, Map<Month, Double>> getLegacyMonthlySizesWithoutMaillage(Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> monthlySizes) {
        Map<UUID, Map<Month, Double>> monthlySizesWithoutMaillage = new LinkedHashMap<>();
        for (Map.Entry<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> specieIdToMonthlySizesEntry : monthlySizes.entrySet()) {
            Map<Month, Double> sizesForSpecie = new LinkedHashMap<>();
            UUID speciedId = specieIdToMonthlySizesEntry.getKey();
            for (Map.Entry<Month, Map<Maillage, Pair<Long, Double>>> monthToMonthlySizesEntry: specieIdToMonthlySizesEntry.getValue().entrySet()) {
                Month month = monthToMonthlySizesEntry.getKey();
                Pair<Long, Double> countAndSize = monthToMonthlySizesEntry.getValue().get(Maillage.NON_DEFINI);
                if (countAndSize != null) {
                    Double size = countAndSize.getRight();
                    sizesForSpecie.put(month, size);
                }
            }
            monthlySizesWithoutMaillage.put(speciedId, sizesForSpecie);
        }
        return monthlySizesWithoutMaillage;
    }

    public GlobalDashboard computeGlobalDashboard(Optional<Integer> yearFilter, Optional<List<UUID>> waterEntitiesFilter) {

        ImmutableGlobalDashboard.Builder builder = ImmutableGlobalDashboard.builder();

        Multimap<Month, Catch> monthlyCatchs = catchsDao.findAll(yearFilter, waterEntitiesFilter);

        Collection<Catch> allCatches = monthlyCatchs.values();
        int allCatchsCount = countFish(allCatches);

        Map<UUID, Integer> caughtSpeciesCount = computeDistribution(true, allCatches, aCatch -> true);
        builder.caughtSpeciesCount(caughtSpeciesCount);

        Map<UUID, Double> caughtSpeciesDistribution = Maps.transformValues(caughtSpeciesCount, count -> count * 100d / allCatchsCount);
        builder.caughtSpeciesDistribution(caughtSpeciesDistribution);

        Map<UUID, Integer> caughtAndReleasedSpeciesCount = computeDistribution(true, allCatches, aCatch -> !aCatch.getKept());
        Map<UUID, Double> caughtAndReleasedSpeciesDistribution = Maps.transformValues(caughtAndReleasedSpeciesCount, count -> count * 100d / allCatchsCount);
        builder.caughtAndReleasedSpeciesDistribution(caughtAndReleasedSpeciesDistribution);

        List<SpeciesByWaterEntity> speciesByWaterEntities = referentialDao.listSpeciesWithAliases();
        Multimap<UUID, SpeciesByWaterEntity> speciesWithAliasesIndex = Multimaps.index(speciesByWaterEntities, SpeciesByWaterEntity::getSpeciesId);
        speciesWithAliasesIndex.asMap().forEach((speciesId, speciesWithAlias) -> {
            Set<String> aliases = speciesWithAlias.stream()
                    .map(SpeciesByWaterEntity::getAlias)
                    .collect(ImmutableSortedSet.toImmutableSortedSet(Ordering.natural()));
            builder.putSpeciesAliases(speciesId, aliases);
        });

        builder.addOrderedMonths(Month.values());

        List<UUID> mostCaughtSpecies = get5MostCaughtSpecies(caughtSpeciesCount);

        Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> monthlySizes = computeMonthlySizes(true, waterEntitiesFilter, mostCaughtSpecies, monthlyCatchs);
        // Legacy field for old applications that do not know maillage
        // This legacy field may be deleted in a few versions.
        builder.monthlySizes(getLegacyMonthlySizesWithoutMaillage(monthlySizes));
        builder.monthlySizesPerMaillage(monthlySizes);

        builder.computedOn(LocalDateTime.now());

        GlobalDashboard result = builder.build();
        return result;
    }


    /**
     * Nombre de poissons par espèce parmi les captures retenues par le prédicat.
     * Une ligne `catch` saisie en lot compte pour sa {@code quantity} (#369).
     */
    protected Map<UUID, Integer> computeDistribution(boolean useEditedInBoInformation, Collection<Catch> allCatches, Predicate<Catch> predicate) {
        Function<Catch, UUID> speciesOf = useEditedInBoInformation
                ? DashboardDao::editedOrDeclaredSpeciesId
                : Catch::getSpeciesId;
        Map<UUID, Integer> result = allCatches.stream()
                .filter(predicate)
                .collect(Collectors.groupingBy(speciesOf, Collectors.summingInt(DashboardDao::quantityOf)));
        return result;
    }

    /**
     * Nombre de poissons des captures données : somme des {@code quantity}, et non
     * nombre de lignes `catch`, comme {@link CatchsDao#countCatchs(UUID)} (#369).
     */
    protected static int countFish(Collection<Catch> catches) {
        return catches.stream().mapToInt(DashboardDao::quantityOf).sum();
    }

    /**
     * Nombre de poissons par mois de la sortie, toutes espèces confondues, que la
     * capture soit mesurée ou non (#370).
     */
    protected static Map<Month, Integer> computeMonthlyCounts(Multimap<Month, Catch> monthlyCatchs) {
        Map<Month, Integer> result = Maps.newEnumMap(Month.class);
        monthlyCatchs.forEach((month, aCatch) -> result.merge(month, quantityOf(aCatch), Integer::sum));
        return result;
    }

    /**
     * Nombre de poissons par espèce déclarée et par mois de la sortie, pour toutes
     * les espèces et que la capture soit mesurée ou non (#370).
     */
    protected static Map<UUID, Map<Month, Integer>> computeMonthlyCountsPerSpecies(Multimap<Month, Catch> monthlyCatchs) {
        Map<UUID, Map<Month, Integer>> result = new HashMap<>();
        monthlyCatchs.forEach((month, aCatch) -> result
                .computeIfAbsent(aCatch.getSpeciesId(), speciesId -> Maps.newEnumMap(Month.class))
                .merge(month, quantityOf(aCatch), Integer::sum));
        return result;
    }

    /** Nombre de poissons d'une ligne `catch` ; 1 si la quantité n'est pas renseignée. */
    private static int quantityOf(Catch c) {
        Integer quantity = c.getQuantity();
        return quantity == null ? 1 : quantity;
    }

    protected PaginationResult<DashboardLastTrip> computeLatestTrips(UUID userId, Collection<Catch> allCatches, Optional<Integer> yearFilter, Optional<List<UUID>> waterEntitiesFilter) {
        ImmutableListMultimap<UUID, Catch> allCatchsIndex = Multimaps.index(allCatches, Catch::getTripId);
        PaginationParameter page = PaginationParameter.builder(0, 9)
                .addOrder("date", true)
                .build();
        PaginationResult<Trip> latestTripsEntities = tripsDao.listMyTrips(userId, page, Optional.empty(), yearFilter, waterEntitiesFilter);
        PaginationResult<DashboardLastTrip> result = latestTripsEntities.transform(trip -> toDashboardLastTrip(trip, allCatchsIndex));
        return result;
    }

    protected DashboardLastTrip toDashboardLastTrip(Trip trip, ImmutableListMultimap<UUID, Catch> allCatchsIndex) {
        DashboardLastTrip result = ImmutableDashboardLastTrip.builder()
                .tripId(trip.getId())
                .catchsCount(countFish(allCatchsIndex.get(trip.getId())))
                .day(trip.getBeginTimestamp().toLocalDate())
                .build();
        return result;
    }

    /**
     * Calcule la moyenne mensuelle des tailles de poissons pour les espèces spécifiées
     */
    protected  Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> computeMonthlySizes(boolean useEditedInBoInformation,Optional<List<UUID>> waterEntitiesFilter, List<UUID> mostCaughtSpecies, Multimap<Month, Catch> monthlyCatches) {
        Map<UUID, Month> catchesMonths = monthlyCatches.entries().stream().collect(Collectors.toMap(e -> e.getValue().getId(), Map.Entry::getKey));
        Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> result = computeMonthlySizes(useEditedInBoInformation, waterEntitiesFilter, catchesMonths, mostCaughtSpecies, monthlyCatches.values());
        return result;
    }

    protected  Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> computeMonthlySizes(boolean useEditedInBoInformation, Optional<List<UUID>> waterEntitiesFilter, Map<UUID, Month> catchesMonths, List<UUID> mostCaughtSpecies, Collection<Catch> allCatches) {
        // On garde uniquement les captures avec une taille
        List<Catch> catchsWithSize = allCatches.stream()
                .filter(c -> c.getSize() != null)
                .toList();
        ImmutableMap.Builder<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>> > builder = ImmutableMap.builder();
        for (UUID speciesId : mostCaughtSpecies) {
            // On prend les captures de la bonne espèce
            List<Catch> catchs = catchsWithSize.stream()
                    .filter(c -> {
                        if (useEditedInBoInformation) {
                           return Objects.equals(editedOrDeclaredSpeciesId(c), speciesId);
                        } else {
                            return  Objects.equals(c.getSpeciesId(), speciesId);
                        }
                     })
                    .toList();
            Map<Month, Map<Maillage, Pair<Long, Double>>> speciesMonthlySizes = Maps.newEnumMap(Month.class);
            for (Month month : Month.values()) {
                computeMonthlySizesForMonth(useEditedInBoInformation, waterEntitiesFilter, catchesMonths, month, catchs, speciesMonthlySizes);
            }
            if (!speciesMonthlySizes.isEmpty()) {
                builder.put(speciesId, speciesMonthlySizes);
            }
        }
        Map<UUID, Map<Month, Map<Maillage, Pair<Long, Double>>>> result = builder.build();
        return result;
    }

    private static void computeMonthlySizesForMonth(boolean useEditedInBoInformation, Optional<List<UUID>> waterEntitiesFilter, Map<UUID, Month> catchesMonths, Month month, List<Catch> catchs, Map<Month, Map<Maillage, Pair<Long, Double>>> speciesMonthlySizes) {
        Map<Maillage, Pair<Long, Double>> averagePerMaillage = new HashMap<>();
        for(Maillage maillageType: Maillage.values()) {
            List<Catch> filteredCatch = catchs.stream()
                    .filter(c -> {
                                if (month.equals(catchesMonths.get(c.getId()))) {
                                    // If more than one waterEntity selected, cannot make distrinction
                                    // as maille size can be different from one waterEntity to another
                                    if (!waterEntitiesFilter.isPresent() || waterEntitiesFilter.get().size() > 1) {
                                        return maillageType == Maillage.NON_DEFINI;
                                    } else {
                                        return c.getMaillee() == maillageType;
                                    }
                                }
                                return false;
                            }
                ).toList();
            OptionalDouble average;
            OptionalLong count;
            if (useEditedInBoInformation) {
                count = OptionalLong.of(filteredCatch.size());
                average = filteredCatch.stream().mapToInt((Catch c) -> editedOrDeclaredSizeMm(c) / 10).average();
            } else {
                count = OptionalLong.of(filteredCatch.size());
                average = filteredCatch.stream().mapToInt(Catch::getSize).average();
            }
            average.ifPresent(val -> averagePerMaillage.put(maillageType, Pair.of(count.getAsLong(), val)));
        }
        if (!averagePerMaillage.isEmpty()) {
            speciesMonthlySizes.put(month, averagePerMaillage);
        }
    }

    /**
     * Espèce corrigée par un opérateur, sinon espèce déclarée. Les captures
     * importées (enquêtes, carnets volontaires) n'ont pas d'espèce corrigée (#277).
     */
    private static UUID editedOrDeclaredSpeciesId(Catch c) {
        return c.getEditedSpeciesId() != null ? c.getEditedSpeciesId() : c.getSpeciesId();
    }

    /**
     * Taille corrigée (mm), sinon taille déclarée (cm) convertie, comme à la
     * création d'une capture ({@link CatchsDao#create}). La capture doit avoir une taille.
     */
    private static int editedOrDeclaredSizeMm(Catch c) {
        Integer editedSize = c.getEditedSize();
        if (editedSize != null && editedSize != 0) {
            return editedSize;
        }
        return c.getSize() * 10;
    }

    /**
     * Calcule les 5 espèces les plus capturées à partir de la distribution fournie
     */
    protected List<UUID> get5MostCaughtSpecies(Map<UUID, Integer> caughtSpeciesCount) {
        Map<UUID, Integer> copy = new HashMap<>(caughtSpeciesCount);
        List<UUID> result = new LinkedList<>();
        while (result.size() < 5 && !copy.isEmpty()) {
            List<UUID> subList = getMostCaughtSpecies(copy);
            result.addAll(subList);
            subList.forEach(copy::remove);
        }
        return result;
    }

    /**
     * Calcule la (ou les si ex-aequo) espèce(s) la(es) plus capturée(s)
     */
    protected List<UUID> getMostCaughtSpecies(Map<UUID, Integer> caughtSpeciesCount) {
        List<UUID> result = new LinkedList<>();
        int max = 0;
        for (Map.Entry<UUID, Integer> entry : caughtSpeciesCount.entrySet()) {
            if (entry.getValue() > max) {
                max = entry.getValue();
                result.clear();
                result.add(entry.getKey());
            } else if (entry.getValue() == max) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    protected List<CatchBean> toDashboardTopCatchs(Collection<Catch> catches,
                                                   Ordering<Catch> ordering,
                                                   ListMultimap<UUID, Integer> catchsWithPictures,
                                                   Set<UUID> measurementPictures) {
        List<CatchBean> result = ordering.immutableSortedCopy(catches)
                .stream()
                .limit(5)
                .map(aCatch -> TripResource.toCatchBean(aCatch, catchsWithPictures, measurementPictures))
                .toList();
        return result;
    }

    /**
     * Plus belles prises par espèce selon {@code getter} (taille ou poids). Les lots sont
     * écartés (#377) : leur poids est un poids total et ils n'ont pas de taille exacte.
     */
    protected Map<UUID, List<CatchBean>> computeTopCatchs(Collection<Catch> allCatches,
                                                          ListMultimap<UUID, Integer> catchsWithPictures,
                                                          Set<UUID> measurementPictures,
                                                          ToIntFunction<Catch> getter) {
        Multimap<UUID, Catch> catchsBySpecies = Multimaps.index(allCatches, Catch::getSpeciesId);
        // On commence par retirer les lots et les captures dont la valeur est nulle
        catchsBySpecies = Multimaps.filterValues(catchsBySpecies, aCatch -> {
            if (quantityOf(aCatch) > 1) {
                return false;
            }
            try {
                return getter.applyAsInt(aCatch) != 0;
            } catch (NullPointerException e) {
                return false;
            }
        });

        Ordering<Catch> ordering = Ordering.natural()
                                           .onResultOf(getter::applyAsInt)
                                           .reverse();

        Map<UUID, List<CatchBean>> result = new HashMap<>();
        catchsBySpecies.asMap()
                .forEach((key, value) -> {
                    List<CatchBean> topCatchs = toDashboardTopCatchs(value, ordering, catchsWithPictures, measurementPictures);
                    result.put(key, topCatchs);
                });
        return result;
    }

}
