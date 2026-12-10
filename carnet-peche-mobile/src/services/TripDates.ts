/*-
 * #%L
 * Carnet de pêche :: Mobile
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
import moment from "moment";
import Helpers from "@/services/Helpers";

/**
 * Pause d'une sortie en direct (#381) : date et heure locales AAAA-MM-JJTHH:mm:ss de la mise
 * en pause et de la reprise ; sans reprise, la sortie est en pause.
 */
export interface TripPauseFields {
  begin: string;
  end?: string;
}

/** Champs de dates d'une sortie, communs aux modèles mobiles (TripMeta, TripSummary, TripBean…). */
export interface TripPeriodFields {
  date?: Date;
  startedAt?: string;
  /** Date de fin AAAA-MM-JJ (#237) ; absente pour une sortie saisie avant #237. */
  endDate?: string;
  finishedAt?: string;
  /** Pauses horodatées d'une sortie en direct (#381). */
  pauses?: TripPauseFields[];
  /** Durée de pause saisie après coup, en minutes (#381), sans pauses horodatées. */
  pauseMinutes?: number;
}

/** Champs d'horodatage d'une capture. */
export interface CatchTimeFields {
  /** Jour de la capture AAAA-MM-JJ (#237). */
  caughtOn?: string;
  caughtAt?: string;
}

/** Erreurs de saisie des dates et heures d'une sortie, vides si le champ est valide. */
export interface TripPeriodErrors {
  dateError: string;
  startedAtError: string;
  endDateError: string;
  finishedAtError: string;
  pauseMinutesError: string;
}

/**
 * Règles de dates des sorties de plusieurs jours (#237), alignées sur le backend
 * (TripTimestamps) : une sortie a une date et une heure de début, une date et une
 * heure de fin, et chaque capture doit tomber entre les deux.
 */
export default class TripDates {
  static readonly CATCH_OUT_OF_TRIP =
    "La date et l'heure de la capture doivent être comprises entre le début et la fin de la sortie";
  static readonly DEFAULT_MAX_PLAUSIBLE_TRIP_DAYS = 7;
  static readonly CATCH_DURING_PAUSE = "La capture ne peut pas être horodatée pendant une pause";
  static readonly PAUSE_OUT_OF_TRIP =
    "Une pause est en dehors de la sortie : corrigez le début ou la fin de la sortie";
  static readonly PAUSE_NOT_SHORTER_THAN_TRIP = "La durée des pauses doit être inférieure à la durée de la sortie";
  static readonly LOCAL_DATE_TIME = "YYYY-MM-DDTHH:mm:ss";

  /** Date locale au format AAAA-MM-JJ (jamais en UTC, cf. #237). */
  static toIsoDate(date: Date): string {
    return Helpers.formatToDate(date);
  }

  /**
   * Valeurs initiales d'une sortie a posteriori (#278) : début et fin aujourd'hui,
   * fin à l'heure actuelle (HH:mm, heure locale). L'heure de début reste vide : la
   * mettre aussi à maintenant donnerait une durée nulle, refusée à la validation.
   */
  static afterwardsDefaults(now: moment.Moment = moment()): Pick<TripPeriodFields, "date" | "endDate" | "finishedAt"> {
    const today = now.format("YYYY-MM-DD");
    return {
      date: TripDates.parseIsoDate(today),
      endDate: today,
      finishedAt: now.format("HH:mm"),
    };
  }

  /** Date locale à minuit depuis AAAA-MM-JJ. */
  static parseIsoDate(isoDate: string): Date {
    const [year, month, day] = isoDate.split("-").map(Number);
    return new Date(year, month - 1, day);
  }

  /** Date AAAA-MM-JJ depuis le format du backend ([année, mois, jour]) ou une chaîne ISO. */
  static fromBackendDate(value?: number[] | string | null): string | undefined {
    if (!value) {
      return undefined;
    }
    if (Array.isArray(value)) {
      return TripDates.toIsoDate(new Date(value[0], value[1] - 1, value[2]));
    }
    return value.substring(0, 10);
  }

  /** Heure HH:mm, ou HH:mm:ss quand elle est prise sur l'appareil (sortie en direct). */
  static isValidTime(time: string): boolean {
    return moment(time, ["HH:mm", "HH:mm:ss"], true).isValid();
  }

  /** Instant local d'un jour AAAA-MM-JJ à une heure HH:mm ou HH:mm:ss. */
  static atTime(isoDate: string, time: string): moment.Moment {
    return moment(`${isoDate}T${time}`);
  }

  static begin(trip: TripPeriodFields): moment.Moment | undefined {
    if (!trip.date || !trip.startedAt) {
      return undefined;
    }
    return TripDates.atTime(TripDates.toIsoDate(trip.date), trip.startedAt);
  }

  /**
   * Fin de la sortie ; sans date de fin (sortie saisie avant #237), règle historique
   * « heure de fin avant l'heure de début → lendemain ».
   */
  static end(trip: TripPeriodFields): moment.Moment | undefined {
    const begin = TripDates.begin(trip);
    if (!begin || !trip.finishedAt) {
      return undefined;
    }
    if (trip.endDate) {
      return TripDates.atTime(trip.endDate, trip.finishedAt);
    }
    const sameDay = TripDates.atTime(TripDates.toIsoDate(trip.date!), trip.finishedAt);
    return sameDay.isBefore(begin) ? sameDay.add(1, "day") : sameDay;
  }

  /** Date de fin AAAA-MM-JJ, calculée par la règle historique si elle n'est pas renseignée. */
  static endIsoDate(trip: TripPeriodFields): string | undefined {
    const end = TripDates.end(trip);
    return end ? end.format("YYYY-MM-DD") : trip.endDate;
  }

  /** Durée en secondes ; une sortie en cours (sans fin) dure jusqu'à {@code now}. */
  static durationSeconds(trip: TripPeriodFields, now: moment.Moment = moment()): number {
    const begin = TripDates.begin(trip);
    if (!begin) {
      return 0;
    }
    const end = TripDates.end(trip) || now;
    return Math.max(0, end.diff(begin, "seconds"));
  }

  /** Durée affichée (« 1d 16h 30min »), jusqu'à maintenant pour une sortie en cours. */
  static formatDuration(trip: TripPeriodFields, includeSeconds: boolean = false): string {
    return Helpers.formatDuration(moment.duration(TripDates.durationSeconds(trip), "seconds"), includeSeconds);
  }

  /** La sortie finit (ou, en cours, se poursuit à {@code now}) un autre jour que celui où elle commence. */
  static isMultiDay(trip: TripPeriodFields, now: moment.Moment = moment()): boolean {
    const begin = TripDates.begin(trip);
    const end = TripDates.end(trip) || now;
    return !!begin && !end.isSame(begin, "day");
  }

  /** « du 12/09 18:00 au 14/09 10:00 » pour une sortie terminée de plusieurs jours, vide sinon. */
  static formatMultiDayPeriod(trip: TripPeriodFields): string {
    if (!TripDates.end(trip) || !TripDates.isMultiDay(trip)) {
      return "";
    }
    const pattern = "DD/MM HH:mm";
    return `du ${TripDates.begin(trip)!.format(pattern)} au ${TripDates.end(trip)!.format(pattern)}`;
  }

  /**
   * Instant de la capture dans la sortie : jour de capture s'il est connu, sinon premier
   * jour de la sortie où l'heure tombe dans la sortie (comme le backend). Une sortie en
   * cours, sans fin, s'étend jusqu'à {@code now}. Vide si la capture est hors de la sortie.
   *
   * L'heure de capture est saisie à la minute, le début et la fin peuvent avoir des
   * secondes (sortie en direct) : la comparaison se fait à la minute (#310), une capture
   * à la minute de début ou de fin est dans la sortie.
   */
  static catchMoment(trip: TripPeriodFields, aCatch: CatchTimeFields,
                     now: moment.Moment = moment()): moment.Moment | undefined {
    const begin = TripDates.begin(trip)?.startOf("minute");
    if (!begin || !aCatch.caughtAt) {
      return undefined;
    }
    const end = (TripDates.end(trip) || now).clone().endOf("minute");
    const isWithin = (instant: moment.Moment) => !instant.isBefore(begin) && !instant.isAfter(end);
    if (aCatch.caughtOn) {
      const candidate = TripDates.atTime(aCatch.caughtOn, aCatch.caughtAt);
      return isWithin(candidate) ? candidate : undefined;
    }
    for (const day = begin.clone().startOf("day"); !day.isAfter(end, "day"); day.add(1, "day")) {
      const candidate = TripDates.atTime(day.format("YYYY-MM-DD"), aCatch.caughtAt);
      if (isWithin(candidate)) {
        return candidate;
      }
    }
    return undefined;
  }

  /** Une capture sans heure est toujours acceptée ; sinon elle doit tomber dans la sortie. */
  static isCatchWithinTrip(trip: TripPeriodFields, aCatch: CatchTimeFields,
                           now: moment.Moment = moment()): boolean {
    return !aCatch.caughtAt || !!TripDates.catchMoment(trip, aCatch, now);
  }

  /** Message d'une capture hors de la sortie, avec les bornes de la sortie. */
  static catchOutOfTripMessage(trip: TripPeriodFields): string {
    const begin = TripDates.begin(trip);
    if (!begin) {
      return TripDates.CATCH_OUT_OF_TRIP;
    }
    const end = TripDates.end(trip);
    const pattern = "DD/MM HH:mm";
    const until = end ? `au ${end.format(pattern)}` : "à maintenant";
    return `${TripDates.CATCH_OUT_OF_TRIP} (du ${begin.format(pattern)} ${until})`;
  }

  /** Nombre de captures qui ne tombent pas dans la sortie. */
  static countCatchsOutsideTrip(trip: TripPeriodFields, catchs?: CatchTimeFields[]): number {
    return (catchs || []).filter((aCatch) => !TripDates.isCatchWithinTrip(trip, aCatch)).length;
  }

  /**
   * Contrôle des dates et heures saisies : toutes obligatoires, dates pas dans le futur,
   * fin strictement après le début, et captures déjà saisies toujours dans la sortie.
   */
  static validatePeriod(trip: TripPeriodFields, catchs?: CatchTimeFields[],
                        today: moment.Moment = moment()): TripPeriodErrors {
    const errors: TripPeriodErrors = {
      dateError: "", startedAtError: "", endDateError: "", finishedAtError: "", pauseMinutesError: "",
    };
    const isInFuture = (isoDate: string) => moment(isoDate).isAfter(today, "day");
    if (!trip.date) {
      errors.dateError = "Vous devez renseigner la date de début";
    } else if (isInFuture(TripDates.toIsoDate(trip.date))) {
      errors.dateError = "La date ne peut être dans le futur";
    }
    if (!trip.startedAt) {
      errors.startedAtError = "Vous devez renseigner l'heure de début";
    } else if (!TripDates.isValidTime(trip.startedAt)) {
      errors.startedAtError = Helpers.TIME_FORMAT_ERROR;
    }
    if (!trip.endDate) {
      errors.endDateError = "Vous devez renseigner la date de fin";
    } else if (isInFuture(trip.endDate)) {
      errors.endDateError = "La date ne peut être dans le futur";
    }
    if (!trip.finishedAt) {
      errors.finishedAtError = "Vous devez renseigner l'heure de fin";
    } else if (!TripDates.isValidTime(trip.finishedAt)) {
      errors.finishedAtError = Helpers.TIME_FORMAT_ERROR;
    }
    const hasError = Object.values(errors).some((error) => !!error);
    if (hasError) {
      return errors;
    }
    if (!TripDates.end(trip)!.isAfter(TripDates.begin(trip)!)) {
      errors.finishedAtError = "La fin doit être après le début";
      return errors;
    }
    const outside = TripDates.countCatchsOutsideTrip(trip, catchs);
    if (outside > 0) {
      errors.finishedAtError = outside == 1
        ? "Une capture est en dehors de la sortie : corrigez sa date et son heure ou celles de la sortie"
        : `${outside} captures sont en dehors de la sortie : corrigez leur date et leur heure ou celles de la sortie`;
    } else if (!TripDates.arePausesWithinTrip(trip)) {
      errors.finishedAtError = TripDates.PAUSE_OUT_OF_TRIP;
    }
    errors.pauseMinutesError = TripDates.validatePauseMinutes(trip);
    return errors;
  }

  /** Les pauses horodatées tombent dans la sortie, à la minute près (comme le backend). */
  static arePausesWithinTrip(trip: TripPeriodFields): boolean {
    const begin = TripDates.begin(trip)?.startOf("minute");
    const end = TripDates.end(trip)?.clone().endOf("minute");
    if (!begin || !end) {
      return true;
    }
    const isWithin = (instant: moment.Moment) => !instant.isBefore(begin) && !instant.isAfter(end);
    return (trip.pauses || []).every((pause) => isWithin(moment(pause.begin))
      && (!pause.end || isWithin(moment(pause.end))));
  }

  /** Erreur de la durée de pause saisie après coup, vide si elle est valide ou sans objet. */
  static validatePauseMinutes(trip: TripPeriodFields): string {
    if (TripDates.hasTimedPauses(trip) || !trip.pauseMinutes) {
      return "";
    }
    if (!Number.isInteger(trip.pauseMinutes) || trip.pauseMinutes < 0) {
      return "La durée des pauses doit être un nombre entier de minutes";
    }
    return trip.pauseMinutes * 60 >= TripDates.durationSeconds(trip) ? TripDates.PAUSE_NOT_SHORTER_THAN_TRIP : "";
  }

  /** La sortie a des pauses horodatées (sortie en direct, #381). */
  static hasTimedPauses(trip: TripPeriodFields): boolean {
    return !!trip.pauses && trip.pauses.length > 0;
  }

  /** La sortie en direct est en pause : sa dernière pause n'a pas de reprise. */
  static isPaused(trip: TripPeriodFields): boolean {
    const pauses = trip.pauses || [];
    return pauses.length > 0 && !pauses[pauses.length - 1].end;
  }

  /** Date et heure locales AAAA-MM-JJTHH:mm:ss d'une mise en pause ou d'une reprise. */
  static toLocalDateTime(instant: moment.Moment = moment()): string {
    return instant.format(TripDates.LOCAL_DATE_TIME);
  }

  /** Durée totale des pauses en secondes ; une pause en cours dure jusqu'à {@code now}. */
  static pauseSeconds(trip: TripPeriodFields, now: moment.Moment = moment()): number {
    if (!TripDates.hasTimedPauses(trip)) {
      return (trip.pauseMinutes || 0) * 60;
    }
    return trip.pauses!.reduce((total, pause) => {
      const end = pause.end ? moment(pause.end) : now;
      return total + Math.max(0, end.diff(moment(pause.begin), "seconds"));
    }, 0);
  }

  /** Durée de pêche effective en secondes (#381) : durée de la sortie moins ses pauses. */
  static fishingDurationSeconds(trip: TripPeriodFields, now: moment.Moment = moment()): number {
    return Math.max(0, TripDates.durationSeconds(trip, now) - TripDates.pauseSeconds(trip, now));
  }

  /** Durée de pêche effective affichée (« 7h 00min »), jusqu'à maintenant pour une sortie en cours. */
  static formatFishingDuration(trip: TripPeriodFields, includeSeconds: boolean = false): string {
    return Helpers.formatDuration(moment.duration(TripDates.fishingDurationSeconds(trip), "seconds"), includeSeconds);
  }

  /** Durée totale des pauses affichée (« 1h 00min »), vide sans pause. */
  static formatPauseDuration(trip: TripPeriodFields): string {
    const seconds = TripDates.pauseSeconds(trip);
    return seconds > 0 ? Helpers.formatDuration(moment.duration(seconds, "seconds"), false) : "";
  }

  /** « En pause depuis 12:05 », sinon « Pauses : 1h 15min », vide sans pause. */
  static pauseLabel(trip: TripPeriodFields): string {
    if (TripDates.isPaused(trip)) {
      const pauses = trip.pauses!;
      return `En pause depuis ${moment(pauses[pauses.length - 1].begin).format("HH:mm")}`;
    }
    const pauseDuration = TripDates.formatPauseDuration(trip);
    return pauseDuration ? `Pauses : ${pauseDuration.trim()}` : "";
  }

  /**
   * Pause pendant laquelle tombe la capture (#381), à la minute près comme le backend : une
   * capture à la minute de mise en pause ou de reprise est acceptée. Une pause en cours
   * s'étend sans fin : la reprise viendra après toute capture qui y tombe.
   */
  static pauseContaining(trip: TripPeriodFields, aCatch: CatchTimeFields): TripPauseFields | undefined {
    const caught = TripDates.catchMoment(trip, aCatch)?.startOf("minute");
    if (!caught) {
      return undefined;
    }
    return (trip.pauses || []).find((pause) => caught.isAfter(moment(pause.begin).startOf("minute"))
      && (!pause.end || caught.isBefore(moment(pause.end).startOf("minute"))));
  }

  /** Message d'une capture refusée pendant une pause, avec les bornes de la pause. */
  static catchDuringPauseMessage(pause: TripPauseFields): string {
    const pattern = "DD/MM HH:mm";
    const bounds = pause.end
      ? `pause du ${moment(pause.begin).format(pattern)} au ${moment(pause.end).format(pattern)}`
      : `sortie en pause depuis le ${moment(pause.begin).format(pattern)}`;
    return `${TripDates.CATCH_DURING_PAUSE} (${bounds})`;
  }

  /** La sortie dure plus que la durée plausible paramétrée : à faire confirmer. */
  static exceedsPlausibleDuration(trip: TripPeriodFields, maxPlausibleTripDays: number): boolean {
    return TripDates.durationSeconds(trip) > maxPlausibleTripDays * 24 * 3600;
  }
}
