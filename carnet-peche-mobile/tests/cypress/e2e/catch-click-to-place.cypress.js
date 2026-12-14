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
 * Positionner une prise en touchant la carte (#375) : un clic sur la carte de
 * l'écran de capture déplace le marqueur, et la nouvelle position est enregistrée
 * avec la capture.
 *
 * Une sortie avec une capture géolocalisée est créée par l'API pour chaque test.
 * Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");

const INITIAL_POSITION = { latitude: 45.75, longitude: 4.85 };

const createTripWithCatch = () =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: techniques }) =>
      cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => {
        const yesterday = new Date(Date.now() - 24 * 3600 * 1000).toISOString().slice(0, 10);
        const speciesId = species.find((s) => s.name == "Brochet").id;
        const trip = {
          id: "catch-click-to-place-e2e",
          mode: "Afterwards",
          type: "Border",
          name: "Position de capture e2e",
          waterEntityId: waterEntities[0].id,
          speciesIds: [speciesId],
          otherSpecies: "",
          date: yesterday,
          startedAt: "08:00",
          finishedAt: "10:00",
          catchs: [{
            id: "catch-click-to-place-e2e-catch",
            speciesId,
            size: 50,
            quantity: 1,
            keep: false,
            techniqueId: techniques[0].id,
            caughtAt: "09:00",
            caughtOn: yesterday,
            certainty: "CERTAIN",
            hasPicture: false,
            pictureOrders: [],
            hasMeasurementPicture: false,
            excludeFromExport: false,
            ...INITIAL_POSITION,
          }],
          techniqueIds: [techniques[0].id],
          source: "web",
        };
        return cy.request("POST", `${apiUrl()}/v1/trips`, trip).then(({ body }) => body[trip.id]);
      })
    )
  );

const fetchCatch = (tripId) =>
  cy.request(`${apiUrl()}/v1/trips/${tripId}`).then(({ body }) => body.catchs[0]);

/** Relit la capture jusqu'à ce que le serveur ait reçu la nouvelle position. */
const waitForMovedCatch = (tripId, attempts = 20) =>
  fetchCatch(tripId).then((aCatch) => {
    if (aCatch.latitude !== INITIAL_POSITION.latitude || attempts <= 1) {
      return aCatch;
    }
    cy.wait(500);
    return waitForMovedCatch(tripId, attempts - 1);
  });

describe("Positionner une prise en touchant la carte (#375)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.intercept("GET", "https://data.geopf.fr/wmts*", { statusCode: 204, body: "" });
    cy.intercept("GET", "**/v1/tiles/hydro/**", { statusCode: 204, body: "" });
    cy.viewport(390, 844);
    cy.loginAngler();
  });

  it("déplace le marqueur au clic et enregistre la nouvelle position", () => {
    createTripWithCatch().then((tripId) => {
      fetchCatch(tripId).then((aCatch) => {
        cy.visit(`/#/trips/${tripId}/catchs/${aCatch.id}`);
        cy.get(".location .maplibregl-canvas", { timeout: 15000 }).scrollIntoView().should("be.visible");
        cy.get(".location .maplibregl-marker").then(($marker) => {
          const before = $marker[0].getBoundingClientRect();
          cy.get(".location .maplibregl-canvas").click(40, 40);
          cy.get(".location .maplibregl-marker").should(($moved) => {
            const after = $moved[0].getBoundingClientRect();
            expect(Math.abs(after.left - before.left) + Math.abs(after.top - before.top)).to.be.greaterThan(20);
          });
        });
        cy.get(".footer").contains("Enregistrer").click();
        cy.location("hash").should("match", /^#\/trips\/[^/]+$/);
        // La capture modifiée est gardée dans la sortie locale : on enregistre la sortie.
        cy.get(".footer").contains("Enregistrer").click();
        waitForMovedCatch(tripId).then((saved) => {
          expect(saved.latitude).to.be.greaterThan(INITIAL_POSITION.latitude);
          expect(saved.longitude).to.be.lessThan(INITIAL_POSITION.longitude);
        });
      });
    });
  });
});
