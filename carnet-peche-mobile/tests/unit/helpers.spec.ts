/*-
 * #%L
 * Carnet de pêche :: Mobile
 * %%
 * Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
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
import Helpers from "@/services/Helpers";
import DialogService, { DialogParams } from "@/services/DialogService";

// Fonctions pures de formatage de dates et de durées : ce sont elles qui
// produisent tous les libellés de durée de sortie et d'heure de prise.
describe("Helpers — durées", () => {
  it("formate une durée en jours / heures / minutes", () => {
    const duration = moment.duration({ hours: 1, minutes: 30 });
    expect(Helpers.formatDuration(duration)).toBe("1h 30min ");
  });

  it("ajoute les secondes seulement si on le demande", () => {
    const duration = moment.duration({ minutes: 2, seconds: 5 });
    expect(Helpers.formatDuration(duration)).toBe("2min ");
    expect(Helpers.formatDuration(duration, true)).toBe("2min 5s ");
  });

  it("retombe sur un libellé nul plutôt que sur une chaîne vide", () => {
    const zero = moment.duration(0);
    expect(Helpers.formatDuration(zero)).toBe("0min");
    expect(Helpers.formatDuration(zero, true)).toBe("0s");
  });

  it("calcule une durée en secondes entre deux heures", () => {
    expect(Helpers.computeDurationInSeconds("10:00:00", "10:01:30")).toBe(90);
  });

  it("tronque à la minute inférieure au-delà d'une minute", () => {
    expect(Helpers.formatSecondsDurationTruncate(45)).toBe("45s");
    expect(Helpers.formatSecondsDurationTruncate(3725)).toBe("1h 2min ");
  });

  it("tronque une heure à la minute", () => {
    expect(Helpers.truncateTimeToMinutes("10:15:42")).toBe("10:15");
  });

  it("laisse passer une heure vide sans planter", () => {
    expect(Helpers.truncateTimeToMinutes("")).toBe("");
  });
});

describe("Helpers — dates", () => {
  it("formate une date au format ISO court", () => {
    expect(Helpers.formatToDate(new Date(2026, 0, 5))).toBe("2026-01-05");
    expect(Helpers.formatToDate(new Date(2026, 10, 25))).toBe("2026-11-25");
  });

  it("formate une heure avec un zéro de tête", () => {
    expect(Helpers.formatToHour(new Date(2026, 0, 5, 9, 5))).toBe("09h05");
    expect(Helpers.formatToHour(new Date(2026, 0, 5, 18, 42))).toBe("18h42");
  });

  it("relit un LocalDate du backend (mois en base 1)", () => {
    const date = Helpers.parseLocalDate([2026, 1, 5]);
    expect(Helpers.formatToDate(date)).toBe("2026-01-05");
  });

  it("relit un LocalDateTime du backend avec ou sans secondes", () => {
    expect(Helpers.formatToHour(Helpers.parseLocalDateTime([2026, 1, 5, 7, 30]))).toBe("07h30");
    expect(Helpers.formatToHour(Helpers.parseLocalDateTime([2026, 1, 5, 7, 30, 42]))).toBe("07h30");
  });

  it("formate une date du backend en JJ/MM/AAAA sans décalage de mois (#306)", () => {
    expect(Helpers.formatBackendDate([2026, 10, 14, 9, 30])).toBe("14/10/2026");
    expect(Helpers.formatBackendDate([2026, 10, 14, 23, 59, 59, 123000000])).toBe("14/10/2026");
    expect(Helpers.formatBackendDate([2026, 1, 31])).toBe("31/01/2026");
    expect(Helpers.formatBackendDate("2026-10-14T09:30:00")).toBe("14/10/2026");
    expect(Helpers.formatBackendDate(undefined)).toBe("");
  });

  it("ordonne des dates du backend reçues en tableaux", () => {
    const older = Helpers.backendDateToDate([2026, 9, 30, 18, 0]);
    const newer = Helpers.backendDateToDate([2026, 10, 1, 8, 0, 5]);
    expect(newer.getTime()).toBeGreaterThan(older.getTime());
  });

  it("compose une date et une heure saisies séparément", () => {
    const result = Helpers.parseDateTime(new Date(2026, 0, 5), "07:30");
    expect(Helpers.formatToDate(result)).toBe("2026-01-05");
    expect(Helpers.formatToHour(result)).toBe("07h30");
  });

  it("produit la valeur attendue par un <input type=date>", () => {
    expect(Helpers.toDateInputString([2026, 1, 5])).toBe("2026-01-05");
    expect(Helpers.toDateInputString([2026, 11, 25])).toBe("2026-11-25");
  });

  it("formate les dates longues en français", () => {
    expect(Helpers.formatToDateWithoutYear(new Date(2026, 0, 5))).toBe("5 janvier");
    expect(Helpers.formatToLongDate(new Date(2026, 0, 5))).toBe("lundi 5 janvier 2026");
  });
});

// Masque de saisie HH:mm utilisé par FormInput pour les champs "time" :
// le rendu natif du navigateur (24h ou AM/PM) dépend de la locale de
// l'appareil et non de la langue de l'app, on ne peut donc pas s'y fier.
describe("Helpers — masque de saisie horaire 24h", () => {
  it("insère le séparateur après les deux premiers chiffres", () => {
    expect(Helpers.maskTimeInput("1")).toBe("1");
    expect(Helpers.maskTimeInput("13")).toBe("13");
    expect(Helpers.maskTimeInput("130")).toBe("13:0");
    expect(Helpers.maskTimeInput("1300")).toBe("13:00");
  });

  it("ignore tout caractère non numérique (AM/PM, lettres, séparateurs déjà présents)", () => {
    expect(Helpers.maskTimeInput("13:00")).toBe("13:00");
    expect(Helpers.maskTimeInput("1a3b0c0")).toBe("13:00");
    expect(Helpers.maskTimeInput("01:00 PM")).toBe("01:00");
  });

  it("tronque au-delà de 4 chiffres (HH:mm)", () => {
    expect(Helpers.maskTimeInput("235959")).toBe("23:59");
  });

  it("respecte un séparateur tapé après un seul chiffre (#309)", () => {
    expect(Helpers.maskTimeInput("9:")).toBe("09:");
    expect(Helpers.maskTimeInput("9h")).toBe("09:");
    expect(Helpers.maskTimeInput("9 1")).toBe("09:1");
    expect(Helpers.maskTimeInput("9.18")).toBe("09:18");
    expect(Helpers.maskTimeInput("13h")).toBe("13:");
  });

  it("prend un premier chiffre de 3 à 9 pour l'heure (#309)", () => {
    expect(Helpers.maskTimeInput("9")).toBe("9");
    expect(Helpers.maskTimeInput("91")).toBe("09:1");
    expect(Helpers.maskTimeInput("918")).toBe("09:18");
    expect(Helpers.maskTimeInput("2")).toBe("2");
    expect(Helpers.maskTimeInput("25")).toBe("25");
  });

  it("n'ajoute pas de chiffre en effaçant (#309)", () => {
    expect(Helpers.maskTimeInput("09:1")).toBe("09:1");
    expect(Helpers.maskTimeInput("09:")).toBe("09:");
    expect(Helpers.maskTimeInput("09")).toBe("09");
  });

  it.each([
    ["9:18", "09:18"],
    ["9h18", "09:18"],
    ["9H18", "09:18"],
    ["9.18", "09:18"],
    ["9 18", "09:18"],
    ["918", "09:18"],
    ["0918", "09:18"],
    ["09:18", "09:18"],
    ["9", "09:00"],
    ["9h", "09:00"],
    ["18h5", "18:05"],
    ["13", "13:00"],
  ])("normalise « %s » en « %s » en quittant le champ (#309)", (typed, expected) => {
    expect(Helpers.normalizeTimeInput(typed)).toBe(expected);
    expect(Helpers.isValidTimeString(Helpers.normalizeTimeInput(typed))).toBe(true);
  });

  it.each(["25:00", "9:75"])("laisse « %s » invalide en quittant le champ (#309)", (typed) => {
    expect(Helpers.isValidTimeString(Helpers.normalizeTimeInput(typed))).toBe(false);
  });

  it("ne produit plus « 91:8 » pour « 9:18 » (#309)", () => {
    const typedKeyByKey = ["9", "9:", "09:1", "09:18"];
    const masked = ["9", ":", "1", "8"].reduce((value, key) => Helpers.maskTimeInput(value + key), "");
    expect(masked).toBe("09:18");
    typedKeyByKey.forEach((value) => expect(Helpers.maskTimeInput(value)).not.toContain("91"));
  });

  it("valide uniquement les heures au format 24h complet", () => {
    expect(Helpers.isValidTimeString("00:00")).toBe(true);
    expect(Helpers.isValidTimeString("23:59")).toBe(true);
    expect(Helpers.isValidTimeString("13:45")).toBe(true);
    expect(Helpers.isValidTimeString("24:00")).toBe(false);
    expect(Helpers.isValidTimeString("13:60")).toBe(false);
    expect(Helpers.isValidTimeString("13:0")).toBe(false);
    expect(Helpers.isValidTimeString("1:00 PM")).toBe(false);
    expect(Helpers.isValidTimeString("")).toBe(false);
  });
});

// Alerte de déclaration obligatoire (#91), déclenchée après l'enregistrement
// d'une capture d'une espèce soumise à déclaration.
describe("Helpers — alerte de déclaration obligatoire", () => {
  it("propose d'ouvrir le lien officiel quand il est renseigné", async () => {
    const openSpy = vi.spyOn(window, "open").mockImplementation(() => null);

    const promise = Helpers.declareCatchAlert("https://federation.example/declarer");
    const shown = DialogService.state.params!;
    expect(shown.buttons).toHaveLength(2);

    const declareButton = shown.buttons.find((b) => b.title === "Déclarer")!;
    declareButton.handler();
    await promise;

    expect(openSpy).toHaveBeenCalledWith("https://federation.example/declarer", "_blank");
    openSpy.mockRestore();
  });

  it("affiche un message générique et un seul bouton sans lien officiel", async () => {
    const promise = Helpers.declareCatchAlert(undefined);
    const shown = DialogService.state.params!;

    expect(shown.buttons).toHaveLength(1);
    expect(shown.text).toContain("Contactez votre fédération");

    shown.buttons[0].handler();
    await promise;
  });
});

// Classement des recherches textuelles (#197) : égalité exacte, préfixe, mot
// entier, puis inclusion ; casse, accents, tirets et article ignorés.
describe("Helpers — classement des recherches", () => {
  it("met la correspondance exacte en tête", () => {
    const names = ["Chazelles-sur-Lyon", "Lyons-la-Forêt", "Lyon", "Cognat-Lyonne"];
    const ranked = Helpers.rankBySearch(names, "lyon", (n) => [n]);
    expect(ranked).toEqual(["Lyon", "Lyons-la-Forêt", "Chazelles-sur-Lyon", "Cognat-Lyonne"]);
  });

  it("ignore casse, accents, tirets et article initial", () => {
    expect(Helpers.searchRank("Chalon-sur-Saône", "chalon sur saone")).toBe(0);
    expect(Helpers.searchRank("le Rhône", "rhone")).toBe(0);
    expect(Helpers.searchRank("l'Arve", "Arve")).toBe(0);
  });

  it("écarte les libellés sans correspondance", () => {
    expect(Helpers.searchRank("Brochet", "truite")).toBeNull();
  });

  it("classe selon le meilleur des libellés d'un élément", () => {
    const species = [
      { name: "Truite arc-en-ciel", scientificName: "Oncorhynchus mykiss" },
      { name: "Truite fario", scientificName: "Salmo trutta" },
      { name: "Saumon", scientificName: "Salmo salar" },
    ];
    const ranked = Helpers.rankBySearch(species, "salmo", (s) => [s.name, s.scientificName]);
    expect(ranked.map((s) => s.name)).toEqual(["Truite fario", "Saumon"]);
  });
});

// Classes de taille d'un lot (#196) découpées selon le maillage de l'administrateur.
describe("Helpers — classes de taille", () => {
  it("découpe de 0 à la taille maximale par pas de maillage", () => {
    expect(Helpers.sizeClasses(10, 30)).toEqual([
      { min: 0, max: 10 },
      { min: 10, max: 20 },
      { min: 20, max: 30 },
    ]);
  });

  it("tronque la dernière classe à la taille maximale", () => {
    expect(Helpers.sizeClasses(10, 25).pop()).toEqual({ min: 20, max: 25 });
  });

  it("ne propose aucune classe sans maillage", () => {
    expect(Helpers.sizeClasses(0, 60)).toEqual([]);
  });
});

// #229 : une taille au-delà de la taille max admin demande confirmation au
// lieu de bloquer l'enregistrement.
describe("Helpers — cohérence du poids avec la taille (#308)", () => {
  it("encadre le poids à partir de 25 cm", () => {
    expect(Helpers.isWeightConsistentWithSize(30, 200)).toBe(true);
    expect(Helpers.isWeightConsistentWithSize(30, 5000)).toBe(false);
    expect(Helpers.isWeightConsistentWithSize(30, 50)).toBe(false);
  });

  it("plafonne à 300 g en dessous de 25 cm", () => {
    expect(Helpers.isWeightConsistentWithSize(20, 300)).toBe(true);
    expect(Helpers.isWeightConsistentWithSize(20, 301)).toBe(false);
  });
});

describe("Helpers — confirmation de taille au-delà du maximum", () => {
  function clickOnShow(clickedButtonTitle?: string): DialogParams[] {
    const shown: DialogParams[] = [];
    vi.spyOn(DialogService, "show").mockImplementation((params: DialogParams) => {
      shown.push(params);
      params.buttons.find((b) => b.title === clickedButtonTitle)!.handler();
    });
    return shown;
  }

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("n'affiche pas de confirmation quand la taille est inférieure ou égale au maximum", async () => {
    const shown = clickOnShow();
    await expect(Helpers.confirmSizeAboveMax(60, 60)).resolves.toBe(true);
    await expect(Helpers.confirmSizeAboveMax(40, 60)).resolves.toBe(true);
    expect(shown).toHaveLength(0);
  });

  it("n'affiche pas de confirmation sans taille maximale définie par l'administrateur", async () => {
    const shown = clickOnShow();
    await expect(Helpers.confirmSizeAboveMax(1200, Helpers.DEFAULT_MAX_SIZE)).resolves.toBe(true);
    expect(shown).toHaveLength(0);
  });

  it("enregistre la prise après « Confirmer »", async () => {
    const shown = clickOnShow("Confirmer");
    await expect(Helpers.confirmSizeAboveMax(95, 80)).resolves.toBe(true);
    expect(shown).toHaveLength(1);
    expect(shown[0].title).toBe("Êtes-vous sûr de la taille de la prise ?");
    expect(shown[0].text).toContain("95 cm");
  });

  it("revient au formulaire après « Corriger »", async () => {
    const shown = clickOnShow("Corriger");
    await expect(Helpers.confirmSizeAboveMax(95, 80)).resolves.toBe(false);
    });
});
// #230 : homonymes suffixés du département (et de la commune s'ils partagent
// le même département) dans les listes de recherche de milieux.
describe("Helpers — libellés des milieux homonymes", () => {
  it("suffixe le département des homonymes de départements différents", () => {
    const labels = Helpers.waterEntityLabels([
      { id: "a", name: "La Bourbre", department: "38" },
      { id: "b", name: "la bourbre", department: "01" },
    ]);
    expect(labels.get("a")).toBe("La Bourbre (38)");
    expect(labels.get("b")).toBe("la bourbre (01)");
  });

  it("ajoute la commune aux homonymes d'un même département", () => {
    const labels = Helpers.waterEntityLabels([
      { id: "a", name: "Étang Neuf", department: "01", commune: "Bourg-en-Bresse" },
      { id: "b", name: "Etang Neuf", department: "01", commune: "Pont-d'Ain" },
      { id: "c", name: "Etang Neuf", department: "01" },
    ]);
    expect(labels.get("a")).toBe("Étang Neuf (01 – Bourg-en-Bresse)");
    expect(labels.get("b")).toBe("Etang Neuf (01 – Pont-d'Ain)");
    expect(labels.get("c")).toBe("Etang Neuf (01)");
  });

  it("laisse le nom seul sans homonyme ou sans département connu", () => {
    const labels = Helpers.waterEntityLabels([
      { id: "a", name: "Lac d'Annecy", department: "74" },
      { id: "b", name: "Le Doulon" },
      { id: "c", name: "Le Doulon", department: "43" },
    ]);
    expect(labels.get("a")).toBe("Lac d'Annecy");
    expect(labels.get("b")).toBe("Le Doulon");
    expect(labels.get("c")).toBe("Le Doulon (43)");
  });

  it("ne compte pas comme homonyme un favori aussi présent dans les résultats", () => {
    const labels = Helpers.waterEntityLabels([
      { id: "a", name: "Lac Vert", department: "74" },
      { id: "a", name: "Lac Vert", department: "74" },
    ]);
    expect(labels.get("a")).toBe("Lac Vert");
  });
});

describe("Helpers.formatWaterEntityPlace (#371)", () => {
  it("affiche le code postal et la commune", () => {
    expect(Helpers.formatWaterEntityPlace({ kind: "FLOWING", codePostal: "01160", commune: "Varambon" }))
      .toBe("01160 Varambon");
  });

  it("affiche les départements d'un cours d'eau sans commune", () => {
    expect(Helpers.formatWaterEntityPlace({ kind: "FLOWING", departments: ["01", "39"] }))
      .toBe("Départements 01, 39");
    expect(Helpers.formatWaterEntityPlace({ kind: "FLOWING", departments: ["01"] }))
      .toBe("Département 01");
  });

  it("n'affiche rien pour un plan d'eau sans commune", () => {
    expect(Helpers.formatWaterEntityPlace({ kind: "STILL", departments: ["74"] })).toBe("");
    expect(Helpers.formatWaterEntityPlace(null)).toBe("");
  });
});
