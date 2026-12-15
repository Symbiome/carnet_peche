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
 * Saisie groupée d'une capture (#377) : un lot de plusieurs poissons porte la taille
 * du plus petit et du plus grand, sans taille exacte. « 12 gardons de 18 à 28 cm »
 * s'enregistre en une seule saisie.
 *
 * Le gardon n'a pas de maillage dans la fixture : la fourchette est donc saisie
 * librement, et non choisie parmi des classes de taille (#196).
 *
 * Une sortie est créée par l'API pour chaque test. Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");

const createTrip = () =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: techniques }) =>
      cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => {
        const yesterday = new Date(Date.now() - 24 * 3600 * 1000).toISOString().slice(0, 10);
        const trip = {
          id: "catch-lot-size-range-e2e",
          mode: "Afterwards",
          type: "Border",
          name: "Lot de captures e2e",
          waterEntityId: waterEntities[0].id,
          speciesIds: [species.find((s) => s.name == "Gardon").id],
          otherSpecies: "",
          date: yesterday,
          startedAt: "08:00",
          finishedAt: "10:00",
          catchs: [],
          techniqueIds: [techniques[0].id],
          source: "web",
        };
        return cy.request("POST", `${apiUrl()}/v1/trips`, trip).then(({ body }) => body[trip.id]);
      })
    )
  );

/** Relit la sortie jusqu'à ce que le serveur ait reçu sa capture. */
const waitForSavedCatch = (tripId, attempts = 20) =>
  cy.request(`${apiUrl()}/v1/trips/${tripId}`).then(({ body }) => {
    if (body.catchs.length || attempts <= 1) {
      return body.catchs[0];
    }
    cy.wait(500);
    return waitForSavedCatch(tripId, attempts - 1);
  });

const fillBatch = ({ quantity, min, max }) => {
  cy.get("#field-species").type("gard");
  cy.contains('[role="option"]', "Gardon").click();
  cy.get("#field-quantity").clear().type(String(quantity));
  cy.contains(".form-toggle", "Indiquer la taille du plus petit et du plus grand poisson").find("img").click();
  cy.get("#field-size").should("not.exist");
  cy.get("#field-lotMinSize").clear().type(String(min));
  cy.get("#field-lotMaxSize").clear().type(String(max));
  cy.get("#field-keep-false").check({ force: true });
  cy.get("#field-technique option").eq(1).then(($option) => cy.get("#field-technique").select($option.val()));
};

const validate = () => cy.get(".footer").contains("Valider").click();

describe("Saisie groupée d'une capture (#377)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.viewport(390, 844);
    cy.loginAngler();
    createTrip().then((tripId) => {
      cy.wrap(tripId).as("tripId");
      cy.visit(`/#/trips/${tripId}/catchs/NEW`);
    });
    cy.get("#field-species", { timeout: 15000 });
  });

  it("enregistre 12 gardons de 18 à 28 cm en une seule saisie", function () {
    fillBatch({ quantity: 12, min: 18, max: 28 });
    validate();
    cy.location("hash").should("match", /^#\/trips\/[^/]+$/);
    cy.get(".preview-wrapper").should("have.length", 1)
      .and("contain.text", "18–28 cm")
      .and("contain.text", "× 12");
    // La capture est gardée dans la sortie locale : on enregistre la sortie.
    cy.get(".footer").contains("Enregistrer").click();
    waitForSavedCatch(this.tripId).then((saved) => {
      expect(saved.quantity).to.eq(12);
      expect(saved.lotMinSize).to.eq(18);
      expect(saved.lotMaxSize).to.eq(28);
      expect(saved.size ?? null).to.eq(null);
    });
  });

  it("refuse une fourchette dont le plus grand est plus petit que le plus petit", () => {
    fillBatch({ quantity: 12, min: 28, max: 18 });
    validate();
    cy.contains(".form-input .field-error",
      "La taille du plus grand doit être supérieure ou égale à celle du plus petit");
    cy.location("hash").should("match", /\/catchs\/NEW$/);
  });
});
