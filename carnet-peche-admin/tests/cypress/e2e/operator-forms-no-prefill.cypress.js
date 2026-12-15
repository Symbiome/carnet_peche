/*-
 * #%L
 * Carnet de pêche :: Admin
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

/**
 * Saisies opérateur sans réponse pré-remplie (#415), backend stubbé : mode de pêche,
 * nombre de lignes et espèce recherchée sont vides à l'ouverture, pour que l'opérateur
 * pose la question au pêcheur. L'enquête refuse l'envoi sans espèce recherchée.
 */
const SESSION = {
  id: "22222222-2222-4222-8222-222222222222", code: "ENQ-001", day: "2026-07-01", startTime: "08:00",
  endTime: null, waterEntityId: "11111111-1111-4111-8111-111111111111", waterEntityName: "Annecy",
  operatorName: "J. Dupont", status: "ouverte", unsurveyedShoreAnglers: null, unsurveyedBoatAnglers: null,
  sortiesCount: 0, anglersCount: 0,
};

/** Champ (input ou select) du premier b-field portant ce libellé. */
function field(label, selector) {
  return cy.contains("label", new RegExp(`^${label}$`)).parents(".field").first().find(selector);
}

describe("Saisies opérateur sans réponse pré-remplie (#415)", () => {

  beforeEach(() => {
    cy.intercept("POST", "**/v1/admin/login", { statusCode: 204 });
    cy.intercept("GET", "**/v1/admin/check", {
      statusCode: 200,
      body: { email: Cypress.env("staffEmail"), isNationalAdmin: false, canCreateAdmins: false, isOperator: true, departmentCodes: ["74"] },
    });
    cy.intercept("GET", "**/v1/referential/departments", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/referential/techniques*", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/referential/species*", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/admin/favorite-water-entities", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/admin/manual-entries/survey/sessions", { statusCode: 200, body: [SESSION] });
    cy.intercept("GET", `**/v1/admin/manual-entries/survey/sessions/${SESSION.id}`, { statusCode: 200, body: SESSION });
    cy.intercept("POST", `**/v1/admin/manual-entries/survey/sessions/${SESSION.id}/sorties`, {
      statusCode: 201,
      body: { tripIds: ["33333333-3333-4333-8333-333333333333"], captures: 0, errors: [] },
    }).as("submitSortie");
    cy.loginStaff();
  });

  it("laisse vides le mode de pêche et le nombre de lignes du carnet volontaire", () => {
    cy.visit("/operator/manual-entry/carnet-volontaire");
    field("Mode de pêche", "select").should("have.value", null);
    field("Nombre de lignes", "input").should("have.value", "");
  });

  it("laisse vides les réponses du pêcheur enquêté et exige l'espèce recherchée", () => {
    cy.visit("/operator/manual-entry/survey");
    cy.contains("button", "Reprendre").click();
    field("Mode de pêche", "select").should("have.value", null);
    field("Nombre de lignes", "input").should("have.value", "");
    cy.get('input[placeholder="Rechercher une espèce…"]').first().should("have.value", "");

    field("Heure du contrôle", "input").clear().type("0900");
    field("Heure de début", "input").clear().type("0800");
    field("Heure de fin prévue", "input").clear().type("1100");
    cy.contains("button", "Enregistrer la sortie").click();
    cy.contains(".notification", "espèce recherchée obligatoire");
    cy.get("@submitSortie.all").should("have.length", 0);
  });
});
