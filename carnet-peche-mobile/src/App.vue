<!--
  #%L
  Carnet de pêche :: Mobile
  %%
  Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
  %%
  This program is free software: you can redistribute it and/or modify
  it under the terms of the GNU Affero General Public License as published by
  the Free Software Foundation, either version 3 of the License, or
  (at your option) any later version.
  
  This program is distributed in the hope that it will be useful,
  but WITHOUT ANY WARRANTY; without even the implied warranty of
  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  GNU General Public License for more details.
  
  You should have received a copy of the GNU Affero General Public License
  along with this program.  If not, see <http://www.gnu.org/licenses/>.
  #L%
  -->
<template>
  <div id="app">
    <AppDialog />
    <Toaster />
    <BadgeShareCard />
    <BadgeUnlockNotification />
    <TripPdfExportCard />
    <OfflineBanner />
    <component :is="layout()" class="layout">
      <router-view />
    </component>
  </div>
</template>

<script lang="ts">
import Helpers from "@/services/Helpers";
import { RouterUtils } from "@/router/RouterUtils";

import AppDialog from "@/components/common/AppDialog.vue";
import Toaster from "@/components/layout/Toaster.vue";
import BadgeShareCard from "@/components/gamification/BadgeShareCard.vue";
import BadgeUnlockNotification from "@/components/gamification/BadgeUnlockNotification.vue";
import TripPdfExportCard from "@/components/trip/TripPdfExportCard.vue";
import OfflineBanner from "@/components/layout/OfflineBanner.vue";

import TripsService from "@/services/TripsService";
import PicturesService from "@/services/PicturesService";
import RunningTripBackup from "@/services/RunningTripBackup";
import FeedbackService from "@/services/FeedbackService";
import KeyboardManager from "@/services/KeyboardManager";

import { Component, Vue } from "vue-facing-decorator";
import EventBus from "@/services/EventBus";
import ReferentialService from "./services/ReferentialService";
import DocumentationService from "./services/DocumentationService";
import ProfileService from "./services/ProfileService";
import GeolocationService from "./services/GeolocationService";
import NetworkStatusService from "./services/NetworkStatusService";
import { StatusBar } from "@capacitor/status-bar";
import { SplashScreen } from "@capacitor/splash-screen";
import { App } from "@capacitor/app";

@Component({
  components: {
    AppDialog,
    Toaster,
    BadgeShareCard,
    BadgeUnlockNotification,
    TripPdfExportCard,
    OfflineBanner,
  },
})
export default class AppView extends Vue {
  interval?: number;
  unsubscribeNetwork?: () => void;

  created() {
    this.initApp();
  }

  layout() {
    if (this.$route.meta) {
      return (this.$route.meta.layout || "default") + "-layout";
    } else {
      return "default-layout";
    }
  }

  // TODO AThimel 07/12/2020 : Déplacer ça dans un service dédié à l'initialisation de l'application
  initApp() {
    // Configure Keyboard & Status bar
    Helpers.ifApplication(() => {
      KeyboardManager.setupKeyboardConfiguration();
      StatusBar.setBackgroundColor({ color: "#0000E0" });
    });

    // If app is opened externally (typically from mails when validating account or password forgotten)
    App.addListener("appUrlOpen", (data: any) => {
      // Catch any URL like %%/security/ACTION?t=TOKEN
      console.info("Opening from external url " + data.url);
      const start = data.url.indexOf("security");
      if (start > 0 && data.url.indexOf("?t=") > 0) {
        const actionAndToken = data.url.substring(
          start + "security".length + 1
        );
        const action = actionAndToken.substring(0, actionAndToken.indexOf("?"));
        const token = actionAndToken.substring(actionAndToken.indexOf("=") + 1);
        if ("reset-password" === action) {
          console.info("Detected reset password request");
          RouterUtils.pushRouteNoDuplicate(this.$router, {
            name: "reset-password",
            params: { token: token },
          });
        } else if ("verify" === action) {
          console.info("Detected verify request");
          RouterUtils.pushRouteNoDuplicate(this.$router, {
            name: "verify",
            params: { token: token },
          });
        }

        // Hide splashscreen
        Helpers.ifApplication(() => {
          SplashScreen.hide();
          StatusBar.show();
        });
      }
    });

    ReferentialService.prepareCaches().then(
      () => console.debug("Préparation des caches du référentiel terminée"),
      (error) =>
        console.error(
          "Erreur lors de la préparation des caches du référentiel",
          error
        )
    );
    DocumentationService.prepareCaches().then(
      () => console.debug("Préparation des caches de documentation terminée"),
      (error) =>
        console.error(
          "Erreur lors de la préparation des caches de documentation",
          error
        )
    );
    ProfileService.prepareCaches().then(
      () =>
        console.debug("Préparation des caches du profil utilisateur terminée"),
      (error) =>
        console.error(
          "Erreur lors de la préparation des caches du profil utilisateur",
          error
        )
    );
    this.checkOutOfSyncTrips();
    const syncDelay = 30000;
    console.debug(
      `setInterval(${syncDelay / 1000}s) pour surveiller les sorties à synchro`
    );
    this.interval = setInterval(this.checkOutOfSyncTrips, syncDelay);

    EventBus.on("ask-for-sync-check", this.checkOutOfSyncTrips);
    EventBus.on("ask-for-sync-now", this.syncTripsNow);

    // Sync immédiate au retour du réseau (#10), sans attendre le polling 30 s.
    this.unsubscribeNetwork = NetworkStatusService.subscribe((online) => {
      if (online) {
        console.debug("Réseau rétabli → synchronisation des sorties");
        this.checkOutOfSyncTrips();
      }
    });
  }

  beforeUnmount() {
    EventBus.off("ask-for-sync-check");
    EventBus.off("ask-for-sync-now");
    clearInterval(this.interval);
    if (this.unsubscribeNetwork) {
      this.unsubscribeNetwork();
    }
    this.stopWatchingPosition();
  }

  checkOutOfSyncTrips() {
    this.syncTripsThenPictures(false);
    RunningTripBackup.flush();
  }

  /** « Synchroniser maintenant » : sans attendre la fin du délai de modification d'une sortie. */
  syncTripsNow() {
    this.syncTripsThenPictures(true);
  }

  syncTripsThenPictures(force: boolean) {
    TripsService.syncTrips(force).then(this.tripsSyncFinished, (e) => {
      console.error("Apparement, il y a un pb de sync", e);
      // Même en cas d'erreur on essaye de synchro les photos
      this.checkOutOfSyncPicturesAndFeedbacks();
    });
  }

  tripsSyncFinished(someTripsSaved: boolean) {
    this.checkOutOfSyncPicturesAndFeedbacks();
    if (someTripsSaved) {
      EventBus.emit("trips-saved");
    }
  }

  checkOutOfSyncPicturesAndFeedbacks() {
    PicturesService.syncPictures();
    // Check for out of sync feedbacks any time we check for pictures
    FeedbackService.syncFeedbacks();
  }

  stopWatchingPosition() {
    GeolocationService.stopWatchingPosition();
  }
}
</script>

<style lang="less">
@import "less/main";

body {
  background-color: @white-smoke;
  margin: 0px;
  height: 100%;
  width: 100vw;

  overflow: hidden;
  overflow-x: hidden;
}

html {
  height: 100%;
}

* {
  box-sizing: border-box;
  -webkit-overflow-scrolling: touch;
}

#app {
  font-family: @font-family;
  -webkit-font-smoothing: antialiased;
  -moz-osx-font-smoothing: grayscale;
  // Couleur de texte par défaut suivant le thème : un texte sans couleur
  // explicite ne doit pas hériter du blanc (illisible sur fond clair).
  color: @gunmetal;
  height: 100%;
  max-height: 100%;
  max-width: 100%;
}

.layout {
  height: 100%;
  width: 100%;

  @media screen and (min-width: @desktop-min-width) {
    display: flex;
    flex-direction: row;
  }
}

.page-with-header {
  display: flex;
  flex-direction: column;

  height: 100%;

  @media screen and (min-width: @desktop-min-width) {
    height: 100vh;
  }

  .page {
    height: calc(100% - @header-height);

    @media screen and (min-width: @desktop-min-width) {
      height: 100vh;
    }
  }
}

.page-with-header-and-footer {
  display: flex;
  flex-direction: column;

  height: 100%;

  @media screen and (min-width: @desktop-min-width) {
    height: 100vh;
  }

  .page {
    display: flex;
    flex-direction: column;
    justify-content: space-between;

    height: calc(100% - @header-height - @footer-height);

    &.keyboardShowing {
      margin-top: env(safe-area-inset-top);
      // Take reduced footer height into account
      height: calc(100% - env(safe-area-inset-top) - @reduced-footer-height);
    }

    @media screen and (min-width: @desktop-min-width) {
      height: 100%;
    }
  }
}

// Pages sur photo bleue (connexion, mot de passe, vérification) : texte blanc.
.full-background {
  color: @white;
  background-image: url("img/background_transparent.png");
  background-repeat: no-repeat;
  background-size: 100%;
  background-position: center;
}

// Le pictogramme bleu disparaît sur la photo bleue : logo posé sur une tuile blanche.
.carnet-logo-tile {
  width: fit-content;
  margin: 0 auto;
  padding: @margin-small @margin-medium;
  border-radius: 16px;
  background-color: @white;
}

.shifted-background {
  background-color: @white-smoke;
}

.secondary-header {
  padding-top: @margin-header-top;
  padding-bottom: @margin-header-top;
  padding-left: @margin-medium;
  padding-right: @margin-medium;
  line-height: @fontsize-top1;
  height: @secondary-header-height;
}

.pane {
  flex: auto;

  display: flex;
  flex-direction: column;
  justify-content: flex-start;

  background-color: @white-smoke;
  padding-top: 0px;
  margin-top: @vertical-margin-small;

  // Repli pour les moteurs sans `dvh` (< Safari 15.4 / Chrome 108) : sans lui la
  // déclaration entière est ignorée et le conteneur principal perd sa hauteur.
  height: calc(100vh - @header-height - @secondary-header-height - @footer-height - 10px);
  height: calc(100dvh - @header-height - @secondary-header-height - @footer-height - 10px);

  &.keyboardShowing {
    // Take reduced footer height into account
    height: calc(100% - env(safe-area-inset-top) - @reduced-footer-height - 10px);
  }

  color: @gunmetal;

  z-index: 10;

  h1 {
    margin-top: @margin-x-small;
    margin-bottom: @margin-x-small;
    height: calc(@fontsize-title + @line-height-padding-xx-large);
    font-style: normal;
    font-weight: 700;
    font-size: @fontsize-title;
    line-height: calc(@fontsize-title + @line-height-padding-xx-large);
    color: @accent-text;
    text-align: left;

    @media screen and (max-width: @mobile-max-width) {
      margin-left: @margin-medium;
      margin-right: @margin-medium;
    }

    @media screen and (min-width: @desktop-min-width) {
      margin-top: @margin-medium;
      margin-bottom: @margin-medium;
    }

    @media (max-height: 450px) {
      margin-top: @margin-small;
      margin-bottom: @margin-small;
    }
  }

  .main-tabs {
    width: 100%;
    display: flex;
    flex-direction: row;
    justify-content: center;
    padding-left: 20px;
    padding-right: 20px;
    padding-bottom: @margin-small;

    @media screen and (min-width: @desktop-min-width) {
      padding-bottom: @margin-medium;
    }


    .tab {
      @media screen and (max-width: 760px) {
        margin-top: 0px;
      }

      color: @pale-sky;
      padding-bottom: 5px;
      cursor: pointer;
      width: 50%;
      border-bottom: 1px solid @very-light-grey;
      text-align: center;

      &.selected {
        color: @accent-text;
        border-bottom: 2px solid @accent-text;
        font-weight: 600;
      }
    }


  }

  .pane-content {
    overflow: auto;
    height: calc(100vh - @header-height - @vertical-margin-medium); // repli si dvh non supporté
    height: calc(100dvh - @header-height - @vertical-margin-medium);
    display: flex;
    flex-direction: column;

    padding-left: @margin-large;
    padding-right: @margin-large;

    &.large {
      padding-left: unset;
      padding-right: unset;
    }

    &.rounded {
      border-radius: 0px;
    }

    &.no-scroll {
      overflow: hidden;
    }
  }

  .padding-content {
    height: 100%;
    overflow: hidden;
    padding-left: @margin-large;
    padding-right: @margin-large;

    &.large {
      padding-left: unset;
      padding-right: unset;
    }
  }

  &.pane-only {
    height: calc(100% - @vertical-margin-medium);
    margin-top: @vertical-margin-medium;
  }

  @media screen and (min-width: @desktop-min-width) {
    border-top-left-radius: unset;
    border-top-right-radius: unset;
    padding-top: 0px;
    margin-top: 0px;

    h1 {
      margin-top: @margin-medium;
      margin-bottom: @margin-medium;
      font-size: @fontsize-title-desktop;
      height: calc(@fontsize-title-desktop + @line-height-padding-xx-large);
      line-height: calc(@fontsize-title-desktop + @line-height-padding-xx-large );
      text-align: left;

      &.no-margin-pane {
        margin-left: @margin-medium;
        margin-right: @margin-medium;
      }
    }

    .pane-content {
      height: 100vh;
      padding-left: @margin-large-desktop;
      padding-right: @margin-large-desktop;
    }

    &.pane-only {
      height: 100%;
      margin-top: 0px;
    }
  }
}

.picture-background {
  .pane {
    // TODO responsive
    margin-top: 95px;

    &.keyboardShowing {
      margin-top: 5px;
    }
  }
}
</style>
