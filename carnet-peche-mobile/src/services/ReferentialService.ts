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
import {WaterEntity as Lake, Weather, SpeciesWithAlias, Technique, ReleasedFishState, AttributionResponse, NearbyWaterEntity, TripSettings} from '@/pojos/BackendPojos';
import AbstractCarnetService from '@/services/AbstractCarnetService';
import Helpers from '@/services/Helpers';
import NetworkStatusService from '@/services/NetworkStatusService';
import OfflineAreasService from '@/services/OfflineAreasService';
import TripDates from '@/services/TripDates';

export class SpeciesWithAliasAndTechnique {
    constructor (
        public species:SpeciesWithAlias[],
        public techniques:Technique[]) {
    }
}

export class WeathersTripTypesSpeciesAndTechniques {
    constructor (
        public weathers:Weather[],
        public tripTypes:any[],
        public species:SpeciesWithAlias[],
        public techniques:Technique[]) {
    }
}

// Position du pêcheur (géolocalisation, pin posé sur la carte, début de sortie).
export interface AnglerPosition {
  lat: number;
  lng: number;
}

// Lieu d'une entité hydro affiché sous son nom (#15/#371).
export interface WaterEntityPlace {
  kind?: string;
  commune?: string;
  codePostal?: string;
  departments?: string[];
}

export default class ReferentialService extends AbstractCarnetService {
  constructor() {
    super();
  }

  // Listing léger (sans géométrie) : le référentiel complet sérialise la
  // géométrie de chaque entité, ~1,2 Go pour le réseau France entière — bien
  // au-delà du timeout de 5 s de backendGetWithCache, ce qui faisait échouer
  // ce chargement (et en cascade les formulaires de saisie qui en dépendent :
  // plan d'eau, type de pêche). Ce formulaire n'a besoin que de
  // nom/type/centroïde ; la géométrie fine reste servie par les tuiles MVT.
  static getLakes(): Promise<Lake[]> {
    return this.backendGetWithCache("/v1/referential/waterEntities/summary");
  }

  static getFavoriteLakes(): Promise<Lake[]> {
    return this.backendGetWithCache("/v1/referential/waterEntities/favorites");
  }

  // Mémoïsé sur la référence du tableau source (~181k entités, cf. #128) :
  // sans ça, chaque appelant (une carte de sortie par élément de liste, ex.
  // MyTripsItem) reconstruisait sa propre Map nationale rien que pour
  // résoudre un seul nom de lac par id.
  private static lakesIndexCache: { source: Lake[]; index: Map<string, Lake> } | null = null;

  static getLakesIndex(): Promise<Map<string, Lake>> {
    return ReferentialService.getLakes().then((lakes: Lake[]) => {
      const cache = ReferentialService.lakesIndexCache;
      if (cache && cache.source === lakes) {
        return cache.index;
      }
      const index = new Map<string, Lake>();
      lakes.forEach((lake: Lake) => index.set(lake.id, lake));
      ReferentialService.lakesIndexCache = { source: lakes, index };
      return index;
    });
  }

  // Recherche serveur des entités hydro (insensible casse/accents, tolérante aux
  // fautes) — remplace le filtrage en mémoire de la liste complète. Les résultats
  // sont normalisés en Lake (= WaterEntity) pour rester compatibles avec les
  // consommateurs existants ; seuls id/name/kind/latitude/longitude sont
  // renseignés (le centroïde sert au centrage carte).
  // La position du pêcheur, si connue, situe un cours d'eau dans la commune où
  // il pêche plutôt qu'à son centroïde (#371).
  static searchWaterEntities(q: string, anglerPosition?: AnglerPosition | null): Promise<Lake[]> {
    if (NetworkStatusService.isOffline()) {
      return ReferentialService.searchWaterEntitiesOffline(q);
    }
    return this.backendGet(`/v1/waterEntities/search?q=${encodeURIComponent(q)}`
      + ReferentialService.positionQuery(anglerPosition, "&"))
      .then((results: any[]) => (results || []).map((r) => ({
        id: r.waterEntityId,
        name: r.name,
        kind: r.kind,
        latitude: r.centroid ? r.centroid.lat : undefined,
        longitude: r.centroid ? r.centroid.lng : undefined,
        // Commune + code postal (#6/#15) — désambiguïsation dans l'autocomplete.
        commune: r.commune,
        codePostal: r.codePostal,
        // Département (#230) — suffixe des homonymes dans l'autocomplete.
        department: r.department,
        // Départements traversés (#371) — affichés pour un cours d'eau sans commune.
        departments: r.departments,
        exportAs: r.name,
        waterEntityCode: "",
        nature: "",
        altitudeMoyenne: 0,
        bdtopoCleabs: "",
        geom: "",
      } as unknown as Lake)))
      .catch((err) => {
        // Repli hors-ligne (#174) : filtrage local du référentiel léger déjà en
        // cache (getLakes(), backendGetWithCache -> stockage hors-ligne). Une
        // erreur de transport (réseau absent) est un objet {networkError:
        // true, ...} (cf. AbstractCarnetService.rejectOnTransportFailure) ;
        // une erreur HTTP numérique (ex. session expirée) est propagée telle
        // quelle, sans masquer le problème derrière un repli silencieux.
        if (err && err.networkError) {
          return ReferentialService.searchWaterEntitiesOffline(q);
        }
        throw err;
      });
  }

  // Hors-ligne, la source de vérité est le réseau hydro des packs
  // départementaux téléchargés (#54) ; le référentiel léger en cache n'est
  // qu'un dernier recours (rarement présent : il n'est jamais préchargé).
  private static async searchWaterEntitiesOffline(q: string): Promise<Lake[]> {
    if (!q.trim()) {
      return [];
    }
    const fromPacks = await OfflineAreasService.searchByName(q).catch(() => [] as Lake[]);
    if (fromPacks.length) {
      return fromPacks;
    }
    return ReferentialService.getLakes()
      .then((lakes) => Helpers.rankBySearch(lakes, q, (l) => [l.name]).slice(0, 50))
      .catch(() => []);
  }

  // Entités hydro autour d'un point, triées par distance (#5). Alimente le mode
  // liste « autour de moi » : géoloc/pin → tri par distance, filtre kind,
  // pagination. Le tri est fait côté serveur (PostGIS ST_DWithin + ORDER BY dist).
  static getNearby(
    lat: number,
    lng: number,
    radiusM = 2000,
    kind?: string,
    pageNumber = 0,
    pageSize = 20
  ): Promise<NearbyWaterEntity[]> {
    let url = `/v1/waterEntities/nearby?lat=${lat}&lng=${lng}`
      + `&radiusM=${radiusM}&pageNumber=${pageNumber}&pageSize=${pageSize}`;
    if (kind) {
      url += `&kind=${encodeURIComponent(kind)}`;
    }
    return this.backendGet(url).then((results: any[]) => results || []);
  }

  // Résout la commune + code postal d'une entité par son id (#15). Utilisé
  // quand l'entité est choisie hors recherche (tap carte, mode liste) : les
  // objets du référentiel complet ne portent pas la commune. Silencieux en cas
  // de 404 / hors-ligne (on n'affiche simplement pas la commune).
  static getWaterEntityCommune(
    id: string,
    anglerPosition?: AnglerPosition | null
  ): Promise<WaterEntityPlace | null> {
    return this.backendGet(`/v1/waterEntities/${encodeURIComponent(id)}`
      + ReferentialService.positionQuery(anglerPosition, "?"))
      .then((r: any) => (r ? {
        kind: r.kind,
        commune: r.commune,
        codePostal: r.codePostal,
        departments: r.departments,
      } : null))
      .catch(() => null);
  }

  private static positionQuery(anglerPosition: AnglerPosition | null | undefined, separator: string): string {
    if (!anglerPosition) {
      return "";
    }
    return `${separator}lat=${anglerPosition.lat}&lng=${anglerPosition.lng}`;
  }

  // Résout un plan d'eau par id sans charger le référentiel complet (#175) --
  // utilisé pour retrouver le libellé d'une sélection connue par avance (URL,
  // historique local) qui n'est ni un favori ni le résultat d'une recherche en
  // cours. Silencieux en cas de 404 / hors-ligne.
  static getWaterEntityById(id: string): Promise<Lake | null> {
    return this.backendGet(`/v1/waterEntities/${encodeURIComponent(id)}`)
      .then((r: any) => (r ? {
        id: r.waterEntityId,
        name: r.name,
        kind: r.kind,
        latitude: r.centroid ? r.centroid.lat : undefined,
        longitude: r.centroid ? r.centroid.lng : undefined,
        commune: r.commune,
        codePostal: r.codePostal,
        // Département (#230) — suffixe des homonymes dans l'autocomplete.
        department: r.department,
        exportAs: r.name,
        waterEntityCode: "",
        nature: "",
        altitudeMoyenne: 0,
        bdtopoCleabs: "",
        geom: "",
      } as unknown as Lake : null))
      .catch(() => null);
  }

  // Recherche serveur des communes (référentiel ADMIN EXPRESS, #6).
  static searchCommunes(q: string): Promise<any[]> {
    return this.backendGet(`/v1/communes/search?q=${encodeURIComponent(q)}`);
  }

  // Entités hydro d'une commune (ou dans un buffer de sa limite), triées par
  // distance au centroïde communal (#6). Alimente la recherche « par commune ».
  static getWaterEntitiesByCommune(
    insee: string,
    bufferM = 500
  ): Promise<NearbyWaterEntity[]> {
    return this.backendGet(
      `/v1/waterEntities/byCommune?insee=${encodeURIComponent(insee)}&bufferM=${bufferM}`
    ).then((results: any[]) => results || []);
  }

  // Proposition d'attribution hydro d'un point (#9) : entité la plus proche +
  // alternatives, pour le flux « pin sur la carte → confirmation ».
  static getAttribution(lat: number, lng: number): Promise<AttributionResponse> {
    return this.backendGet(`/v1/waterEntities/attribution?lat=${lat}&lng=${lng}`);
  }

  // #131 : taille maximale (contrôle de cohérence) d'une espèce pour UN plan d'eau,
  // scopée côté backend (referentialDao.getMaxSize) au lieu de charger la map
  // species-per-waterEntity du bassin RM&C entier pour n'en lire qu'une valeur.
  // Pas de cache offline dédié : l'appelant (EditCatch.getMaxSize) retombe déjà
  // sur la borne permissive par défaut (1000) en cas d'échec réseau, donc la
  // saisie hors ligne n'est jamais bloquée.
  static getAuthorizedSampleMaxSize(waterEntityId: string, speciesId: string): Promise<number> {
    return this.backendGet(
      `/v1/referential/authorized-samples/max-size?waterEntityId=${encodeURIComponent(waterEntityId)}&speciesId=${encodeURIComponent(speciesId)}`
    );
  }

  // Maillage (largeur des classes de taille) d'une espèce sur UN milieu (#196),
  // pour proposer au pêcheur les classes de taille d'un lot. `undefined` si
  // aucun maillage n'est défini (réponse 204).
  static getAuthorizedSampleMeshSize(waterEntityId: string, speciesId: string): Promise<number | undefined> {
    return this.backendGet(
      `/v1/referential/authorized-samples/mesh-size?waterEntityId=${encodeURIComponent(waterEntityId)}&speciesId=${encodeURIComponent(speciesId)}`
    );
  }

  static getSpeciesWithoutLake(): Promise<SpeciesWithAlias[]> {
    return this.backendGetWithCache("/v1/referential/species");
  }

  static getSpeciesCustom(): Promise<SpeciesWithAlias[]> {
    return this.backendGetWithCache("/v1/referential/species-custom");
  }

  static getSpeciesCustomNoCache(): Promise<SpeciesWithAlias[]> {
    return this.backendGet("/v1/referential/species-custom");
  }

  static getAllSpecies(): Promise<SpeciesWithAlias[]> {
    return new Promise<SpeciesWithAlias[]>((resolve, reject) => {
      Promise.all([
        ReferentialService.getSpeciesWithoutLake(),
        ReferentialService.getSpeciesCustom(),
      ]).then((data: [SpeciesWithAlias[], SpeciesWithAlias[]]) => {
        const result: SpeciesWithAlias[] = [];

        data[0].forEach((value) => result.push(value));
        data[1].forEach((value) => result.push(value));

        resolve(result);
      }, reject);
    });
  }

  static getAllSpeciesNoCache(): Promise<SpeciesWithAlias[]> {
    return new Promise<SpeciesWithAlias[]>((resolve, reject) => {
      Promise.all([
        ReferentialService.getSpeciesWithoutLake(),
        ReferentialService.getSpeciesCustomNoCache(),
      ]).then((data: [SpeciesWithAlias[], SpeciesWithAlias[]]) => {
        const result: SpeciesWithAlias[] = [];

        data[0].forEach((value) => result.push(value));
        data[1].forEach((value) => result.push(value));

        resolve(result);
      }, reject);
    });
  }

  static clearSpeciesCustomCache() {
    this.clearCache("/v1/referential/species-custom");
  }

  /**
   * Paramètres de saisie des sorties (#237). Sans réseau ni cache, durée plausible par
   * défaut : la saisie ne doit jamais être bloquée par ce paramètre.
   */
  static getTripSettings(): Promise<TripSettings> {
    return this.backendGetWithCache("/v1/referential/trip-settings").catch(() => ({
      maxPlausibleTripDays: TripDates.DEFAULT_MAX_PLAUSIBLE_TRIP_DAYS,
    }));
  }

  static getWeathers(): Promise<Weather[]> {
    return this.backendGetWithCache("/v1/referential/weathers");
  }

  static getTechniques(): Promise<Technique[]> {
    return this.backendGetWithCache("/v1/referential/techniques");
  }

  static getTechniquesIndex(): Promise<Map<string, Technique>> {
    return new Promise<Map<string, Technique>>((resolve, reject) => {
      ReferentialService.getTechniques().then((techniques: Technique[]) => {
        const result = new Map<string, Technique>();
        techniques.forEach((t: Technique) => {
          result.set(t.id, t);
        });
        resolve(result);
      }, reject);
    });
  }

  static getReleasedFishStates(): Promise<ReleasedFishState[]> {
    return this.backendGetWithCache("/v1/referential/released-fish-states");
  }

  static getTripTypes(): Promise<any[]> {
    const types = [
      { id: "Border", name: "Pêche du bord" },
      { id: "Craft", name: "Depuis une embarcation" },
    ];
    return Promise.resolve(types);
  }

  // Ne charge PLUS le référentiel national des lacs (cf. #128) : le plan
  // d'eau se sélectionne exclusivement via l'autocomplete serveur
  // (searchWaterEntities) dans LakeSelection, qui n'a pas besoin de cette
  // liste. Le lac déjà associé à une sortie existante se résout séparément
  // via getLakesIndex() (mémoïsée).
  static getWeathersTripTypesSpeciesAndTechniques(): Promise<WeathersTripTypesSpeciesAndTechniques> {
    return new Promise<WeathersTripTypesSpeciesAndTechniques>(
      (resolve, reject) => {
        Promise.all([
          ReferentialService.getWeathers(),
          ReferentialService.getTripTypes(),
          ReferentialService.getAllSpecies(),
          ReferentialService.getTechniques(),
        ]).then(
          (
            data: [Weather[], any[], SpeciesWithAlias[], Technique[]]
          ) => {
            const result: WeathersTripTypesSpeciesAndTechniques =
              new WeathersTripTypesSpeciesAndTechniques(
                data[0],
                data[1],
                data[2],
                data[3]
              );
            resolve(result);
          },
          reject
        );
      }
    );
  }

  // #131 : la liste d'espèces ne dépend plus du plan d'eau (cf. #130) — toutes
  // les espèces de la table species sont proposées, quel que soit le lac.
  static getSpeciesAndTechniques(): Promise<SpeciesWithAliasAndTechnique> {
    return new Promise<SpeciesWithAliasAndTechnique>((resolve, reject) => {
      Promise.all([
        ReferentialService.getAllSpecies(),
        ReferentialService.getTechniques(),
      ]).then(
        (data: [SpeciesWithAlias[], Technique[]]) => {
          const result: SpeciesWithAliasAndTechnique =
            new SpeciesWithAliasAndTechnique(data[0], data[1]);
          resolve(result);
        },
        reject
      );
    });
  }

  static prepareCaches(): Promise<void> {
    const allPromises: Promise<void>[] = [
      this.prepareCache("/v1/referential/waterEntities/summary"),
      // Les favoris sont lus par le sélecteur de plan d'eau : sans cette mise
      // en cache, un appareil qui n'a jamais ouvert l'écran en ligne n'a aucune
      // entrée locale et le sélecteur restait vide hors ligne.
      this.prepareCache("/v1/referential/waterEntities/favorites"),
      this.prepareCache("/v1/referential/species"),
      this.prepareCache("/v1/referential/species-custom"),
      this.prepareCache("/v1/referential/weathers"),
      this.prepareCache("/v1/referential/techniques"),
      this.prepareCache("/v1/referential/released-fish-states"),
    ];
    return new Promise<void>((resolve, reject) => {
      Promise.all(allPromises).then(() => resolve(), reject);
    });
  }
}
