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
import AbstractCarnetService from "@/services/AbstractCarnetService";
import UserProfile from "@/pojos/UserProfile";
import TripsService from "./TripsService";
import RunningTripBackup from "./RunningTripBackup";
import FishingLicenceService from "./FishingLicenceService";
import { UserSettings, UpdatePasswordBean, RegistrationStatus, WaterEntity as Lake } from "@/pojos/BackendPojos";
import UserRegister from "@/pojos/UserRegister";
import ReferentialService from "./ReferentialService";

const FAVORITE_WATER_ENTITIES_URI = "/v1/security/favorite-waterEntities";
const FAVORITE_WATER_ENTITIES_CACHE_URI = "/v1/referential/waterEntities/favorites";

export class Credentials {
  constructor(public email: string, public password: string) {}
}

export default class ProfileService extends AbstractCarnetService {
  static settings?: UserSettings;

  constructor() {
    super();
  }

  static fetchProfile(): Promise<UserProfile> {
    return new Promise<UserProfile>((resolve, reject) => {
      this.backendGetOrOfflineStorage("/v1/security/profile").then(
        (fetched) => {
          UserProfile.setCurrent(fetched);
          resolve(fetched);
        },
        reject
      );
    });
  }

  static updatePassword(bean: UpdatePasswordBean): Promise<void> {
    return this.backendPost("/v1/security/password", bean);
  }

  static getProfile(): Promise<UserProfile> {
    const profile: UserProfile = UserProfile.getCurrent();
    if (profile) {
      return Promise.resolve(profile);
    } else {
      return this.fetchProfile();
    }
  }

  static saveProfile(profile: UserProfile): Promise<void> {
    return new Promise((resolve, reject) => {
      this.backendPut("/v1/security/profile", profile).then(() => {
        UserProfile.unsetCurrent();
        resolve();
      }, reject);
    });
  }

  /**
   * Enregistre les lieux de pêche favoris du pêcheur sur le serveur (#409), pour qu'il
   * les retrouve après déconnexion ou sur un autre appareil.
   */
  static async updateFavoriteLakes(favoriteLakes: Lake[]) {
    await this.saveFavoriteWaterEntityIds(favoriteLakes.map((lake) => lake.id));
  }

  /** Ajoute ce lieu de pêche aux favoris du pêcheur s'il n'y est pas déjà. */
  static async addFavoriteLakeIfNotAlreadyFavorite(lakeId: string) {
    const favoriteLakeIds: string[] = (
      await ReferentialService.getFavoriteLakes()
    ).map((l) => l.id);
    if (!favoriteLakeIds.includes(lakeId)) {
      favoriteLakeIds.push(lakeId);
      await this.saveFavoriteWaterEntityIds(favoriteLakeIds);
    }
  }

  /**
   * Remplace les favoris du pêcheur côté serveur, puis vide le cache de la liste des
   * favoris pour que la prochaine lecture reflète l'enregistrement.
   */
  static async saveFavoriteWaterEntityIds(waterEntityIds: string[]) {
    await this.backendPut(FAVORITE_WATER_ENTITIES_URI, waterEntityIds);
    this.clearCache(FAVORITE_WATER_ENTITIES_CACHE_URI);
  }

  static safeDeleteAccount(_profile: UserProfile): Promise<void> {
    return new Promise((resolve, reject) => {
      this.backendDelete("/v1/security/profile").then(() => {
        UserProfile.unsetCurrent();
        resolve();
      }, reject);
    });
  }

  /**
   * Tries to signin with the given credentials.
   *  @param credentials the credentials to use for trying to log in
   * Returns :
   * - 200 if login is correct
   * - 401 if mail exists put password is wrong
   * - 404 if mail does not exist
   */
  static signin(credentials: Credentials): Promise<number> {
    return new Promise((resolve, _reject) => {
      this.backendPost("/v1/security/login", credentials).then(
        () => {
          resolve(200);
        },
        (error) => {
          resolve(error.status);
        }
      );
    });
  }

  /**
   * Tries to send a password reset request to server
   * @param credentials the mail on witch password reset should be sent + new desired password
   * Returns :
   * - 200 if mail is correct & new password is valid
   * - 401 if mail is correct and new password validation fails
   * - 404 if mail does not exist
   */
  static requestPasswordReset(credentials: Credentials): Promise<number> {
    return new Promise((resolve, _reject) => {
      this.backendPost("/v1/security/request-password-reset", credentials).then(
        () => {
          resolve(200);
        },
        (error) => {
          resolve(error.status);
        }
      );
    });
  }

  /**
   * Actually resets the password using the given token (which has been created through
   * a previous call to sendPasswordReinitialisationRequest).
   * @param token the password reinitialisation token
   */
  static resetPassword(token: string) {
    const urlParams = { t: token };
    return this.backendGetWithArgs(
      "/v1/security/reset-password-app",
      urlParams
    );
  }

  static verifyAccount(token: string) {
    const urlParams = { t: token };
    return this.backendGetWithArgs("/v1/security/verify-app", urlParams);
  }

  /**
   * Tries to register the given user
   * @param newUser The new user to register
   * @param successCallback callback called in case of success
   * @param validationErrorCallback callback called if some field are not valid
   * @param errorCallback callback called if there is an actual error server-side
   */
  static register(
    newUser: UserRegister,
    successCallback: () => any,
    validationErrorCallback: (validationErrors: any) => any,
    errorCallback: (status: number) => any
  ) {
    this.backendPut("/v1/security/register", newUser).then(
      successCallback,
      (error) => {
        if (error.status == 400) {
          const response = error.content || "{}";
          console.debug("Register response ", response);
          validationErrorCallback(response);
        } else {
          console.error(
            "Error in httpCall reponse " + error.status,
            error["responseText"]
          );
          errorCallback(error.status);
        }
      }
    );
  }

  /**
   * Indique si l'inscription libre est ouverte (#192). En cas d'échec (hors
   * ligne, backend indisponible), on la suppose fermée : en production, les
   * comptes bêta-testeurs sont importés par CSV et l'app ne doit pas proposer
   * l'inscription sans que le backend l'ait confirmée.
   */
  static async isRegistrationEnabled(): Promise<boolean> {
    try {
      const status: RegistrationStatus = await this.backendGet("/v1/security/registration");
      return status.enabled === true;
    } catch (e) {
      return false;
    }
  }

  static logout(): Promise<void> {
    this.deleteFromOfflineStorage("/v1/security/profile");
    // Carte de pêche gardée pour les contrôles (#331) : donnée personnelle.
    FishingLicenceService.clearOfflineCopies();
    return new Promise<void>((resolve, reject) => {
      this.backendPost("/v1/security/logout").then(() => {
        UserProfile.unsetCurrent();
        TripsService.cancelCreations();
        RunningTripBackup.forgetSession();
        resolve();
      }, reject);
    });
  }

  static fetchSettings(): Promise<UserSettings> {
    const promise = new Promise<UserSettings>((resolve, reject) => {
      this.backendGetOrOfflineStorage("/v1/security/settings").then(
        (fetched) => {
          ProfileService.settings = fetched;
          resolve(fetched);
        },
        reject
      );
    });
    return promise;
  }

  static getSettings(): Promise<UserSettings> {
    if (ProfileService.settings) {
      return Promise.resolve(ProfileService.settings);
    } else {
      return this.fetchSettings();
    }
  }

  static saveSettings(settings: UserSettings): Promise<void> {
    return new Promise((resolve, reject) => {
      this.backendPut("/v1/security/settings", settings).then(() => {
        this.deleteFromOfflineStorage("/v1/security/settings");
        delete ProfileService.settings;
        resolve();
      }, reject);
    });
  }

  static prepareCaches(): Promise<void> {
    const allPromises: Promise<void>[] = [
      this.prepareCache("/v1/security/settings"),
    ];
    return new Promise<void>((resolve, reject) => {
      Promise.all(allPromises).then(() => resolve(), reject);
    });
  }
}
