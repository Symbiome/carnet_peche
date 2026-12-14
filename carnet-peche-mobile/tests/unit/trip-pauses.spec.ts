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
import TripDates from "@/services/TripDates";

/** Temps de pause pendant une sortie (#381). */
describe("TripDates — pauses", () => {
  const eightHours = {
    date: new Date(2026, 11, 9),
    startedAt: "08:00:00",
    endDate: "2026-12-09",
    finishedAt: "16:00:00",
  };
  const lunch = { begin: "2026-12-09T12:00:30", end: "2026-12-09T13:00:30" };

  it("déduit une heure de pause horodatée d'une sortie de 8 h", () => {
    const trip = { ...eightHours, pauses: [lunch] };
    expect(TripDates.pauseSeconds(trip)).toBe(3600);
    expect(TripDates.fishingDurationSeconds(trip)).toBe(7 * 3600);
  });

  it("déduit une durée de pause saisie après coup", () => {
    const trip = { ...eightHours, pauseMinutes: 60 };
    expect(TripDates.fishingDurationSeconds(trip)).toBe(7 * 3600);
    expect(TripDates.formatPauseDuration(trip)).not.toBe("");
  });

  it("arrête la durée de pêche pendant une pause en cours", () => {
    const running = { date: new Date(2026, 11, 9), startedAt: "08:00:00", pauses: [{ begin: "2026-12-09T10:00:00" }] };
    const now = moment("2026-12-09T11:30:00");
    expect(TripDates.isPaused(running)).toBe(true);
    expect(TripDates.fishingDurationSeconds(running, now)).toBe(2 * 3600);
  });

  it("libelle la pause en cours et le total des pauses", () => {
    expect(TripDates.pauseLabel({ ...eightHours, pauses: [{ begin: "2026-12-09T12:05:00" }] })).toBe("En pause depuis 12:05");
    expect(TripDates.pauseLabel({ ...eightHours, pauses: [lunch] })).toBe("Pauses : 1h");
    expect(TripDates.pauseLabel(eightHours)).toBe("");
  });

  it("refuse une capture pendant une pause, pas à la minute de pause ou de reprise", () => {
    const trip = { ...eightHours, pauses: [lunch] };
    expect(TripDates.pauseContaining(trip, { caughtOn: "2026-12-09", caughtAt: "12:30" })).toEqual(lunch);
    expect(TripDates.pauseContaining(trip, { caughtOn: "2026-12-09", caughtAt: "12:00" })).toBeUndefined();
    expect(TripDates.pauseContaining(trip, { caughtOn: "2026-12-09", caughtAt: "13:00" })).toBeUndefined();
    expect(TripDates.catchDuringPauseMessage(lunch))
      .toBe(`${TripDates.CATCH_DURING_PAUSE} (pause du 09/12 12:00 au 09/12 13:00)`);
  });

  it("refuse toute capture après la mise en pause d'une sortie en cours", () => {
    const running = { date: new Date(2026, 11, 9), startedAt: "08:00:00", pauses: [{ begin: "2026-12-09T10:00:00" }] };
    expect(TripDates.pauseContaining(running, { caughtOn: "2026-12-09", caughtAt: "10:05" })).toBeDefined();
  });

  it("refuse une durée de pause qui couvre toute la sortie", () => {
    expect(TripDates.validatePeriod({ ...eightHours, pauseMinutes: 480 }, [], moment("2026-12-10")).pauseMinutesError)
      .toBe(TripDates.PAUSE_NOT_SHORTER_THAN_TRIP);
    expect(TripDates.validatePeriod({ ...eightHours, pauseMinutes: 60 }, [], moment("2026-12-10")).pauseMinutesError)
      .toBe("");
  });

  it("refuse une sortie raccourcie qui laisse une pause en dehors", () => {
    const shortened = { ...eightHours, finishedAt: "12:30:00", pauses: [lunch] };
    expect(TripDates.validatePeriod(shortened, [], moment("2026-12-10")).finishedAtError)
      .toBe(TripDates.PAUSE_OUT_OF_TRIP);
  });
});
