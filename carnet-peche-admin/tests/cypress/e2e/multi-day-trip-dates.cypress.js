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
 * Sorties de plusieurs jours (#237) dans les saisies manuelles opérateur, backend stubbé :
 * date de fin pré-remplie avec la date de début, envoyée au backend, fin avant début signalée.
 */
const ANNECY = { id: "11111111-1111-4111-8111-111111111111", name: "Annecy" };
const END_NOT_AFTER_START = "La fin doit être postérieure au début";
const CONTROL_AFTER_END = "L'heure du contrôle ne peut pas être postérieure à la fin prévue";
const SESSION = {
  id: "22222222-2222-4222-8222-222222222222", code: "ENQ-001", day: "2026-07-01", startTime: "08:00",
  endTime: null, waterEntityId: ANNECY.id, waterEntityName: ANNECY.name, operatorName: "J. Dupont",
  status: "ouverte", unsurveyedShoreAnglers: null, unsurveyedBoatAnglers: null, sortiesCount: 0, anglersCount: 0,
};

function fieldInput(label) {
  return cy.contains("label", new RegExp(`^${label}$`)).parents(".field").first().find("input");
}

function typeDate(label, isoDate) {
  fieldInput(label).clear().type(isoDate);
}

function typeTime(label, time) {
  fieldInput(label).clear().type(time.replace(":", ""));
}

describe("Saisie manuelle — sorties de plusieurs jours (#237)", () => {

  beforeEach(() => {
    cy.intercept("POST", "**/v1/admin/login", { statusCode: 204 });
    cy.intercept("GET", "**/v1/admin/check", {
      statusCode: 200,
      body: { email: Cypress.env("staffEmail"), isNationalAdmin: false, canCreateAdmins: false, isOperator: true, departmentCodes: ["74"] },
    });
    cy.intercept("GET", "**/v1/referential/departments", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/referential/techniques*", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/referential/species*", { statusCode: 200, body: [] });
    cy.intercept("GET", "**/v1/referential/waterEntities/names/search*", [ANNECY]).as("search");
    cy.intercept("GET", "**/v1/admin/favorite-water-entities", { statusCode: 200, body: [] });
    cy.intercept("POST", "**/v1/admin/manual-entries/carnet-volontaire", {
      statusCode: 201,
      body: { tripId: "55555555-5555-4555-8555-555555555555", captures: 0, errors: [] },
    }).as("submitCarnet");
    cy.intercept("GET", "**/v1/admin/manual-entries/survey/sessions", { statusCode: 200, body: [SESSION] });
    cy.intercept("GET", `**/v1/admin/manual-entries/survey/sessions/${SESSION.id}`, { statusCode: 200, body: SESSION });
    cy.intercept("POST", `**/v1/admin/manual-entries/survey/sessions/${SESSION.id}/sorties`, {
      statusCode: 201,
      body: { tripIds: ["33333333-3333-4333-8333-333333333333"], captures: 0, errors: [] },
    }).as("submitSortie");
    cy.loginStaff();
  });

  describe("carnet volontaire", () => {
    beforeEach(() => cy.visit("/operator/manual-entry/carnet-volontaire"));

    it("pré-remplit la date de fin avec la date de début et envoie une sortie de trois jours", () => {
      typeDate("Date de début", "2026-07-01");
      fieldInput("Date de fin").should("have.value", "2026-07-01");

      typeDate("Date de fin", "2026-07-03");
      typeTime("Heure de début", "18:00");
      typeTime("Heure de fin", "10:00");
      cy.contains(END_NOT_AFTER_START).should("not.exist");

      cy.contains("button", "Enregistrer la sortie").click();
      cy.wait("@submitCarnet").its("request.body").should((body) => {
        expect(body.day).to.eq("2026-07-01");
        expect(body.endDay).to.eq("2026-07-03");
        expect(body.startTime).to.eq("18:00");
        expect(body.endTime).to.eq("10:00");
      });
    });

    it("signale une fin antérieure au début le même jour", () => {
      typeDate("Date de début", "2026-07-01");
      typeTime("Heure de début", "18:00");
      typeTime("Heure de fin", "10:00");
      cy.contains(END_NOT_AFTER_START).should("be.visible");
    });
  });

  describe("enquête terrain", () => {
    beforeEach(() => {
      cy.visit("/operator/manual-entry/survey");
      cy.contains("button", "Reprendre").click();
    });

    it("pré-remplit la date de fin prévue avec la date de la session, la fait suivre et l'envoie", () => {
      fieldInput("Date de fin prévue").should("have.value", SESSION.day);
      typeDate("Date", "2026-07-02");
      fieldInput("Date de fin prévue").should("have.value", "2026-07-02");

      typeDate("Date", SESSION.day);
      typeDate("Date de fin prévue", "2026-07-03");
      typeTime("Heure du contrôle", "11:00");
      typeTime("Heure de début", "06:00");
      typeTime("Heure de fin prévue", "10:00");
      cy.contains(END_NOT_AFTER_START).should("not.exist");
      cy.contains(CONTROL_AFTER_END).should("not.exist");
      // Espèce recherchée sans valeur par défaut (#415) : à choisir avant l'envoi.
      cy.get('input[placeholder="Rechercher une espèce…"]').first().click();
      cy.contains(".dropdown-item", "Toutes espèces").click();

      cy.contains("button", "Enregistrer la sortie").click();
      cy.wait("@submitSortie").its("request.body").should((body) => {
        expect(body.day).to.eq(SESSION.day);
        expect(body.endDay).to.eq("2026-07-03");
        expect(body.startTime).to.eq("06:00");
        expect(body.endTime).to.eq("10:00");
      });
    });

    it("signale un contrôle postérieur à la fin prévue le même jour", () => {
      typeTime("Heure du contrôle", "11:00");
      typeTime("Heure de début", "06:00");
      typeTime("Heure de fin prévue", "10:00");
      cy.contains(CONTROL_AFTER_END).should("be.visible");
    });
  });
});
