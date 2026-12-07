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
/* eslint-disable no-undef */
/**
 * Carte de la sortie (#380) : en plein écran, le pêcheur place le point de départ
 * au toucher (choix « Départ ») et fait glisser le point de fin ; les deux sont
 * enregistrés avec la sortie.
 *
 * Une sortie avec des points de début et de fin est créée par l'API. Gardé
 * derrière `Cypress.env('liveBackend')`.
 */
const apiUrl = () => Cypress.env("apiUrl");

const BEGIN = { lat: 45.86, lng: 6.17 };
const END = { lat: 45.87, lng: 6.18 };

const createTrip = () =>
  cy.request(`${apiUrl()}/v1/referential/species`).then(({ body: species }) =>
    cy.request(`${apiUrl()}/v1/referential/techniques`).then(({ body: techniques }) =>
      // Le plan d'eau sous le point de départ : la liste nationale est trop lourde.
      cy.request(`${apiUrl()}/v1/waterEntities/nearby?lat=${BEGIN.lat}&lng=${BEGIN.lng}&pageSize=1`).then(({ body: nearby }) => {
        const yesterday = new Date(Date.now() - 24 * 3600 * 1000).toISOString().slice(0, 10);
        const trip = {
          id: "trip-positions-e2e",
          mode: "Afterwards",
          type: "Border",
          name: "Points de la sortie e2e",
          waterEntityId: nearby[0].waterEntityId,
          speciesIds: [species[0].id],
          otherSpecies: "",
          date: yesterday,
          startedAt: "08:00",
          finishedAt: "10:00",
          catchs: [],
          techniqueIds: [techniques[0].id],
          beginLatitude: BEGIN.lat,
          beginLongitude: BEGIN.lng,
          endLatitude: END.lat,
          endLongitude: END.lng,
          source: "web",
        };
        return cy.request("POST", `${apiUrl()}/v1/trips`, trip).then(({ body }) => body[trip.id]);
      })
    )
  );

/** Glisser au doigt : MapLibre suit les évènements tactiles reçus par le marqueur. */
const dragWithFinger = (selector, dx, dy) =>
  cy.get(selector).then(($marker) => {
    const win = $marker[0].ownerDocument.defaultView;
    const marker = $marker[0];
    const box = marker.getBoundingClientRect();
    const x = box.left + box.width / 2;
    const y = box.top + box.height / 2;
    const fire = (type, clientX, clientY) => {
      const touch = new win.Touch({ identifier: 1, target: marker, clientX, clientY });
      const touches = type === "touchend" ? [] : [touch];
      marker.dispatchEvent(new win.TouchEvent(type, {
        bubbles: true, cancelable: true, touches, targetTouches: touches, changedTouches: [touch],
      }));
    };
    fire("touchstart", x, y);
    for (let step = 1; step <= 8; step++) {
      fire("touchmove", x + (dx * step) / 8, y + (dy * step) / 8);
    }
    fire("touchend", x + dx, y + dy);
  });

const moved = (value, initial) => Math.abs(value - initial) > 1e-4;

describe("Carte de la sortie : déplacer les points de départ et de fin (#380)", () => {
  beforeEach(function () {
    if (!Cypress.env("liveBackend")) {
      this.skip();
    }
    cy.viewport(390, 844);
    cy.loginAngler();
  });

  it("place le départ au toucher et glisse la fin en plein écran, puis enregistre les deux points", () => {
    createTrip().then((tripId) => {
      cy.visit(`/#/trips/${tripId}`, {
        onBeforeLoad(win) {
          win.localStorage.setItem("carnet-onboarding-done", "true");
        },
      });
      cy.get(".trip-positions-map canvas", { timeout: 20000 }).should("exist");
      cy.get('.trip-positions-map-draggable-marker[title="Point de fin"]', { timeout: 20000 }).should("exist");

      cy.get(".trip-positions-map-fullscreen-toggle").click();
      cy.get(".trip-positions-map-frame.fullscreen").should("be.visible").then(($frame) => {
        const box = $frame[0].getBoundingClientRect();
        expect(box.top).to.eq(0);
        expect(box.height).to.be.closeTo(844, 1);
      });
      cy.wait(1000);

      cy.contains(".trip-positions-map-target button", "Départ").click().should("have.attr", "aria-checked", "true");
      cy.get(".fullscreen .trip-positions-map canvas").click(80, 120);
      dragWithFinger('.trip-positions-map-draggable-marker[title="Point de fin"]', 60, 80);

      cy.get(".trip-positions-map-fullscreen-toggle").click();
      cy.get(".trip-positions-map-frame.fullscreen").should("not.exist");

      cy.get(".footer").contains("Enregistrer").click();
      cy.location("hash").should("eq", "#/trips");

      const savedTrip = (attempt = 0) =>
        cy.request(`${apiUrl()}/v1/trips/${tripId}`).then(({ body }) => {
          const saved = moved(body.beginLatitude, BEGIN.lat) && moved(body.endLatitude, END.lat);
          if (!saved && attempt < 20) {
            cy.wait(1000);
            return savedTrip(attempt + 1);
          }
          return cy.wrap(body);
        });
      savedTrip().then((trip) => {
        expect(moved(trip.beginLatitude, BEGIN.lat) || moved(trip.beginLongitude, BEGIN.lng), "départ déplacé").to.be.true;
        expect(moved(trip.endLatitude, END.lat) || moved(trip.endLongitude, END.lng), "fin déplacée").to.be.true;
      });
    });
  });
});
