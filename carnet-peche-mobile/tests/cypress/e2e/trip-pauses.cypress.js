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
/* eslint-disable no-undef */
/**
 * Temps de pause pendant une sortie (#381) : pause et reprise d'une sortie en direct,
 * durée de pêche effective dans le récapitulatif, capture refusée pendant une pause.
 * Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");

const pad = (value) => String(value).padStart(2, "0");
const localDay = (date) => `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
const localTime = (date) => `${pad(date.getHours())}:${pad(date.getMinutes())}:${pad(date.getSeconds())}`;
const yesterday = () => localDay(new Date(Date.now() - 24 * 3600 * 1000));

const loadReferentials = () =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: techniques }) =>
      cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => ({
        speciesId: species.find((s) => s.name == "Brochet").id,
        techniqueId: techniques[0].id,
        waterEntityId: waterEntities[0].id,
      }))
    )
  );

/** Sortie d'hier de 08:00 à 16:00 (8 h), créée par l'API. */
const createEightHourTrip = (pauseFields) =>
  loadReferentials().then(({ speciesId, techniqueId, waterEntityId }) => {
    const trip = {
      id: "trip-pauses-e2e",
      mode: "Live",
      type: "Border",
      name: "Pauses e2e",
      waterEntityId,
      speciesIds: [speciesId],
      otherSpecies: "",
      date: yesterday(),
      startedAt: "08:00:00",
      endDate: yesterday(),
      finishedAt: "16:00:00",
      catchs: [],
      techniqueIds: [techniqueId],
      source: "web",
      ...pauseFields,
    };
    return cy.request("POST", `${apiUrl()}/v1/trips`, trip).then(({ body }) => body[trip.id]);
  });

const visitWithoutOnboarding = (hash) =>
  cy.visit(`/#${hash}`, {
    onBeforeLoad(win) {
      win.localStorage.setItem("carnet-onboarding-done", "true");
    },
  });

/** Sortie en direct commencée il y a une heure, enregistrée par le service de l'appli. */
const startRunningTrip = () =>
  loadReferentials().then(({ speciesId, techniqueId, waterEntityId }) => {
    visitWithoutOnboarding("/trips");
    cy.wait(6000);
    cy.window().then((win) => win.eval("import('/src/services/TripsService.ts')")).then((module) => {
      const begin = new Date(Date.now() - 3600 * 1000);
      return module.default.saveTrip0({
        id: "RUNNING",
        mode: "Live",
        type: "Border",
        name: "Sortie en direct e2e",
        lakeId: waterEntityId,
        speciesIds: [speciesId],
        techniqueIds: [techniqueId],
        date: begin,
        startedAt: localTime(begin),
        catchs: [],
      });
    });
  });

describe("Temps de pause pendant une sortie (#381)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.viewport(390, 844);
    cy.loginAngler();
  });

  it("met une sortie en direct en pause, puis la reprend pour saisir une capture", () => {
    startRunningTrip();
    visitWithoutOnboarding("/trips/RUNNING/catchs");
    cy.contains("button", "Mettre en pause").click();
    cy.get(".edit-trip-catchs-pause-label").should("contain.text", "En pause");

    cy.contains("button", "Ajouter une capture").click();
    cy.contains(".dialog-c-title", "Sortie en pause");
    cy.contains("button.dialog-button", "Reprendre").click();

    cy.location("hash").should("match", /\/trips\/RUNNING\/catchs\/NEW$/);
    cy.window().then((win) => win.eval("import('/src/services/TripsService.ts')")).then((module) =>
      new Cypress.Promise((resolve) => module.default.getTrip("RUNNING", resolve))
    ).then((trip) => {
      expect(trip.pauses).to.have.length(1);
      expect(trip.pauses[0].end, "pause terminée à la reprise").to.be.a("string");
    });
  });

  it("affiche 7 h de pêche effective pour une sortie de 8 h avec 1 h de pause", () => {
    createEightHourTrip({ pauseMinutes: 60 }).then((tripId) => visitWithoutOnboarding(`/trips/${tripId}`));
    cy.contains(".some-trip-summary", "Durée de pêche effective", { timeout: 15000 })
      .should("contain.text", "7h");
  });

  it("refuse une capture saisie pendant une pause, avec ses bornes", () => {
    const pause = { begin: `${yesterday()}T12:00:00`, end: `${yesterday()}T13:00:00` };
    createEightHourTrip({ pauses: [pause] }).then((tripId) => visitWithoutOnboarding(`/trips/${tripId}/catchs/NEW`));
    cy.get("#field-species", { timeout: 15000 }).type("bro");
    cy.contains('[role="option"]', "Brochet").click();
    cy.get("#field-size").clear().type("40");
    cy.get("#field-keep-false").check({ force: true });
    cy.get("#field-technique option").eq(1).then(($option) => cy.get("#field-technique").select($option.val()));
    cy.get("#field-caughtAt").clear().type("12:30");
    cy.get(".footer").contains("Valider").click();

    cy.get(".toaster").should("contain.text", "La capture ne peut pas être horodatée pendant une pause")
      .and("contain.text", "12:00").and("contain.text", "13:00");
    cy.location("hash").should("match", /\/catchs\/NEW$/);
  });
});
