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

import RunningTripBackup from "@/services/RunningTripBackup";
import NetworkStatusService from "@/services/NetworkStatusService";
import Constants from "@/services/Constants";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";

/**
 * Sortie en cours recopiée sur le serveur (#378) : envoi à chaque étape avec
 * file d'attente hors ligne, reprise quand le stockage local a été vidé, et
 * jamais de reprise d'une sortie validée ou abandonnée.
 */

const CLOSED_KEY = "carnet-closed-running-trips";

interface FakeDb {
  creations: Map<string, any>;
  dirty: any[];
}

let db: FakeDb;
let offline: boolean;
let put: ReturnType<typeof vi.fn>;
let get: ReturnType<typeof vi.fn>;
let del: ReturnType<typeof vi.fn>;

function runningTrip(draftId: string, catchCount: number) {
  const catchs = Array.from({ length: catchCount }, (_, i) => ({ id: `c${i}`, speciesId: "s" }));
  return { id: Constants.RUNNING_ID, mode: "Live", date: new Date(2026, 11, 7, 8, 0), runningDraftId: draftId, catchs };
}

function resetBackupState() {
  const backup = RunningTripBackup as any;
  backup.queue = Promise.resolve();
  backup.pushPending = true;
  RunningTripBackup.forgetSession();
}

beforeEach(() => {
  db = { creations: new Map(), dirty: [] };
  offline = false;
  localStorage.clear();
  resetBackupState();
  put = vi.fn().mockResolvedValue(undefined);
  get = vi.fn().mockResolvedValue(undefined);
  del = vi.fn().mockResolvedValue(undefined);
  vi.spyOn(NetworkStatusService, "isOffline").mockImplementation(() => offline);
  vi.spyOn(RunningTripBackup, "backendPut").mockImplementation(put as any);
  vi.spyOn(RunningTripBackup, "backendGet").mockImplementation(get as any);
  vi.spyOn(RunningTripBackup, "backendDelete").mockImplementation(del as any);
  vi.spyOn(RunningTripBackup, "getDatabase").mockImplementation(
    () =>
      ({
        onCreationTrip: {
          get: (id: string) => Promise.resolve(db.creations.get(id)),
          put: (trip: any) => {
            db.creations.set(trip.id, trip);
            return Promise.resolve(trip.id);
          },
        },
        dirtyTrips: { toArray: () => Promise.resolve(db.dirty) },
      }) as any
  );
});

afterEach(() => {
  vi.restoreAllMocks();
});

describe("RunningTripBackup.push", () => {
  it("envoie la dernière version locale de la sortie en cours", async () => {
    db.creations.set(Constants.RUNNING_ID, runningTrip("d1", 1));
    const first = RunningTripBackup.push();
    db.creations.set(Constants.RUNNING_ID, runningTrip("d1", 2));
    await Promise.all([first, RunningTripBackup.push()]);

    const lastDraft = put.mock.calls[put.mock.calls.length - 1][1];
    expect(put).toHaveBeenCalledWith("/v1/running-trip", expect.anything());
    expect(lastDraft.draftId).toBe("d1");
    expect(lastDraft.content.catchs).toHaveLength(2);
  });

  it("met l'envoi en attente hors ligne et le fait au retour du réseau", async () => {
    db.creations.set(Constants.RUNNING_ID, runningTrip("d1", 2));
    offline = true;
    await RunningTripBackup.push();
    expect(put).not.toHaveBeenCalled();

    offline = false;
    await RunningTripBackup.flush();
    expect(put).toHaveBeenCalledTimes(1);
  });

  it("garde la sortie et refait l'envoi après une session expirée", async () => {
    db.creations.set(Constants.RUNNING_ID, runningTrip("d1", 2));
    put.mockRejectedValueOnce({ status: 401 });
    await RunningTripBackup.push();
    expect(db.creations.get(Constants.RUNNING_ID).catchs).toHaveLength(2);

    await RunningTripBackup.flush();
    expect(put).toHaveBeenCalledTimes(2);
    expect(put.mock.calls[1][1].content.catchs).toHaveLength(2);
  });

  it("refait un envoi qui a échoué au passage suivant", async () => {
    db.creations.set(Constants.RUNNING_ID, runningTrip("d1", 1));
    put.mockRejectedValueOnce({ networkError: true });
    await RunningTripBackup.push();
    await RunningTripBackup.flush();
    expect(put).toHaveBeenCalledTimes(2);
  });
});

describe("RunningTripBackup.restore", () => {
  it("reprend la sortie en cours et ses captures quand le stockage local est vide", async () => {
    const saved = JSON.parse(JSON.stringify(runningTrip("d1", 2)));
    get.mockResolvedValue({ draftId: "d1", content: saved });

    expect(await RunningTripBackup.restore()).toBe(true);

    const restored = db.creations.get(Constants.RUNNING_ID);
    expect(restored.catchs).toHaveLength(2);
    expect(restored.date).toBeInstanceOf(Date);
    expect(restored.date.getDate()).toBe(7);
  });

  it("ne reprend pas une sortie abandonnée et supprime sa copie serveur", async () => {
    localStorage.setItem(CLOSED_KEY, JSON.stringify(["d1"]));
    get.mockResolvedValue({ draftId: "d1", content: runningTrip("d1", 1) });

    expect(await RunningTripBackup.restore()).toBe(false);
    await RunningTripBackup.flush();

    expect(db.creations.size).toBe(0);
    expect(del).toHaveBeenCalledWith("/v1/running-trip/d1");
  });

  it("ne reprend pas une sortie validée qui attend sa synchronisation", async () => {
    db.dirty = [{ id: "123", runningDraftId: "d1" }];
    get.mockResolvedValue({ draftId: "d1", content: runningTrip("d1", 1) });

    expect(await RunningTripBackup.restore()).toBe(false);
    expect(db.creations.size).toBe(0);
  });

  it("n'interroge le serveur qu'une fois par session", async () => {
    await RunningTripBackup.restore();
    await RunningTripBackup.restore();
    expect(get).toHaveBeenCalledTimes(1);
  });
});

describe("RunningTripBackup.close et discard", () => {
  it("supprime la copie serveur d'une sortie abandonnée", async () => {
    await RunningTripBackup.discard("d1");
    expect(del).toHaveBeenCalledWith("/v1/running-trip/d1");
    expect(RunningTripBackup.closedDraftIds()).toEqual([]);
  });

  it("garde l'abandon en mémoire tant que la suppression échoue", async () => {
    del.mockRejectedValueOnce({ networkError: true });
    await RunningTripBackup.discard("d1");
    expect(RunningTripBackup.closedDraftIds()).toEqual(["d1"]);

    await RunningTripBackup.flush();
    expect(RunningTripBackup.closedDraftIds()).toEqual([]);
  });

  it("garde la copie serveur d'une sortie validée jusqu'à sa synchronisation", async () => {
    db.dirty = [{ id: "123", runningDraftId: "d1" }];
    RunningTripBackup.close("d1");
    await RunningTripBackup.flush();
    expect(del).not.toHaveBeenCalled();

    db.dirty = [];
    await RunningTripBackup.flush();
    expect(del).toHaveBeenCalledWith("/v1/running-trip/d1");
  });
});
