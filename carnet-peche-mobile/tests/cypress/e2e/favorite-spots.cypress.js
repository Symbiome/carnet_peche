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
 * Lieux de pêche favoris (#409) : un favori enregistré depuis l'app est gardé par le
 * serveur, et le pêcheur le retrouve après s'être déconnecté puis reconnecté.
 *
 * Le favori est enregistré par le service de l'app (le même module que l'écran
 * Profil), puis relu par l'API après une nouvelle connexion.
 * Gardé derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");
const FAVORITES_URL = () => `${apiUrl()}/v1/referential/waterEntities/favorites`;

const freshLogin = () => {
  cy.clearAllCookies();
  cy.request("POST", `${apiUrl()}/v1/security/login`, {
    email: Cypress.env("anglerEmail"),
    password: Cypress.env("anglerPassword"),
  });
};

describe("Lieux de pêche favoris (#409)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.loginAngler();
    cy.visit("/#/profile");
    // Laisse Vite finir l'optimisation des dépendances au premier chargement.
    cy.wait(6000);
  });

  afterEach(() => {
    freshLogin();
    cy.request("PUT", `${apiUrl()}/v1/security/favorite-waterEntities`, []);
  });

  it("garde un lieu favori après déconnexion et reconnexion", () => {
    cy.request(`${apiUrl()}/v1/referential/waterEntities/summary`).then(({ body: waterEntities }) => {
      const favorite = waterEntities[0];
      cy.window()
        .then((win) => win.eval("import('/src/services/ProfileService.ts')"))
        .then((module) => module.default.updateFavoriteLakes([favorite]));

      freshLogin();
      cy.request(FAVORITES_URL()).its("body").then((favorites) => {
        expect(favorites.map((f) => f.id)).to.include(favorite.id);
      });
    });
  });
});
