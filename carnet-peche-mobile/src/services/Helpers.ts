/*-
 * #%L
 * Carnet de pêche :: Mobile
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

import { DeviceType } from "@/pojos/BackendPojos";

import { Device } from "@capacitor/device";
import moment from "moment";
import DialogService from "@/services/DialogService";
import 'moment/dist/locale/fr';

export default class Helpers {
  static readonly TIME_24H_REGEX = /^([01]\d|2[0-3]):[0-5]\d$/;
  static readonly TIME_FORMAT_ERROR = "Heure invalide (format 24h HH:mm, ex. 13:45)";
  // Taille maximale par défaut (cm) quand l'administrateur n'en a pas défini.
  static readonly DEFAULT_MAX_SIZE = 1000;

  // Masque de saisie HH:mm indépendant de la locale du navigateur/OS : les
  // champs <input type="time"> natifs affichent AM/PM selon la locale de
  // l'appareil (notamment iOS Safari), pas selon la langue de l'app.
  // Un séparateur (« : », « h », « . », espace) après un seul chiffre marque une
  // heure à un chiffre, de même qu'un premier chiffre de 3 à 9 (#309) :
  // « 9h1 » et « 91 » donnent « 09:1 ».
  static maskTimeInput(raw: string): string {
    const typed = (raw || "").replace(/[^\d:hH. ]/g, "").replace(/^\D+/, "");
    const separated = typed.match(/^(\d{1,2})[:hH. ](.*)$/);
    if (separated) {
      const minutes = separated[2].replace(/\D/g, "").slice(0, 2);
      return `${separated[1].padStart(2, "0")}:${minutes}`;
    }
    const digits = typed.replace(/\D/g, "");
    const hourLength = Number(digits[0]) >= 3 ? 1 : 2;
    if (digits.length <= hourLength) {
      return digits;
    }
    return `${digits.slice(0, hourLength).padStart(2, "0")}:${digits.slice(hourLength, hourLength + 2)}`;
  }

  /**
   * Heure saisie complétée au format HH:mm en quittant le champ (#309) :
   * « 9 » et « 9h » donnent « 09:00 », « 18h5 » donne « 18:05 ». Une heure
   * impossible (« 25:00 ») est laissée telle quelle, pour être signalée.
   */
  static normalizeTimeInput(raw: string): string {
    const masked = Helpers.maskTimeInput(raw);
    if (/^\d{1,2}$/.test(masked)) {
      return `${masked.padStart(2, "0")}:00`;
    }
    const partial = masked.match(/^(\d{2}):(\d?)$/);
    if (partial) {
      return `${partial[1]}:${partial[2].padStart(2, "0")}`;
    }
    return masked;
  }

  static isValidTimeString(value: string): boolean {
    return Helpers.TIME_24H_REGEX.test(value);
  }

  // Recherche insensible à la casse et aux accents (#92, recherche d'espèce
  // par nom usuel ou nom scientifique).
  static unaccent(value: string): string {
    return value
      .normalize("NFD")
      .replace(/[\u0300-\u036f]/g, "")
      .toLowerCase();
  }

  // Minuscules, sans accents, tirets et apostrophes remplacés par des espaces,
  // article initial retiré : « Chalon-sur-Saône » et « chalon sur saone »,
  // « le Rhône » et « rhone » se valent (#197, même clé que le backend).
  static normalizeSearchText(value: string): string {
    return Helpers.unaccent(value || "")
      .replace(/[-'’]/g, " ")
      .replace(/\s+/g, " ")
      .trim()
      .replace(/^(le|la|les|l) /, "");
  }

  /**
   * Libellés des milieux d'une liste de résultats (#230) : les homonymes
   * (même nom à la casse et aux accents près) sont suffixés de leur
   * département, « La Bourbre (38) », et de la commune s'ils partagent le même
   * département, « Étang Neuf (01 – Bourg-en-Bresse) ». Sans département connu,
   * ou sans homonyme, le nom seul. Renvoie le libellé par id de milieu.
   */
  static waterEntityLabels(
    entities: { id: string; name: string; department?: string; commune?: string }[]
  ): Map<string, string> {
    const uniqueById = new Map(entities.map((entity) => [entity.id, entity]));
    const homonymsByName = new Map<string, typeof entities>();
    uniqueById.forEach((entity) => {
      const key = Helpers.unaccent(entity.name || "").trim();
      homonymsByName.set(key, [...(homonymsByName.get(key) || []), entity]);
    });
    const labels = new Map<string, string>();
    homonymsByName.forEach((homonyms) => {
      homonyms.forEach((entity) => {
        labels.set(entity.id, Helpers.homonymLabel(entity, homonyms));
      });
    });
    return labels;
  }

  // Lieu affiché sous le nom d'une entité hydro : « 01160 Varambon » (CP +
  // commune, #6/#15) ; à défaut, pour un cours d'eau traversant plusieurs
  // communes, ses départements (« Départements 01, 39 », #371).
  static formatWaterEntityPlace(
    place?: { kind?: string; commune?: string; codePostal?: string; departments?: string[] } | null
  ): string {
    if (!place) {
      return "";
    }
    const commune = [place.codePostal, place.commune].filter(Boolean).join(" ");
    if (commune || place.kind !== "FLOWING" || !place.departments || !place.departments.length) {
      return commune;
    }
    const prefix = place.departments.length > 1 ? "Départements" : "Département";
    return `${prefix} ${place.departments.join(", ")}`;
  }

  private static homonymLabel(
    entity: { id: string; name: string; department?: string; commune?: string },
    homonyms: { id: string; department?: string }[]
  ): string {
    if (homonyms.length < 2 || !entity.department) {
      return entity.name;
    }
    const sameDepartment = homonyms.some(
      (other) => other.id !== entity.id && other.department === entity.department
    );
    const suffix = sameDepartment && entity.commune
      ? `${entity.department} – ${entity.commune}`
      : entity.department;
    return `${entity.name} (${suffix})`;
  }

  // Classement d'un libellé pour une recherche (#197, même règle que l'admin
  // #203 et que le backend) : égalité exacte, puis préfixe, puis début de mot,
  // puis simple inclusion. null si le libellé ne correspond pas.
  static searchRank(label: string, query: string): number | null {
    const normalizedLabel = Helpers.normalizeSearchText(label);
    const normalizedQuery = Helpers.normalizeSearchText(query);
    if (!normalizedQuery) {
      return 3;
    }
    if (normalizedLabel === normalizedQuery) {
      return 0;
    }
    if (normalizedLabel.startsWith(normalizedQuery)) {
      return 1;
    }
    if (normalizedLabel.includes(" " + normalizedQuery)) {
      return 2;
    }
    return normalizedLabel.includes(normalizedQuery) ? 3 : null;
  }

  // Éléments correspondant à la recherche sur l'un de leurs libellés, les plus
  // pertinents d'abord (meilleur rang parmi les libellés), ordre d'origine
  // conservé à rang égal.
  /**
   * Classes de taille d'un lot (#196) découpées selon le maillage défini par
   * l'administrateur : [0–m], [m–2m]… jusqu'à la taille maximale de l'espèce,
   * la dernière classe étant tronquée à cette taille maximale.
   */
  static sizeClasses(meshSize: number, maxSize: number): { min: number; max: number }[] {
    const classes: { min: number; max: number }[] = [];
    if (!meshSize || meshSize <= 0 || !maxSize || maxSize <= 0) {
      return classes;
    }
    for (let min = 0; min < maxSize; min += meshSize) {
      classes.push({ min, max: Math.min(min + meshSize, maxSize) });
    }
    return classes;
  }

  static rankBySearch<T>(
    items: T[],
    query: string,
    labelsOf: (item: T) => (string | null | undefined)[]
  ): T[] {
    return items
      .map((item) => ({ item, rank: Helpers.bestSearchRank(labelsOf(item), query) }))
      .filter((entry) => entry.rank !== null)
      .sort((a, b) => (a.rank as number) - (b.rank as number))
      .map((entry) => entry.item);
  }

  private static bestSearchRank(
    labels: (string | null | undefined)[],
    query: string
  ): number | null {
    const ranks = labels
      .filter((label): label is string => !!label)
      .map((label) => Helpers.searchRank(label, query))
      .filter((rank): rank is number => rank !== null);
    return ranks.length ? Math.min(...ranks) : null;
  }

  static renderDuration(startedAt: string, finishedAt?: string): string {
    const duration = this.computeDuration(startedAt, finishedAt);
    const result = this.formatDuration(duration, true);
    return result;
  }

  static renderDurationNoSeconds(
    startedAt: string,
    finishedAt?: string
  ): string {
    const duration = this.computeDuration(startedAt, finishedAt);
    const result = this.formatDuration(duration, false);
    return result;
  }

  static humanizeDuration(startedAt: string, finishedAt?: string): string {
    const duration = this.computeDuration(startedAt, finishedAt);
    const result = duration.humanize();
    return result;
  }

  static humanizeDurationFromDates(startedAt: Date, finishedAt: Date): string {
    const duration = this.computeDurationFromDates(startedAt, finishedAt);
    const result = duration.humanize();
    return result;
  }

  static computeDuration(
    startedAt: string,
    finishedAt?: string
  ): moment.Duration {
    const start = moment(startedAt, moment.HTML5_FMT.TIME_SECONDS);
    let end = moment();
    if (finishedAt) {
      end = moment(finishedAt, moment.HTML5_FMT.TIME_SECONDS);
    }
    const diff = end.diff(start);
    const result = moment.duration(diff);
    return result;
  }

  static computeDurationFromDates(
    startedAt: Date,
    finishedAt: Date
  ): moment.Duration {
    const start = moment(startedAt);
    const end = moment(finishedAt);
    const diff = end.diff(start);
    const result = moment.duration(diff);
    return result;
  }

  static formatDuration(
    duration: moment.Duration,
    includeSeconds?: boolean
  ): string {
    let result = "";
    if (duration.days() > 0) {
      result += duration.days() + "d ";
    }
    if (duration.hours() > 0) {
      result += duration.hours() + "h ";
    }
    if (duration.minutes() > 0) {
      result += duration.minutes() + "min ";
    }
    if (includeSeconds && duration.seconds() > 0) {
      result += duration.seconds() + "s ";
    }

    if (result == "") {
      result = "0" + (includeSeconds ? "s" : "min");
    }

    return result;
  }

  static formatSecondsDuration(seconds: number): string {
    const duration: moment.Duration = moment.duration(seconds, "seconds");
    const result = this.formatDuration(duration);
    return result;
  }

  static computeDurationInSeconds(
    startedAt: string,
    finishedAt?: string
  ): number {
    const duration: moment.Duration = this.computeDuration(
      startedAt,
      finishedAt
    );
    const seconds = Math.floor(duration.asSeconds());
    return seconds;
  }

  static formatSecondsDurationTruncate(seconds: number): string {
    if (seconds < 60) {
      return seconds + "s";
    }

    const duration: moment.Duration = moment.duration(seconds, "seconds");

    // On tronque à la minute inférieur
    duration.subtract(duration.seconds(), "seconds");

    const result = this.formatDuration(duration);
    return result;
  }

  static formatToDateWithoutYear(date: Date): string {
    const dayOptions: Intl.DateTimeFormatOptions = {
      day: "numeric",
      month: "long",
    };
    const result = date.toLocaleDateString("fr-FR", dayOptions);
    return result;
  }
  static formatToLongDate(date: Date): string {
    const dayOptions: Intl.DateTimeFormatOptions = {
      weekday: "long",
      month: "long",
      day: "numeric",
      year: "numeric",
    };
    const result = date.toLocaleDateString("fr-FR", dayOptions);
    return result;
  }

  static formatToDate(date: Date): string {
    const year = date.getFullYear();
    const month = date.getMonth() + 1;
    const day = date.getDate();
    const result =
      year +
      "-" +
      (month < 10 ? "0" : "") +
      month +
      "-" +
      (day < 10 ? "0" : "") +
      day;
    return result;
  }

  static formatToHour(date: Date): string {
    const hours = date.getHours();
    const minutes = date.getMinutes();
    const result =
      (hours < 10 ? "0" : "") +
      hours +
      "h" +
      (minutes < 10 ? "0" : "") +
      minutes;
    return result;
  }

  static parseDateTime(date: Date, time: string): Date {
    const result = new Date(date);
    const hour = parseInt(time.substring(0, 2));
    const minute = parseInt(time.substring(3));
    result.setHours(hour, minute);
    return result;
  }

  /**
   * Date renvoyée par le backend, en Date JS. Jackson sérialise LocalDate en
   * [année, mois, jour] et LocalDateTime en [année, mois, jour, heure, minute(,
   * seconde, nanosecondes)], mois 1-12 ; toute autre valeur passe par moment.
   */
  static backendDateToDate(someBackendDate: any): Date {
    if (Array.isArray(someBackendDate)) {
      return someBackendDate.length == 3
        ? this.parseLocalDate(someBackendDate)
        : this.parseLocalDateTime(someBackendDate);
    }
    return moment(someBackendDate).toDate();
  }

  /** Date renvoyée par le backend au format JJ/MM/AAAA (#306), vide si absente. */
  static formatBackendDate(someBackendDate: any): string {
    if (!someBackendDate) {
      return "";
    }
    return moment(this.backendDateToDate(someBackendDate)).format("DD/MM/YYYY");
  }

  static parseLocalDate(someLocalDateTime: number[]): Date {
    const result: Date = new Date(
      someLocalDateTime[0],
      someLocalDateTime[1] - 1,
      someLocalDateTime[2]
    );
    return result;
  }

  static parseLocalDateTime(someLocalDateTime: number[]): Date {
    if (someLocalDateTime.length == 5) {
      return new Date(
        someLocalDateTime[0],
        someLocalDateTime[1] - 1,
        someLocalDateTime[2],
        someLocalDateTime[3],
        someLocalDateTime[4],
        0
      );
    } else {
      return new Date(
        someLocalDateTime[0],
        someLocalDateTime[1] - 1,
        someLocalDateTime[2],
        someLocalDateTime[3],
        someLocalDateTime[4],
        someLocalDateTime[5]
      );
    }
  }

  /**
   * Formats the given date at a format compatible with v-model of date input.
   */
  static toDateInputString(someLocaleDate: number[]): String {
    let result = someLocaleDate[0] + "-";
    if (someLocaleDate[1] < 10) {
      result += "0";
    }
    result += someLocaleDate[1] + "-"
    if (someLocaleDate[2] < 10) {
      result += "0";
    }
    result += someLocaleDate[2]
    return result;
  }

  static truncateTimeToMinutes(input: string): string {
    if (!input) {
      return input;
    }
    const m = moment(input, moment.HTML5_FMT.TIME_SECONDS);
    const result = m.format("HH:mm");
    return result;
  }

  static confirm(
    text: string,
    title?: string,
    rejectText?: string,
    resolveText?: string
  ): Promise<void> {
    return new Promise<void>((resolve, reject) => {
      const params: any = {
        title: title,
        text: text,
        buttons: [
          {
            title: rejectText || "Non",
            handler: () => {
              DialogService.hide();
              reject();
            },
          },
          {
            title: resolveText || "Oui",
            handler: () => {
              DialogService.hide();
              resolve();
            },
          },
        ],
      };
      DialogService.show(params);
    });
  }

  /**
   * Cohérence du poids (g) avec la taille (cm) d'une prise : entre
   * 0,01 × taille^2,7 et 0,01 × taille^3,2 à partir de 25 cm, au plus 300 g
   * en dessous. Simple avertissement depuis #308, l'enregistrement reste possible.
   */
  static isWeightConsistentWithSize(sizeCm: number, weightG: number): boolean {
    if (sizeCm >= 25) {
      const minWeight = 0.01 * Math.pow(sizeCm, 2.7);
      const maxWeight = 0.01 * Math.pow(sizeCm, 3.2);
      return weightG >= minWeight && weightG <= maxWeight;
    }
    return weightG <= 300;
  }

  /**
   * Taille d'une prise au-delà de la taille maximale définie par
   * l'administrateur pour (milieu, espèce) (#229) : demande confirmation au
   * lieu de bloquer l'enregistrement. Sans taille maximale définie (borne
   * par défaut), aucune confirmation. Résout `true` pour enregistrer,
   * `false` pour revenir corriger la taille.
   */
  static confirmSizeAboveMax(size: number | undefined, maxSize: number): Promise<boolean> {
    if (!size || maxSize >= Helpers.DEFAULT_MAX_SIZE || size <= maxSize) {
      return Promise.resolve(true);
    }
    return Helpers.confirm(
      `Taille saisie : ${size} cm, supérieure à la taille maximale de l'espèce sur ce spot de pêche (${maxSize} cm).`,
      "Êtes-vous sûr de la taille de la prise ?",
      "Corriger",
      "Confirmer"
    ).then(
      () => true,
      () => false
    );
  }

  static alert(text: string, title?: string): Promise<void> {
    return new Promise<void>((resolve, _reject) => {
      const params: any = {
        title: title,
        text: text,
        buttons: [
          {
            title: "J'ai compris",
            handler: () => {
              DialogService.hide();
              resolve();
            },
          },
        ],
      };
      DialogService.show(params);
    });
  }

  /**
   * Alerte affichée après l'enregistrement d'une capture d'une espèce soumise à
   * déclaration obligatoire (#91). Avec un lien, propose de l'ouvrir dans un nouvel
   * onglet ; sans lien, invite à contacter sa fédération.
   */
  static declareCatchAlert(reportLink?: string): Promise<void> {
    return new Promise<void>((resolve, _reject) => {
      const text = reportLink
        ? "Cette espèce nécessite une déclaration obligatoire."
        : "Cette espèce nécessite une déclaration obligatoire. Contactez votre fédération pour connaître la procédure à suivre.";
      const buttons: any[] = [
        {
          title: reportLink ? "Plus tard" : "J'ai compris",
          handler: () => {
            DialogService.hide();
            resolve();
          },
        },
      ];
      if (reportLink) {
        buttons.push({
          title: "Déclarer",
          handler: () => {
            window.open(reportLink, "_blank");
            DialogService.hide();
            resolve();
          },
        });
      }
      DialogService.show({ title: "Déclaration obligatoire", text, buttons });
    });
  }

  /**
   * Alerte quand le rattachement hydro (#9) échoue faute de réseau ET
   * d'aucune donnée locale couvrant le point tapé (#174) : oriente vers le
   * téléchargement du pack hors-ligne de secteur, plutôt que vers la
   * recherche par nom (tout aussi bloquée hors-ligne).
   */
  static offlineAttributionAlert(onDownloadPack: () => void): Promise<void> {
    return new Promise<void>((resolve, _reject) => {
      const buttons: any[] = [
        {
          title: "J'ai compris",
          handler: () => {
            DialogService.hide();
            resolve();
          },
        },
        {
          title: "Télécharger un pack",
          handler: () => {
            DialogService.hide();
            onDownloadPack();
            resolve();
          },
        },
      ];
      DialogService.show({
        title: "Rattachement indisponible",
        text: "Le rattachement automatique n'est pas disponible (connexion indisponible). "
          + "Téléchargez le pack hors-ligne de votre secteur pour sélectionner un plan d'eau sans connexion.",
        buttons,
      });
    });
  }

  static getDeviceType(): Promise<DeviceType> {
    if (import.meta.env.VITE__FORCED_DEVICE_TYPE) {
      return Promise.resolve(import.meta.env.VITE__FORCED_DEVICE_TYPE);
    }
      return new Promise<DeviceType>((resolve, reject) => {
        Device.getInfo().then((info) => {
          let source: DeviceType;
          if (info.platform == "web") {
            source = "web";
          } else {
            source = "application";
          }
          resolve(source);
        }, reject);
      });
  }

  static ifApplication(callback: () => any) {
    this.getDeviceType().then((type) => {
      if (type == "application") {
        callback();
      }
    });
  }

  static ifWeb(callback: () => any) {
    this.getDeviceType().then((type) => {
      if (type == "web") {
        callback();
      }
    });
  }
}
