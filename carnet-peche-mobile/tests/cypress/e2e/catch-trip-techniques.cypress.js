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
 * Techniques de la sortie à la saisie d'une capture (#411) : les techniques déclarées
 * pour la sortie sont proposées en tête de liste, et présélectionnées quand la sortie
 * n'en déclare qu'une. Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");

const createTrip = (id, pickTechniques) =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: allTechniques }) =>
      cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => {
        const techniques = allTechniques.filter((t) => !t.archived);
        const techniqueIds = pickTechniques(techniques).map((t) => t.id);
        const yesterday = new Date(Date.now() - 24 * 3600 * 1000).toISOString().slice(0, 10);
        const trip = {
          id,
          mode: "Afterwards",
          type: "Border",
          name: "Techniques de la sortie e2e",
          waterEntityId: waterEntities[0].id,
          speciesIds: [species.find((s) => s.name == "Brochet").id],
          otherSpecies: "",
          date: yesterday,
          startedAt: "08:00",
          finishedAt: "10:00",
          catchs: [],
          techniqueIds,
          source: "web",
        };
        return cy.request("POST", `${apiUrl()}/v1/trips`, trip)
          .then(({ body }) => ({ tripId: body[trip.id], techniqueIds }));
      })
    )
  );

/** Identifiants des options de technique, hors option vide de sélection. */
const techniqueOptionIds = () =>
  cy.get("#field-technique option").then(($options) =>
    [...$options].map((o) => o.value).filter((v) => v));

describe("Techniques de la sortie à la saisie d'une capture (#411)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.viewport(390, 844);
    cy.loginAngler();
  });

  it("présélectionne la seule technique déclarée pour la sortie", () => {
    createTrip("trip-techniques-e2e-one", (techniques) => [techniques[techniques.length - 1]])
      .then(({ tripId, techniqueIds }) => {
        cy.visit(`/#/trips/${tripId}/catchs/NEW`);
        cy.get("#field-technique", { timeout: 15000 }).should("have.value", techniqueIds[0]);
        techniqueOptionIds().then((ids) => expect(ids[0]).to.eq(techniqueIds[0]));
      });
  });

  it("propose en tête de liste les techniques déclarées pour la sortie", () => {
    createTrip("trip-techniques-e2e-two", (techniques) => techniques.slice(-2))
      .then(({ tripId, techniqueIds }) => {
        cy.visit(`/#/trips/${tripId}/catchs/NEW`);
        cy.get("#field-technique option", { timeout: 15000 }).should("have.length.greaterThan", 2);
        cy.get("#field-technique").should("have.value", "");
        techniqueOptionIds().then((ids) => {
          expect(ids.slice(0, 2)).to.have.members(techniqueIds);
        });
      });
  });
});
