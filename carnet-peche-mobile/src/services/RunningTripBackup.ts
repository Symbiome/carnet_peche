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
import { RunningTripDraft, TripBean } from "@/pojos/BackendPojos";
import AbstractCarnetService from "@/services/AbstractCarnetService";
import Constants from "@/services/Constants";
import NetworkStatusService from "@/services/NetworkStatusService";

const RUNNING_TRIP_URL = "/v1/running-trip";
const CLOSED_DRAFT_IDS_KEY = "carnet-closed-running-trips";
const MAX_CLOSED_DRAFT_IDS = 20;
const RESTORE_TIMEOUT_MS = 5000;

/**
 * Copie sur le serveur de la sortie en cours (#378). La sortie en cours n'est
 * stockée que dans IndexedDB : si le stockage du site est vidé, elle est perdue.
 * Chaque sauvegarde locale est donc recopiée sur le serveur (file d'attente sans
 * réseau), et une sortie en cours absente du téléphone y est reprise.
 *
 * Une sortie validée ou abandonnée est « fermée » : son identifiant est retenu
 * localement pour ne jamais la reprendre, et sa copie serveur est supprimée une
 * fois la sortie synchronisée (la création de la sortie la supprime aussi).
 */
export default class RunningTripBackup extends AbstractCarnetService {
  private static queue: Promise<void> = Promise.resolve();
  // Vrai au démarrage : une sauvegarde faite hors ligne avant la fermeture de
  // l'app est envoyée au premier passage.
  private static pushPending = true;
  private static restoreDone = false;
  private static restoreInFlight?: Promise<boolean>;

  /** @return un identifiant unique pour une nouvelle sortie en cours */
  static newDraftId(): string {
    const random = Math.random().toString(36).slice(2, 10);
    return `${Date.now().toString(36)}-${random}`;
  }

  /**
   * Recopie la sortie en cours sur le serveur. Les envois sont faits l'un après
   * l'autre, chacun avec la dernière version locale ; sans réseau ou en cas
   * d'échec, l'envoi est refait au prochain passage de {@link flush}.
   */
  static push(): Promise<void> {
    this.pushPending = true;
    this.queue = this.queue.then(() => this.pushLatest());
    return this.queue;
  }

  private static pushLatest(): Promise<void> {
    if (!this.pushPending || NetworkStatusService.isOffline()) {
      return Promise.resolve();
    }
    this.pushPending = false;
    return this.getDatabase()
      .onCreationTrip.get(Constants.RUNNING_ID)
      .then((trip: TripBean | undefined) => {
        if (!trip || !trip.runningDraftId || this.closedDraftIds().includes(trip.runningDraftId)) {
          return;
        }
        const draft: RunningTripDraft = { draftId: trip.runningDraftId, content: trip };
        return this.backendPut(RUNNING_TRIP_URL, draft);
      })
      .catch((error) => {
        this.pushPending = true;
        console.warn("Sortie en cours non recopiée sur le serveur, nouvel essai plus tard", error);
      });
  }

  /**
   * @return une promesse tenue quand les envois déjà demandés sont terminés : une
   * sortie validée n'est créée qu'après, pour qu'un envoi en retard ne
   * recrée pas sa copie serveur
   */
  static settled(): Promise<void> {
    return this.queue;
  }

  /**
   * Ferme une sortie en cours validée : elle ne sera plus reprise, et sa copie
   * serveur est supprimée une fois la sortie synchronisée.
   */
  static close(draftId?: string) {
    if (draftId) {
      this.rememberClosed(draftId);
    }
  }

  /** Ferme une sortie en cours abandonnée et supprime aussitôt sa copie serveur. */
  static discard(draftId?: string): Promise<void> {
    this.close(draftId);
    return this.deleteClosedDrafts();
  }

  /**
   * Passage périodique (synchronisation des sorties) : envoie la sortie en
   * cours si un envoi est en attente, puis supprime les copies serveur des
   * sorties fermées.
   */
  static flush(): Promise<void> {
    if (NetworkStatusService.isOffline()) {
      return Promise.resolve();
    }
    if (this.pushPending) {
      this.push();
    }
    return this.deleteClosedDrafts();
  }

  /** Oublie l'état de la session (déconnexion) : la reprise sera retentée. */
  static forgetSession() {
    this.restoreDone = false;
    this.restoreInFlight = undefined;
  }

  /**
   * Reprend depuis le serveur la sortie en cours absente du téléphone, une fois
   * par session.
   *
   * @return vrai si une sortie en cours a été reprise
   */
  static restore(): Promise<boolean> {
    if (this.restoreDone || NetworkStatusService.isOffline()) {
      return Promise.resolve(false);
    }
    if (!this.restoreInFlight) {
      this.restoreInFlight = this.doRestore().finally(() => {
        this.restoreInFlight = undefined;
      });
    }
    return this.restoreInFlight;
  }

  private static async doRestore(): Promise<boolean> {
    const db = this.getDatabase();
    const localTripsBefore = await this.localDraftIds();
    let draft: RunningTripDraft | undefined;
    try {
      draft = await this.timeout(RESTORE_TIMEOUT_MS, this.backendGet(RUNNING_TRIP_URL));
    } catch (error) {
      console.warn("Sortie en cours non vérifiée sur le serveur", error);
      return false;
    }
    this.restoreDone = true;
    if (!draft || !draft.content) {
      return false;
    }
    const localTripsAfter = await this.localDraftIds();
    if (localTripsBefore.has(draft.draftId) || localTripsAfter.has(draft.draftId)) {
      return false;
    }
    if (this.closedDraftIds().includes(draft.draftId)) {
      this.deleteClosedDrafts();
      return false;
    }
    if (await db.onCreationTrip.get(Constants.RUNNING_ID)) {
      return false;
    }
    await db.onCreationTrip.put(RunningTripBackup.reviveTrip(draft.content));
    console.info("Sortie en cours reprise depuis le serveur", draft.draftId);
    return true;
  }

  /**
   * Remet une sortie en cours reçue du serveur au format local : les dates
   * stockées en Date ont été sérialisées en texte ISO.
   */
  static reviveTrip(content: { [key: string]: any }): TripBean {
    const trip: any = { ...content, id: Constants.RUNNING_ID };
    if (typeof trip.date === "string") {
      trip.date = new Date(trip.date);
    }
    if (typeof trip.saveDelayMarker === "string") {
      trip.saveDelayMarker = new Date(trip.saveDelayMarker);
    }
    if (!trip.speciesIds) {
      trip.speciesIds = [];
    }
    return trip as TripBean;
  }

  /** Identifiants des sorties en cours encore présentes dans le téléphone. */
  private static async localDraftIds(): Promise<Set<string>> {
    const db = this.getDatabase();
    const [running, dirtyTrips] = await Promise.all([
      db.onCreationTrip.get(Constants.RUNNING_ID),
      db.dirtyTrips.toArray(),
    ]);
    const ids = new Set<string>();
    [running, ...dirtyTrips].forEach((trip: TripBean | undefined) => {
      if (trip && trip.runningDraftId) {
        ids.add(trip.runningDraftId);
      }
    });
    return ids;
  }

  /**
   * Supprime sur le serveur les copies des sorties fermées et déjà
   * synchronisées, après les envois en cours.
   */
  private static deleteClosedDrafts(): Promise<void> {
    return this.queue
      .then(() => this.getDatabase().dirtyTrips.toArray())
      .then((dirtyTrips) => {
        const notYetSynced = new Set(dirtyTrips.map((trip) => trip.runningDraftId));
        const deletions = this.closedDraftIds()
          .filter((draftId) => !notYetSynced.has(draftId))
          .map((draftId) =>
            this.backendDelete(`${RUNNING_TRIP_URL}/${encodeURIComponent(draftId)}`).then(
              () => this.forgetClosed(draftId),
              (error) => console.warn("Copie serveur de la sortie en cours non supprimée", error)
            )
          );
        return Promise.all(deletions).then(() => undefined);
      })
      .catch((error) => console.warn("Nettoyage des sorties en cours fermées impossible", error));
  }

  static closedDraftIds(): string[] {
    try {
      const stored = JSON.parse(localStorage.getItem(CLOSED_DRAFT_IDS_KEY) || "[]");
      return Array.isArray(stored) ? stored : [];
    } catch (e) {
      return [];
    }
  }

  private static rememberClosed(draftId: string) {
    const ids = this.closedDraftIds().filter((id) => id !== draftId);
    ids.push(draftId);
    localStorage.setItem(CLOSED_DRAFT_IDS_KEY, JSON.stringify(ids.slice(-MAX_CLOSED_DRAFT_IDS)));
  }

  private static forgetClosed(draftId: string) {
    const ids = this.closedDraftIds().filter((id) => id !== draftId);
    localStorage.setItem(CLOSED_DRAFT_IDS_KEY, JSON.stringify(ids));
  }
}
