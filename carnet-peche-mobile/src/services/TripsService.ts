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
import TripMeta from "@/pojos/TripMeta";
import TripSpecies from "@/pojos/TripSpecies";
import TripMain from "@/pojos/TripMain";
import {
  TripLight,
  TripMode,
  TripBean,
  CatchBean,
  DeviceType,
} from "@/pojos/BackendPojos";
import CatchSummary from "@/pojos/CatchSummary";

import Helpers from "@/services/Helpers";
import TripDates, { TripPeriodFields } from "@/services/TripDates";
import Constants from "@/services/Constants";

import AbstractCarnetService from "@/services/AbstractCarnetService";
import PicturesService from "@/services/PicturesService";
import ReferentialService from "@/services/ReferentialService";
import NetworkStatusService from "@/services/NetworkStatusService";
import ProfileService from "@/services/ProfileService";
import GeolocationService from "@/services/GeolocationService";
import RunningTripBackup from "@/services/RunningTripBackup";

import moment from "moment";

/** Site pêché proposé dans le filtre de « Mes sorties » (#416). */
export interface MyTripsSpot {
  id: string;
  name: string;
}

/** Valeurs proposées par GET /v1/trips/filters (#416). */
export interface MyTripsFilters {
  spots: MyTripsSpot[];
  years: number[];
}

/** Filtre courant de « Mes sorties » : chaîne vide = pas de filtre (#416). */
export interface MyTripsFilter {
  waterEntityId?: string;
  year?: string;
}

export class TripsAndCount {
  offlineMarker: boolean = false;
  constructor(public trips: TripLight[], public count: number) {}
}

export default class TripsService extends AbstractCarnetService {
  static instance?: TripsService;

  // Plafond des sorties non synchronisées conservées localement (note Q14, #10).
  static readonly MAX_OFFLINE_TRIPS = 1000;

  // Verrou anti-concurrence de la synchronisation (cf. syncTrips).
  private static syncInProgress = false;

  constructor() {
    super();
  }

  static getInstance(): TripsService {
    if (!this.instance) {
      console.debug("Pas encore d'instance partagée, on la créé");
      this.instance = new TripsService();
    }
    return this.instance;
  }

  static newTrip(mode: TripMode): Promise<string> {
    const newTrip: TripMeta = {
      id: Constants.NEW_TRIP_ID,
      mode: mode,
    };

    if (mode == "Live") {
      const options: Intl.DateTimeFormatOptions = {
        weekday: "long",
        month: "long",
        day: "numeric",
      };
      const now = new Date();

      newTrip.name = "Sortie du " + now.toLocaleDateString("fr-FR", options);
      newTrip.date = now;
      newTrip.startedAt = moment().format(moment.HTML5_FMT.TIME_SECONDS);
    } else {
      Object.assign(newTrip, TripDates.afterwardsDefaults());
    }

    return new Promise<string>((resolve, reject) => {
      this.getDatabase()
        .onCreationTrip.put(newTrip)
        .then((id) => resolve(id), reject);
    });
  }

  /**
   * Demande confirmation quand la sortie dépasse la durée plausible paramétrée (#237).
   *
   * @return true si la durée est plausible ou confirmée, false si le pêcheur veut corriger
   */
  static confirmPlausibleTripDuration(trip: TripPeriodFields): Promise<boolean> {
    return ReferentialService.getTripSettings().then((settings) => {
      if (!TripDates.exceedsPlausibleDuration(trip, settings.maxPlausibleTripDays)) {
        return true;
      }
      return Helpers.confirm(
        `La sortie dure plus de ${settings.maxPlausibleTripDays} jours (${TripDates.formatMultiDayPeriod(trip)}).`,
        "Êtes-vous sûr des dates de la sortie ?",
        "Corriger",
        "Confirmer"
      ).then(
        () => true,
        () => false
      );
    });
  }

  static newLiveTrip(): Promise<string> {
    return TripsService.newTrip("Live");
  }

  static newAfterwardsTrip(): Promise<string> {
    return TripsService.newTrip("Afterwards");
  }

  static getTrip(id: any, callback: (trip: any) => any) {
    if (id == Constants.NEW_TRIP_ID || id == Constants.RUNNING_ID) {
      this.getDatabase()
        .onCreationTrip.get(id)
        .then((aaa) => {
          if (!aaa.speciesIds) {
            aaa.speciesIds = [];
          }
          callback(aaa);
        });
    } else {
      this.getDatabase()
        .dirtyTrips.get(id)
        .then((aaa) => {
          if (aaa) {
            console.debug("Sortie trouvée dans les dirtyTrips :", aaa);
            callback(aaa);
          } else {
            // Il faut charger le trip depuis le back
            const url: string = `/v1/trips/${id}`;
            this.backendGet(url).then((bbb: any) => {
              console.debug("Sortie récupérée depuis le back :", bbb);
              callback(TripsService.backendTripToTrip(bbb));
            });
          }
        });
    }
  }

  static backendCatchToCatchBean(
    realDate: moment.Moment,
    input: any
  ): CatchBean {
    const result: any = {
      tripId: input.tripId,
      id: input.id,
      speciesId: input.speciesId,
      size: input.size,
      weight: input.weight,
      // Lot et classe de taille (#196) : sans eux, une prise rouverte depuis le
      // serveur repassait à 1 poisson sans classe, et l'enregistrer effaçait le lot.
      quantity: input.quantity,
      lotMinSize: input.lotMinSize,
      lotMaxSize: input.lotMaxSize,
      keep: input.keep,
      releasedStateId: input.releasedStateId,
      techniqueId: input.techniqueId,
      description: input.description,
      sampleId: input.sampleId,
      hasPicture: input.hasPicture,
      latitude: input.latitude,
      longitude: input.longitude,
      caughtAt: input.caughtAt,
      caughtOn: TripDates.fromBackendDate(input.caughtOn),
      automaticMeasure: input.automaticMeasure,
      pictureOrders: input.pictureOrders,
      hasMeasurementPicture: input.hasMeasurementPicture,
      certainty: input.certainty,
    };

    return result;
  }

  static backendTripToTrip(input: any): TripBean {
    const realDate = Helpers.parseLocalDate(input.date);
    const realCreatedOn = Helpers.parseLocalDateTime(input.createdOn);

    const catchs: CatchBean[] = [];
    if (input.catchs) {
      input.catchs.forEach((aCatch: any) => {
        const aCatchBean: CatchBean = TripsService.backendCatchToCatchBean(
          moment(realDate),
          aCatch
        );
        catchs.push(aCatchBean);
      });
    }

    const result: any = {
      id: input.id,
      createdOn: realCreatedOn,
      mode: input.mode,
      type: input.type,
      name: input.name,
      // L'API renvoie waterEntityId (#3) ; le modèle mobile lit lakeId.
      lakeId: input.lakeId ?? input.waterEntityId,
      weatherId: input.weatherId,
      date: realDate,
      speciesIds: input.speciesIds || [],
      allSpecies: !!input.allSpecies,
      techniqueIds: input.techniqueIds || [],
      catchs: catchs,
      startedAt: input.startedAt,
      endDate: TripDates.fromBackendDate(input.endDate),
      finishedAt: input.finishedAt,
      pauses: input.pauses || [],
      pauseMinutes: input.pauseMinutes || 0,
      beginLatitude: input.beginLatitude,
      beginLongitude: input.beginLongitude,
      endLatitude: input.endLatitude,
      endLongitude: input.endLongitude,
    };

    if (input.modifiableUntil) {
      result.modifiableUntil = Helpers.parseLocalDateTime(
        input.modifiableUntil
      );
    }
    if (input.deletableUntil) {
      result.deletableUntil = Helpers.parseLocalDateTime(input.deletableUntil);
    }
    return result;
  }

  static storedTripToLight(input: TripBean): TripLight {
    const seconds: number = TripDates.durationSeconds(input as any);
    const catchsCount: number = input.catchs ? input.catchs.length : 0;

    const result: TripLight = <any>input;
    (result as any).endDate = TripDates.endIsoDate(input as any);
    result.modifiable = true;
    result.deletable = true;
    result.durationInSeconds = seconds;
    result.fishingDurationInSeconds = TripDates.fishingDurationSeconds(input as any);
    result.catchsCount = catchsCount;
    // Sortie issue de dirtyTrips = non encore synchronisée (#10) : badge « En
    // attente ». Les sorties serveur passent par backendTripToLight (pas de flag).
    (result as any).pending = true;

    return result;
  }

  static backendTripToLight(input: any): TripLight {
    const realDate = Helpers.parseLocalDate(input.date);
    input.date = realDate;
    input.endDate = TripDates.fromBackendDate(input.endDate);
    return input;
  }

  /** Sites pêchés et années proposés pour filtrer « Mes sorties » (#416). */
  static getMyTripsFilters(): Promise<MyTripsFilters> {
    return this.backendGet("/v1/trips/filters");
  }

  /** Vrai si la sortie locale correspond au lieu et à l'année filtrés (#416). */
  static matchesTripFilter(trip: TripLight, filter: MyTripsFilter): boolean {
    const spotId = (trip as any).lakeId ?? trip.waterEntityId;
    const sameSpot = !filter.waterEntityId || spotId === filter.waterEntityId;
    const sameYear = !filter.year || new Date(trip.date).getFullYear() === Number(filter.year);
    return sameSpot && sameYear;
  }

  static listTrips(
    sortDown: boolean,
    searchTerm: string,
    rawPageIndex?: number,
    pageSize: number = 10,
    filter: MyTripsFilter = {}
  ): Promise<TripsAndCount> {
    const pageIndex = rawPageIndex || 0;

    return new Promise<TripsAndCount>((resolve, reject) => {
      const result: TripLight[] = [];

      const dirtyTripsIds: string[] = [];
      let matchingDirtyCount = 0;

      this.getDatabase().dirtyTrips.toArray((trips) => {
        trips.forEach((trip) => {
          if (!TripsService.isSyncable(trip)) {
            // Brouillon de création abandonné : ce n'est pas une sortie.
            return;
          }
          const tripLight: TripLight = TripsService.storedTripToLight(trip);
          dirtyTripsIds.push(tripLight.id);
          if (!TripsService.matchesTripFilter(tripLight, filter)) {
            return;
          }
          matchingDirtyCount++;
          if (pageIndex === 0) {
            result.push(tripLight);
          }
        });
      });

      const page = {
        pageNumber: pageIndex,
        pageSize: pageSize,
        desc: sortDown,
        term: searchTerm,
        waterEntityId: filter.waterEntityId || undefined,
        year: filter.year || undefined,
      };

      const promise = this.backendGetWithArgs("/v1/trips", page);
      this.timeout(5000, promise).then(
        (trips: any) => {
          console.debug("Sorties récupérées depuis le back :", trips);
          trips.elements.forEach((trip: TripLight) => {
            if (dirtyTripsIds.indexOf(trip.id) == -1) {
              const tl: TripLight = TripsService.backendTripToLight(trip);
              result.push(tl);
            }
          });
          const count: number = matchingDirtyCount + trips.count;
          const tripsAndCount = new TripsAndCount(result, count);
          resolve(tripsAndCount);
        },
        (error) => {
          // Serveur injoignable : soit le wrapper de 5 s a expiré, soit la
          // requête a échoué au niveau transport — `backendGetWithArgs`
          // remonte désormais ce cas immédiatement au lieu de rester en
          // attente. Dans les deux cas on affiche la liste locale avec le
          // marqueur hors ligne plutôt qu'une erreur.
          if (error && (error.timeoutReached || error.networkError)) {
            console.error("Erreur pendant le chargement des sorties", error);
            const tripsAndCount = new TripsAndCount(
              result,
              matchingDirtyCount
            );
            tripsAndCount.offlineMarker = true;
            resolve(tripsAndCount);
          } else {
            reject(error);
          }
        }
      );
    });
  }

  static async catchMarkers() {
    const markers = await this.backendGet("/v1/trips/markers");
    return markers;
  }

  /**
   * Termine la phase d'ajout de captures sur une sortie (trip.id == Constants.RUNNING_ID)
   */
  static async finishTripCatchs(trip: TripMain): Promise<void> {
    if (trip.id == Constants.RUNNING_ID) {
      const source: DeviceType = await Helpers.getDeviceType();
      const frontendVersion = import.meta.env.VITE__PACKAGE_JSON_VERSION;

      return new Promise<void>((resolve, reject) => {
        if (trip.mode == "Live") {
          // Sortie en direct finie un autre jour que celui où elle a commencé (#237) :
          // la date de fin est celle du jour où on la termine.
          const now = moment();
          trip.finishedAt = now.format(moment.HTML5_FMT.TIME_SECONDS);
          trip.endDate = TripDates.toIsoDate(now.toDate());
          // Sortie finie en pause (#381) : la pause s'arrête à la fin de la sortie.
          TripsService.closeOpenPause(trip, now);
        }

        const tripBean: TripBean = <TripBean>trip;
        tripBean.source = source;
        tripBean.frontendVersion = frontendVersion;
        if (!tripBean.techniqueIds) {
          tripBean.techniqueIds = [];
        }
        if (trip.catchs) {
          trip.catchs.forEach((c) => {
            if (tripBean.techniqueIds.indexOf(c.techniqueId) == -1) {
              tripBean.techniqueIds.push(c.techniqueId);
            }
          });
        }

        this.getDatabase()
          .onCreationTrip.put(tripBean)
          .then(() => {
            RunningTripBackup.push();
            resolve();
          }, reject);
      });
    } else {
      throw (
        "Ne doit être appelé que sur une sortie en cours de création. Id=" +
        trip.id
      );
    }
  }

  /** Met la sortie en direct en pause (#381) et l'enregistre. */
  static pauseTrip(trip: TripMain): Promise<string> {
    if (!TripDates.isPaused(trip)) {
      trip.pauses = [...(trip.pauses || []), { begin: TripDates.toLocalDateTime() }];
    }
    return this.saveTrip0(trip);
  }

  /** Reprend la pêche sur une sortie en direct en pause (#381) et l'enregistre. */
  static resumeTrip(trip: TripMain): Promise<string> {
    TripsService.closeOpenPause(trip, moment());
    return this.saveTrip0(trip);
  }

  /** Termine la pause en cours, s'il y en a une. */
  static closeOpenPause(trip: TripPeriodFields, now: moment.Moment) {
    if (TripDates.isPaused(trip)) {
      trip.pauses![trip.pauses!.length - 1].end = TripDates.toLocalDateTime(now);
    }
  }

  static saveTrip0(trip: any): Promise<string> {
    return new Promise<string>((resolve, reject) => {
      if (trip.id == Constants.NEW_TRIP_ID || trip.id == Constants.RUNNING_ID) {
        this.getDatabase()
          .onCreationTrip.put(trip)
          .then((savedId) => {
            console.debug("Sauvegardé dans onCreationTrip", savedId);
            if (savedId == Constants.RUNNING_ID) {
              RunningTripBackup.push();
            }
            resolve(savedId);
          }, reject);
      } else {
        const tripBean: TripBean = <TripBean>trip;
        this.setSaveDelayMarker(tripBean);
        this.getDatabase()
          .dirtyTrips.put(tripBean)
          .then((savedId) => {
            console.debug("Sauvegardé dans dirtyTrips", savedId);
            resolve(savedId);
          }, reject);
      }
    });
  }

  static saveTripMeta(trip: TripMeta, callback: () => void) {
    this.saveTrip0(trip).then((aaa) => {
      console.debug(aaa);
      callback();
    });
  }

  static saveTripSpecies(trip: TripSpecies, callback: () => void) {
    this.saveTrip0(trip).then((aaa) => {
      console.debug(aaa);
      callback();
    });
  }

  static saveTrip(trip: TripBean, callback: () => void) {
    this.saveTrip0(trip).then((aaa) => {
      console.debug(aaa);
      callback();
    });
  }

  static deleteDirtyTrip() {
    this.getDatabase().onCreationTrip.delete(Constants.NEW_TRIP_ID);
  }

  static deleteRunningTrip() {
    this.getDatabase().onCreationTrip.delete(Constants.RUNNING_ID);
  }

  /** Abandon de la sortie en création ou en cours : sa copie serveur est supprimée (#378). */
  static cancelCreations(): Promise<void> {
    return this.getDatabase()
      .onCreationTrip.get(Constants.RUNNING_ID)
      .then((runningTrip?: TripBean) => {
        RunningTripBackup.discard(runningTrip?.runningDraftId);
        this.clearCreations();
      });
  }

  /** Vide les sorties en création, sans toucher à la copie serveur de la sortie en cours. */
  static clearCreations() {
    this.deleteDirtyTrip();
    this.deleteRunningTrip();
  }

  /**
   * Appelé quand on a terminé l'initialisation de la sortie (meta + espèces)
   */
  static finishTripBootstrap(
    trip: TripSpecies,
    callback: (id: string) => void
  ) {
    if (trip.id == Constants.NEW_TRIP_ID) {
      trip.id = Constants.RUNNING_ID;
      trip.runningDraftId = RunningTripBackup.newDraftId();

      const finish = () => {
        TripsService.saveTripSpecies(trip, () => {
          this.deleteDirtyTrip();
          callback(trip.id!);
        });
      };

      if (trip.mode == "Live") {
        // Date et heure de début prises ensemble : la sortie a pu être créée la veille.
        trip.date = new Date();
        trip.startedAt = moment().format(moment.HTML5_FMT.TIME_SECONDS);

        GeolocationService.checkWatchAndGetPositionUntilTimeout().then(
          (position) => {
            // Ne pas écraser une position déjà choisie sur la carte (#9, pin +
            // attribution) : le choix manuel prime sur le GPS en mode Live.
            if (trip.beginLatitude == null || trip.beginLongitude == null) {
              trip.beginLatitude = position.coords.latitude;
              trip.beginLongitude = position.coords.longitude;
            }
            console.info(
              `Coordonnées de début de sortie : ${trip.beginLatitude},${trip.beginLongitude}`
            );
            finish();
          },
          (error) => {
            console.warn("Pas de coordonnées GPS", error);
            finish();
          }
        );
      } else {
        finish();
      }
    } else {
      TripsService.saveTripSpecies(trip, () => {
        callback(trip.id!);
      });
    }
  }

  static removeSaveDelayMarker(someObject: TripBean) {
    delete someObject.saveDelayMarker;
  }

  static setSaveDelayMarker(someObject: TripBean) {
    someObject.saveDelayMarker = new Date();
  }

  /**
   * Une sortie n'est poussable au serveur que si elle porte les champs
   * obligatoires du modèle serveur (`day` et `water_entity_id` sont NOT NULL).
   *
   * `saveTrip0` bascule une sortie de `onCreationTrip` vers `dirtyTrips` dès
   * qu'elle a un identifiant, donc AVANT que la saisie soit complète. Une
   * création abandonnée en cours de route laisse ainsi dans la file un
   * brouillon sans date ni plan d'eau : il échouait à chaque passe de synchro
   * (500 côté serveur, date vide non parsable) et s'affichait indéfiniment
   * comme une ligne vide « Non synchronisée » que l'utilisateur ne pouvait pas
   * résoudre. On ne le pousse plus et on ne le présente plus comme une sortie.
   */
  static isSyncable(someObject: TripBean): boolean {
    const hasDate = !!(someObject as any).date;
    const hasWaterEntity = !!(
      (someObject as any).lakeId || (someObject as any).waterEntityId
    );
    return hasDate && hasWaterEntity;
  }

  /**
   * Nombre de sorties en attente de synchronisation (#53), affiché dans le
   * bandeau hors-ligne et la liste. Les brouillons incomplets ne sont pas des
   * sorties (cf. isSyncable) et ne sont donc pas comptés.
   */
  static countPendingTrips(): Promise<number> {
    return this.getDatabase()
      .dirtyTrips.toArray()
      .then((trips) => trips.filter((t) => TripsService.isSyncable(t)).length);
  }

  /**
   * Indique si la sauvegarde de la sortie doit être différée ou non
   */
  static shouldDelaySave(someObject: TripBean): boolean {
    if (!someObject.saveDelayMarker) {
      return false;
    }
    const delayMoment = moment(someObject.saveDelayMarker);
    const now = moment();
    const durationMillis = now.diff(delayMoment);
    const durationInMinutes = durationMillis / (60 * 1000);
    // On diffère les sauvegardes non explicites de moins de 30 min
    const result = durationInMinutes < 30;
    return result;
  }

  /**
   * Appelé quand la sortie est complète et qu'on veut la sauvegarder sur le serveur
   */
  static sendTrip(trip: TripBean): Promise<string> {
    if (trip.id == Constants.RUNNING_ID) {
      trip.id = "" + new Date().getTime();
    }
    this.removeSaveDelayMarker(trip);
    return new Promise<string>((resolve, _reject) => {
      this.getDatabase()
        .dirtyTrips.put(trip)
        .then((savedTripId) => {
          console.info("Nouvelle sortie dans les dirtyTrips", savedTripId);
          resolve(savedTripId);
        });
    });
  }

  static doSendTripAndCancelCreations(trip: TripBean): Promise<string> {
    return new Promise<string>((resolve, reject) => {
      const db = this.getDatabase();

      const finalize = () => {
        // Sortie finalisée hors ligne, sans validation hydro : statut PENDING.
        // Le serveur recalcule l'attribution (CONFIRMED/OVERRIDDEN) au push.
        if (NetworkStatusService.isOffline() && !trip.hydroValidation) {
          trip.hydroValidation = "PENDING";
        }
        // La copie serveur de la sortie en cours (#378) est supprimée par la
        // création de la sortie, ou après sa synchronisation.
        RunningTripBackup.close(trip.runningDraftId);
        this.sendTrip(trip).then((savedTripId) => {
          this.clearCreations();
          resolve(savedTripId);
        }, reject);
      };

      // Plafond (#10) : on refuse une NOUVELLE sortie non synchronisée au-delà de
      // la limite (une sortie déjà en attente, re-sauvegardée, n'est pas comptée).
      // Le plafond s'applique quel que soit l'état réseau (une sync en échec
      // prolongé ne doit pas laisser gonfler la file indéfiniment).
      Promise.all([db.dirtyTrips.count(), db.dirtyTrips.get(trip.id)]).then(
        ([count, existing]) => {
          if (!existing && count >= TripsService.MAX_OFFLINE_TRIPS) {
            reject({
              offlineLimitReached: true,
              message: `Limite de ${TripsService.MAX_OFFLINE_TRIPS} sorties non synchronisées atteinte. Reconnectez-vous pour synchroniser vos sorties avant d'en créer de nouvelles.`,
            });
            return;
          }
          finalize();
        },
        // Fail-open : une erreur de lecture IndexedDB ne doit pas bloquer la
        // finalisation d'une sortie (chemin critique) — on tente le save.
        () => finalize()
      );
    });
  }

  /**
   * Appelé quand la sortie est complète et qu'on veut la sauvegarder sur le serveur (trip.id == Constants.RUNNING_ID)
   */
  static sendTripAndCancelCreations(trip: TripBean): Promise<string> {
    // Le point de fin de sortie (#86) n'est plus capturé automatiquement depuis
    // le GPS : le pêcheur le place lui-même sur la carte du récapitulatif
    // (TripPositionsMap éditable), quand il le souhaite. Il reste optionnel.
    return this.doSendTripAndCancelCreations(trip);
  }

  /**
   * Pousse au serveur les sorties locales. {@code force} (« Synchroniser maintenant »)
   * envoie aussi les sorties modifiées il y a moins de 30 min (cf. shouldDelaySave).
   */
  static syncTrips(force: boolean = false): Promise<boolean> {
    // Verrou anti-concurrence : la sync peut être déclenchée par plusieurs
    // sources (poll 30 s, évènement de retour réseau #10, ask-for-sync-check).
    // Sans ce garde, deux passes simultanées peuvent lire les mêmes dirtyTrips
    // et POSTer deux fois la même sortie avant le premier delete.
    if (TripsService.syncInProgress) {
      console.debug("Synchronisation déjà en cours, déclenchement ignoré");
      return Promise.resolve(false);
    }
    TripsService.syncInProgress = true;

    const result: Promise<boolean> = new Promise<boolean>((resolve, reject) => {
      // Durcissement : on chaîne la promesse de `toArray()` (et non sa seule
      // callback) et on protège le corps par un try/catch. Sans cela, un échec
      // de lecture IndexedDB ou une exception synchrone levée pendant la passe
      // laisserait cette promesse ne jamais se régler ; `syncInProgress`
      // resterait à `true` et toutes les synchronisations suivantes seraient
      // ignorées jusqu'au redémarrage de l'application.
      RunningTripBackup.settled()
        .then(() => this.getDatabase().dirtyTrips.toArray())
        .then((dirtyTrips) => {
          try {
            if (dirtyTrips && dirtyTrips.length > 0) {
              TripsService.doSyncDirtyTrips(dirtyTrips, force, resolve, reject);
            } else {
              console.info("Aucune sortie à synchroniser");
              resolve(false);
            }
          } catch (e) {
            reject(e);
          }
        }, reject);
    });

    return result.then(
      (someSaved) => {
        TripsService.syncInProgress = false;
        return someSaved;
      },
      (error) => {
        TripsService.syncInProgress = false;
        throw error;
      }
    );
  }

  static doSyncDirtyTrips(
    dirtyTrips: TripBean[],
    force: boolean,
    resolve: (value: boolean | PromiseLike<boolean>) => void,
    reject: (cause: any) => void
  ) {
    console.info(`${dirtyTrips.length} sorties à synchroniser`);
    let someTripsSaved: boolean = false;
    const allPromises: Promise<void>[] = [];
    dirtyTrips.forEach((dirtyTrip: TripBean) => {
      if (!force && this.shouldDelaySave(dirtyTrip)) {
        console.debug(
          `On ignore la sortie qui est peut-être encore en cours de modif`,
          dirtyTrip.id
        );
      } else if (!this.isSyncable(dirtyTrip)) {
        console.warn(
          `Brouillon incomplet (ni date ni plan d'eau), non poussé au serveur`,
          dirtyTrip.id
        );
      } else {
        // On agrège la promesse DÉJÀ traitée (succès comme échec), pas la
        // promesse brute : sinon une seule sortie non synchronisable (brouillon
        // incomplet rejeté en 500, par exemple) faisait rejeter le
        // `Promise.all` ci-dessous, `resolve(someTripsSaved)` n'était jamais
        // appelé et l'évènement « trips-saved » jamais émis — les sorties
        // pourtant bien remontées restaient affichées « Non synchronisée ».
        const settled = this.syncTrip(dirtyTrip).then(
          () => {
            this.getDatabase().dirtyTrips.delete(dirtyTrip.id!);
            someTripsSaved = true;
            console.debug("Trip saved !");
          },
          (error) => {
            console.error("Unable to sync trip ", error);
          }
        );
        allPromises.push(settled);
      }
    });

    Promise.all(allPromises).then(() => {
      resolve(someTripsSaved);
    }, reject);
  }

  static hasOtherSpecies(trip: TripBean): boolean {
    if (trip.otherSpecies) {
      return true;
    }
    if (trip.catchs && trip.catchs.length > 0) {
      for (let i: number = 0; i < trip.catchs.length; i++) {
        const someCatch = trip.catchs[i];
        if (someCatch.otherSpecies) {
          return true;
        }
      }
    }

    return false;
  }

  static syncTrip(trip: TripBean): Promise<void> {
    // Le modèle mobile porte `lakeId`, l'API attend `waterEntityId` (réalignement
    // #3, non propagé au payload de création — bug de sync : water_entity_id NOT
    // NULL violé côté serveur). Pont à l'envoi, sans renommer tout le modèle
    // interne (hors scope). Idem pour les captures rattachées.
    const payload: any = { ...trip };
    // Dates en AAAA-MM-JJ local (#237) : sérialisée par JSON.stringify, une Date part
    // en UTC et le serveur en garde le jour UTC, soit la veille pour minuit en France.
    if (payload.date instanceof Date) {
      payload.date = TripDates.toIsoDate(payload.date);
    }
    // Pauses (#381) toujours envoyées, même vides : sans elles, le serveur garde celles
    // déjà enregistrées (applis antérieures). Une pause sans reprise n'est pas envoyée.
    payload.pauses = (payload.pauses || []).filter((pause: any) => pause && pause.begin && pause.end);
    payload.pauseMinutes = payload.pauses.length > 0 ? undefined : payload.pauseMinutes || 0;
    if (payload.waterEntityId == null && payload.lakeId != null) {
      payload.waterEntityId = payload.lakeId;
    }
    if (Array.isArray(payload.catchs)) {
      payload.catchs = payload.catchs.map((c: any) =>
        c && c.waterEntityId == null && c.lakeId != null
          ? { ...c, waterEntityId: c.lakeId }
          : c
      );
    }

    return new Promise((resolve, reject) => {
      console.debug("On essaye de sauvegarder la sortie", payload);
      if (trip.createdOn) {
        this.backendPut(`/v1/trips/${trip.id}`, payload).then((r) => {
          PicturesService.checkForPicturesToRename(r);
          if (this.hasOtherSpecies(trip)) {
            ReferentialService.clearSpeciesCustomCache();
          }
          resolve();
        }, reject);
      } else {
        this.backendPost("/v1/trips", payload).then((r) => {
          PicturesService.checkForPicturesToRename(r);
          if (this.hasOtherSpecies(trip)) {
            ReferentialService.clearSpeciesCustomCache();
          }
          resolve();
        }, reject);
      }
    });
  }

  static getLatestCatchSpecies(someTrip: TripBean): string | undefined {
    if (someTrip.catchs && someTrip.catchs.length > 0) {
      const latestCatch = someTrip.catchs[someTrip.catchs.length - 1];
      return latestCatch.speciesId;
    }
    return;
  }

  static getLatestCatchTechniques(someTrip: TripBean): string | undefined {
    if (someTrip.catchs && someTrip.catchs.length > 0) {
      const latestCatch = someTrip.catchs[someTrip.catchs.length - 1];
      return latestCatch.techniqueId;
    }
    return;
  }

  static getTripAndCatch(
    tripId: any,
    catchId: any,
    callback: (t: TripBean, c: CatchSummary) => void
  ) {
    TripsService.getTrip(tripId, (trip: TripBean) => {
      let result: CatchSummary = { id: catchId };
      if (trip.catchs) {
        trip.catchs.forEach((someCatch: CatchBean) => {
          if (catchId == someCatch.id) {
            // caughtOn : AAAA-MM-JJ côté mobile (#237), typé Date par BackendPojos.
            result = someCatch as unknown as CatchSummary;
          }
        });
      }
      if (result.id == Constants.NEW_CATCH_ID) {
        if (trip.mode == "Live") {
          result.caughtAt = moment().format(moment.HTML5_FMT.TIME_SECONDS);
          result.caughtOn = TripDates.toIsoDate(new Date());
        }

        // On essaye de récupérer la dernière espèce capturée pour sélectionner la même
        const latestSpeciesId = this.getLatestCatchSpecies(trip);
        if (latestSpeciesId) {
          result.speciesId = latestSpeciesId;
        }

        // On essaye de récupérer la dernière technique utilisée pour sélectionner la même,
        // à défaut la technique de la sortie si elle n'en déclare qu'une (#411)
        const latestTechniqueId = this.getLatestCatchTechniques(trip);
        if (latestTechniqueId) {
          result.techniqueId = latestTechniqueId;
        } else if (trip.techniqueIds && trip.techniqueIds.length === 1) {
          result.techniqueId = trip.techniqueIds[0];
        }
      }
      callback(trip, result);
    });
  }

  static saveCatch(
    tripId: any,
    aCatch: CatchBean,
    callback: (catchId: string) => void
  ) {
    TripsService.getTrip(tripId, (trip: TripBean) => {
      if (!trip.catchs) {
        trip.catchs = [];
      }
      let found = false;
      for (let i: number = 0; i < trip.catchs.length; i++) {
        const someCatch = trip.catchs[i];
        if (aCatch.id == someCatch.id) {
          found = true;
          trip.catchs[i] = aCatch;
        }
      }
      if (!found) {
        if (aCatch.id == Constants.NEW_CATCH_ID) {
          aCatch.id = new Date().getTime().toString();
        }
        trip.catchs.push(aCatch);
      }
      TripsService.saveTrip(trip, () => {
        callback(aCatch.id);
      });
    });
  }

  static deleteCatch(tripId: any, catchId: any, callback: () => void) {
    PicturesService.deleteAllPicturesForCatch(catchId);
    TripsService.getTrip(tripId, (trip: TripBean) => {
      if (!trip.catchs) {
        trip.catchs = [];
      }
      let foundAtIndex: number = -1;
      for (let i: number = 0; i < trip.catchs.length; i++) {
        const someCatch = trip.catchs[i];
        if (catchId == someCatch.id) {
          foundAtIndex = i;
        }
      }
      if (foundAtIndex >= 0) {
        trip.catchs.splice(foundAtIndex, 1);
      }
      TripsService.saveTrip(trip, () => {
        callback();
      });
    });
  }

  static deleteTrip(tripId: any, callback: () => void) {
    this.getDatabase().dirtyTrips.delete(tripId);
    this.backendDelete(`/v1/trips/${tripId}`).then(callback);
  }

  /**
   * Une sortie se supprime pendant 30 jours après sa création ; une sortie
   * encore en cours de création (jamais envoyée) reste toujours supprimable.
   */
  static isDeletable(trip: { createdOn?: Date; modifiableUntil?: Date; deletableUntil?: Date }): boolean {
    if (trip.deletableUntil) {
      return true;
    }
    return !trip.modifiableUntil && !trip.createdOn;
  }

  static deleteTrips(tripIds: string[]): Promise<void> {
    console.info("Supprime les sorties", tripIds);
    return this.backendDelete(`/v1/trips`, tripIds);
  }

  /**
   * Sortie en cours du téléphone ; absente (stockage vidé), elle est reprise
   * depuis sa copie serveur (#378).
   */
  static getLocalOrRestoredRunningTrip(): Promise<TripMain | undefined> {
    const db = this.getDatabase();
    return db.onCreationTrip.get(Constants.RUNNING_ID).then((runningTrip) => {
      if (runningTrip) {
        return runningTrip;
      }
      return RunningTripBackup.restore().then((restored) =>
        restored ? db.onCreationTrip.get(Constants.RUNNING_ID) : undefined
      );
    });
  }

  static getRunningTrip(): Promise<TripMain> {
    return new Promise<TripMain>((resolve, reject) => {
      this.getLocalOrRestoredRunningTrip()
        .then((runningTrip) => {
          if (runningTrip) {
            if (runningTrip.mode == "Live") {
              // Une sortie en direct peut durer plusieurs jours (#237, pêche de la carpe) ;
              // au-delà de la durée plausible, elle a sans doute été oubliée : on la bascule
              // en sortie a posteriori pour que le pêcheur en corrige les dates.
              ReferentialService.getTripSettings().then((settings) => {
                const daysSinceStart = moment().diff(moment(runningTrip.date).startOf("day"), "days");
                if (daysSinceStart <= settings.maxPlausibleTripDays) {
                  resolve(runningTrip);
                } else {
                  console.debug(
                    "Il y avait une sortie live en cours depuis trop longtemps, on la bascule en sortie à posteriori"
                  );
                  runningTrip.mode = "Afterwards";
                  // Pause jamais reprise (#381) : sa reprise est inconnue, elle est abandonnée.
                  runningTrip.pauses = (runningTrip.pauses || []).filter((pause) => !!pause.end);
                  this.saveTrip(runningTrip as unknown as TripBean, () => {
                    resolve(runningTrip);
                  });
                }
              });
            } else {
              resolve(runningTrip);
            }
          } else {
            reject("Pas de running trip");
          }
        });
    });
  }

  static hasRunningTrip(): Promise<boolean> {
    return new Promise<boolean>((resolve, _reject) => {
      this.getRunningTrip().then(
        () => resolve(true),
        () => resolve(false)
      );
    });
  }

  static newSampleId(): Promise<string> {
    return new Promise<string>((resolve, reject) => {
      ProfileService.getProfile().then((profile) => {
        const now = moment();
        // TODO AThimel 01/04/2020 Pour l'instant on garanti l'unicité sur la base de :
        // TODO AThimel 01/04/2020   [jour-du-mois] * 1440 + [heure] * 60 + [minute]
        // TODO AThimel 01/04/2020 Quand on saura en assurer l'unicité, utiliser une séquence propre au [sampleBaseId]
        let number = now.date() * (24 * 60) + now.hours() * 60 + now.minutes();
        if (localStorage) {
          if (localStorage.highestSampleId >= number) {
            number = parseInt(localStorage.highestSampleId) + 1;
          }
          localStorage.highestSampleId = number;
        }
        const result = profile.sampleBaseId + "-" + number;
        resolve(result);
      }, reject);
    });
  }
}
