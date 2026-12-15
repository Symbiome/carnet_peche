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

import fr.inrae.fishola.entities.enums.DeviceType;
import fr.inrae.fishola.entities.enums.TripMode;
import fr.inrae.fishola.entities.enums.TripType;
import org.apache.commons.collections4.CollectionUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public class TripBean {

    public String id;
    public Optional<LocalDateTime> createdOn = Optional.empty();
    public TripMode mode;
    public TripType type;
    public String name;
    public UUID waterEntityId;
    public Set<UUID> speciesIds;
    public String otherSpecies;
    // « Toutes espèces » (#305) : aucune espèce ciblée ; absent (false) pour les applis antérieures.
    public boolean allSpecies;
    public LocalDate date;
    public String startedAt;
    // Sortie de plusieurs jours (#237) : absente pour les applis antérieures, la fin est
    // alors recalculée par la règle historique (cf. TripTimestamps#endTimestamp).
    public Optional<LocalDate> endDate = Optional.empty();
    public String finishedAt;
    // Temps de pause (#381) : pauses horodatées d'une sortie en direct, sinon durée totale
    // saisie après coup. Absents pour les applis antérieures : une mise à jour garde alors
    // les pauses déjà enregistrées.
    public Optional<List<TripPauseBean>> pauses = Optional.empty();
    public Optional<Integer> pauseMinutes = Optional.empty();
    public Optional<UUID> weatherId = Optional.empty();
    public List<CatchBean> catchs;
    public Set<UUID> techniqueIds;
    public Optional<Double> beginLatitude = Optional.empty();
    public Optional<Double> beginLongitude = Optional.empty();
    public Optional<Double> endLatitude = Optional.empty();
    public Optional<Double> endLongitude = Optional.empty();
    // Validation hydrographique (#9) : tronçon rattaché, point projeté sur
    // l'entité, et trace de la validation (CONFIRMED / OVERRIDDEN / PENDING).
    public Optional<UUID> riverSectionId = Optional.empty();
    public Optional<Double> snappedLatitude = Optional.empty();
    public Optional<Double> snappedLongitude = Optional.empty();
    public Optional<String> hydroValidation = Optional.empty();
    public DeviceType source;
    public Optional<String> frontendVersion = Optional.empty();

    public Optional<LocalDateTime> saveDelayMarker = Optional.empty();

    // Sortie en cours sauvegardée sur le serveur (#378) : supprimée à la création de la sortie.
    public Optional<String> runningDraftId = Optional.empty();

    // Calculés
    public Optional<LocalDateTime> modifiableUntil;
    public Optional<LocalDateTime> deletableUntil;

//    public void setSaveDelayMarker( {
//        System.out.println(saveDelayMarker);
//        if (saveDelayMarker != null) {
//            System.out.println(saveDelayMarker.getClass().getName());
//        }
//    }

    @Override
    public String toString() {
        return "TripBean{" +
                "id='" + id + '\'' +
                ", createdOn=" + createdOn +
                ", mode=" + mode +
                ", type=" + type +
                ", name='" + name + '\'' +
                ", waterEntityId=" + waterEntityId +
                ", speciesIds=" + speciesIds +
                ", otherSpecies='" + otherSpecies + '\'' +
                ", allSpecies=" + allSpecies +
                ", date=" + date +
                ", startedAt=" + startedAt +
                ", endDate=" + endDate +
                ", finishedAt=" + finishedAt +
                ", pauses=" + pauses +
                ", pauseMinutes=" + pauseMinutes +
                ", weatherId=" + weatherId +
                ", catchs=" + CollectionUtils.size(catchs) +
                ", techniqueIds=" + techniqueIds +
                ", beginLatitude=" + beginLatitude +
                ", beginLongitude=" + beginLongitude +
                ", endLatitude=" + endLatitude +
                ", endLongitude=" + endLongitude +
                ", source=" + source +
                ", frontendVersion=" + frontendVersion +
                ", saveDelayMarker=" + saveDelayMarker +
                ", runningDraftId=" + runningDraftId +
                ", modifiableUntil=" + modifiableUntil +
                ", deletableUntil=" + deletableUntil +
                '}';
    }
}
