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

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Règles de dates des sorties (#237), partagées par l'API pêcheur, la saisie manuelle
 * opérateur et les imports : une sortie peut durer plusieurs jours (pêche de la carpe).
 */
public final class TripTimestamps {

    public static final String END_NOT_AFTER_BEGIN = "La fin de la sortie doit être postérieure à son début";
    public static final String DATE_IN_FUTURE = "La date de début ou de fin de la sortie ne peut pas être dans le futur";
    public static final String CATCH_OUT_OF_TRIP =
            "La date et l'heure de la capture doivent être comprises entre le début et la fin de la sortie";
    public static final String INVALID_PAUSE = "La date et l'heure d'une pause sont invalides";
    public static final String PAUSE_END_NOT_AFTER_BEGIN = "La reprise d'une pause doit être postérieure à son début";
    public static final String PAUSE_OUT_OF_TRIP =
            "Les pauses doivent être comprises entre le début et la fin de la sortie";
    public static final String PAUSES_OVERLAP = "Les pauses d'une sortie ne peuvent pas se chevaucher";
    public static final String NEGATIVE_PAUSE_DURATION = "La durée des pauses ne peut pas être négative";
    public static final String PAUSE_NOT_SHORTER_THAN_TRIP =
            "La durée des pauses doit être inférieure à la durée de la sortie";
    public static final String CATCH_DURING_PAUSE = "La capture ne peut pas être horodatée pendant une pause";

    private static final DateTimeFormatter PAUSE_BOUND_FORMAT = DateTimeFormatter.ofPattern("dd/MM HH:mm");

    /**
     * Pause horodatée d'une sortie en direct (#381).
     *
     * @param begin mise en pause
     * @param end reprise de la pêche
     */
    public record Pause(LocalDateTime begin, LocalDateTime end) {

        /** @return la durée de la pause */
        public Duration duration() {
            return Duration.between(begin, end);
        }
    }

    private TripTimestamps() {}

    /**
     * Horodatage de fin d'une sortie.
     *
     * @param beginDay jour de début
     * @param beginTime heure de début
     * @param endDay jour de fin ; {@code null} pour les clients et formats antérieurs à #237,
     *               qui ne transmettent qu'une date : on applique alors la règle historique
     *               « heure de fin antérieure à l'heure de début → lendemain »
     * @param endTime heure de fin
     * @return la date et l'heure de fin de la sortie
     */
    public static LocalDateTime endTimestamp(LocalDate beginDay, LocalTime beginTime, LocalDate endDay,
                                             LocalTime endTime) {
        if (endDay != null) {
            return LocalDateTime.of(endDay, endTime);
        }
        LocalDateTime sameDay = LocalDateTime.of(beginDay, endTime);
        return sameDay.isBefore(LocalDateTime.of(beginDay, beginTime)) ? sameDay.plusDays(1) : sameDay;
    }

    /**
     * Indique si un instant tombe dans la sortie, à la minute près (#310) : l'heure de capture
     * est saisie à la minute, alors que le début et la fin d'une sortie en direct ont des
     * secondes. Une capture à la minute de début ou de fin est donc dans la sortie.
     *
     * @param instant instant à tester
     * @param begin début de la sortie
     * @param end fin de la sortie
     * @return {@code true} si l'instant tombe entre le début de la minute de {@code begin}
     *         et la fin de la minute de {@code end}
     */
    public static boolean isWithin(LocalDateTime instant, LocalDateTime begin, LocalDateTime end) {
        LocalDateTime firstMinute = begin.truncatedTo(ChronoUnit.MINUTES);
        LocalDateTime afterLastMinute = end.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1);
        return !instant.isBefore(firstMinute) && instant.isBefore(afterLastMinute);
    }

    /**
     * Horodatage d'une capture, qui doit tomber dans la sortie.
     *
     * @param catchDay jour de la capture ; {@code null} pour les clients antérieurs à #237, qui
     *                 n'envoient que l'heure : on retient alors le premier jour de la sortie où
     *                 cette heure tombe dans la sortie (capture après minuit sur une sortie à
     *                 cheval sur minuit, comme le backfill de V1.5.0)
     * @param catchTime heure de la capture
     * @param begin début de la sortie
     * @param end fin de la sortie
     * @return l'horodatage de la capture, vide si elle ne tombe pas dans la sortie
     */
    public static Optional<LocalDateTime> catchTimestamp(LocalDate catchDay, LocalTime catchTime,
                                                         LocalDateTime begin, LocalDateTime end) {
        if (catchDay != null) {
            LocalDateTime candidate = LocalDateTime.of(catchDay, catchTime);
            return isWithin(candidate, begin, end) ? Optional.of(candidate) : Optional.empty();
        }
        for (LocalDate day = begin.toLocalDate(); !day.isAfter(end.toLocalDate()); day = day.plusDays(1)) {
            LocalDateTime candidate = LocalDateTime.of(day, catchTime);
            if (isWithin(candidate, begin, end)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * Pauses reçues d'un client, triées et contrôlées (#381) : chaque reprise suit sa mise
     * en pause, les pauses tombent dans la sortie (à la minute près, cf. {@link #isWithin})
     * et ne se chevauchent pas.
     *
     * @param pauses pauses reçues
     * @param begin début de la sortie
     * @param end fin de la sortie
     * @return les pauses triées par début
     * @throws IllegalArgumentException si une pause est invalide
     */
    public static List<Pause> validPauses(Collection<TripPauseBean> pauses, LocalDateTime begin, LocalDateTime end) {
        List<Pause> sorted = pauses.stream()
                .map(TripTimestamps::toPause)
                .sorted(Comparator.comparing(Pause::begin))
                .toList();
        Pause previous = null;
        for (Pause pause : sorted) {
            if (!pause.end().isAfter(pause.begin())) {
                throw new IllegalArgumentException(PAUSE_END_NOT_AFTER_BEGIN);
            }
            if (!isWithin(pause.begin(), begin, end) || !isWithin(pause.end(), begin, end)) {
                throw new IllegalArgumentException(PAUSE_OUT_OF_TRIP);
            }
            if (previous != null && pause.begin().isBefore(previous.end())) {
                throw new IllegalArgumentException(PAUSES_OVERLAP);
            }
            previous = pause;
        }
        return sorted;
    }

    private static Pause toPause(TripPauseBean bean) {
        try {
            return new Pause(LocalDateTime.parse(bean.begin), LocalDateTime.parse(bean.end));
        } catch (DateTimeParseException | NullPointerException e) {
            throw new IllegalArgumentException(INVALID_PAUSE, e);
        }
    }

    /**
     * Durée totale de pauses horodatées, arrondie à la minute.
     *
     * @param pauses pauses de la sortie
     * @return la durée totale des pauses en minutes
     */
    public static int pauseMinutes(Collection<Pause> pauses) {
        long seconds = pauses.stream().mapToLong(pause -> pause.duration().toSeconds()).sum();
        return Math.toIntExact(Math.round(seconds / 60.0));
    }

    /**
     * Contrôle une durée de pause saisie après coup (#381) : la sortie doit garder un temps
     * de pêche effectif.
     *
     * @param pauseMinutes durée totale des pauses, en minutes
     * @param begin début de la sortie
     * @param end fin de la sortie
     * @throws IllegalArgumentException si la durée est négative ou couvre toute la sortie
     */
    public static void checkPauseMinutes(int pauseMinutes, LocalDateTime begin, LocalDateTime end) {
        if (pauseMinutes < 0) {
            throw new IllegalArgumentException(NEGATIVE_PAUSE_DURATION);
        }
        if (pauseMinutes * 60L >= Duration.between(begin, end).toSeconds()) {
            throw new IllegalArgumentException(PAUSE_NOT_SHORTER_THAN_TRIP);
        }
    }

    /**
     * Pause pendant laquelle tombe une capture (#381). L'heure de capture est saisie à la
     * minute, la mise en pause et la reprise ont des secondes : une capture à la minute de
     * mise en pause ou de reprise est acceptée, comme aux bornes de la sortie (#310).
     *
     * @param catchTimestamp horodatage de la capture, à la minute
     * @param pauses pauses de la sortie
     * @return la pause qui contient la capture, vide si la capture est hors pause
     */
    public static Optional<Pause> pauseContaining(LocalDateTime catchTimestamp, Collection<Pause> pauses) {
        LocalDateTime catchMinute = catchTimestamp.truncatedTo(ChronoUnit.MINUTES);
        return pauses.stream()
                .filter(pause -> catchMinute.isAfter(pause.begin().truncatedTo(ChronoUnit.MINUTES))
                        && catchMinute.isBefore(pause.end().truncatedTo(ChronoUnit.MINUTES)))
                .findFirst();
    }

    /**
     * Message d'une capture refusée parce qu'elle tombe pendant une pause.
     *
     * @param pause pause qui contient la capture
     * @return le message, avec les bornes de la pause
     */
    public static String catchDuringPauseMessage(Pause pause) {
        return CATCH_DURING_PAUSE + " (pause du " + pause.begin().format(PAUSE_BOUND_FORMAT)
                + " au " + pause.end().format(PAUSE_BOUND_FORMAT) + ")";
    }
}
