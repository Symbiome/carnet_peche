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
 * Export PDF des sorties d'un lieu (#416) : filtrer sur un lieu de pêche, tout
 * sélectionner (y compris les sorties des pages pas encore affichées), exporter.
 * Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");
const TRIPS_ON_SPOT = 12;

const tripOn = (id, waterEntityId, speciesId, techniqueId, daysAgo) => ({
  id,
  mode: "Afterwards",
  type: "Border",
  name: `Filtre lieu e2e ${id}`,
  waterEntityId,
  speciesIds: [speciesId],
  otherSpecies: "",
  date: new Date(Date.now() - daysAgo * 24 * 3600 * 1000).toISOString().slice(0, 10),
  startedAt: "08:00",
  finishedAt: "10:00",
  catchs: [],
  techniqueIds: [techniqueId],
  source: "web",
});

/** Crée 12 sorties sur un lieu et une sur un autre ; rend les deux lieux. */
const seedTrips = () =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: techniques }) =>
      cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => {
        const [spot, otherSpot] = [waterEntities[1], waterEntities[2]];
        const speciesId = species[0].id;
        const techniqueId = techniques.find((t) => !t.archived).id;
        for (let i = 0; i < TRIPS_ON_SPOT; i++) {
          cy.request("POST", `${apiUrl()}/v1/trips`, tripOn(`filter-spot-${i}`, spot.id, speciesId, techniqueId, 2 + i));
        }
        cy.request("POST", `${apiUrl()}/v1/trips`, tripOn("filter-other-spot", otherSpot.id, speciesId, techniqueId, 1));
        return cy.wrap({ spot, otherSpot });
      })
    )
  );

describe("Filtrer « Mes sorties » par lieu puis tout sélectionner (#416)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.viewport(390, 844);
    cy.loginAngler();
  });

  it("exporte toutes les sorties d'un lieu en trois actions", () => {
    seedTrips().then(({ spot, otherSpot }) => {
      cy.request(`${apiUrl()}/v1/trips?pageNumber=0&pageSize=-1&desc=true&waterEntityId=${spot.id}`)
        .its("body.count").then((tripsOnSpot) => {
          expect(tripsOnSpot).to.be.at.least(TRIPS_ON_SPOT);
          cy.visit("/#/trips");

          cy.get('select[name="trips_spot_filter"]', { timeout: 15000 }).select(spot.id);
          cy.contains(".name", "Filtre lieu e2e filter-spot-0").should("be.visible");
          cy.contains(".name", "Filtre lieu e2e filter-other-spot").should("not.exist");
          cy.contains(".my-trips-item", "Filtre lieu e2e filter-spot-0").should("contain", spot.name);

          cy.contains("button", "Tout sélectionner").click();
          cy.contains("button", "Tout désélectionner").should("be.visible");
          cy.get(".my-trips-item input[type=checkbox]:checked").should("have.length", tripsOnSpot);

          cy.get('[title="Exporter les sorties sélectionnées en PDF"]').click();
          cy.contains(".trip-pdf-export-name", `${tripsOnSpot} sorties sélectionnées`).should("be.visible");
          expect(otherSpot.id).not.to.eq(spot.id);
        });
    });
  });

  it("tout désélectionner décoche les sorties", () => {
    cy.visit("/#/trips");
    cy.contains("button", "Tout sélectionner", { timeout: 15000 }).click();
    cy.get(".my-trips-item input[type=checkbox]:checked").should("have.length.greaterThan", 0);
    cy.contains("button", "Tout désélectionner").click();
    cy.get(".my-trips-item input[type=checkbox]:checked").should("have.length", 0);
    cy.get('[title="Exporter les sorties sélectionnées en PDF"]').should("not.exist");
  });
});
