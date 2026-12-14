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
  <div class="edit-trip-catchs page-with-header-and-footer shifted-background">
    <CarnetHeader />
    <div class="edit-trip-catchs-page page">
      <SomeTripHeader v-bind:trip="trip" class="hide-on-desktop" />
      <div class="pane">
        <h1 class="hide-on-desktop">
          {{ duration }}
          <Running v-if="liveRunning && !paused" />
        </h1>
        <div v-if="liveRunning || pauseLabel" class="edit-trip-catchs-pause hide-on-desktop">
          <span v-if="pauseLabel" class="edit-trip-catchs-pause-label">{{ pauseLabel }}</span>
          <template v-if="liveRunning">
            <button v-if="paused" v-on:click="resume">Reprendre la pêche</button>
            <button v-else v-on:click="pause">Mettre en pause</button>
          </template>
        </div>
        <h1 class="hide-on-mobile no-margin-pane">
          <BackButton back-event="backButtonClicked" v-on:backButtonClicked="editSpecies" />
          {{ trip.name }}
        </h1>
        <div class="pane-content large">
          <div class="catchs-list catch-preview-list-scrollable">
            <CatchPreviewList v-if="ready" v-bind:modifiable="true" v-bind:lakeId="trip.lakeId"
              v-bind:catchs="trip.catchs" v-bind:showCatchDay="multiDay" v-on:newCatch="newCatch()"
              v-on:openCatchFromId="openCatch($event)" />
          </div>
          <div class="edit-trip-catchs-new-catch-button">
            <button v-on:click="newCatch">
              <i class="icon-plus" />
              Ajouter une capture
            </button>
          </div>
          <div v-if="liveRunning" class="edit-trip-catchs-pause hide-on-mobile">
            <span v-if="pauseLabel" class="edit-trip-catchs-pause-label">{{ pauseLabel }}</span>
            <button v-if="paused" v-on:click="resume">Reprendre la pêche</button>
            <button v-else v-on:click="pause">Mettre en pause</button>
          </div>

          <div class="buttons-bar hide-on-mobile">
            <div class="button button-primary">
              <button v-on:click="finish">Fin de pêche</button>
            </div>
            <div class="button button-secondary">
              <button v-on:click="giveup">Abandon</button>
            </div>
          </div>
        </div>
      </div>
    </div>
    <CarnetFooter button-text="Fin de pêche" v-on:buttonClicked="finish" shortcuts="back,step-3-4,giveup"
      back-event="onBackButton" v-on:onBackButton="editSpecies" />
  </div>
</template>

<script lang="ts">
import TripMain from "@/pojos/TripMain";
import Constants from "@/services/Constants";
import TripsService from "@/services/TripsService";
import { RouterUtils } from "@/router/RouterUtils";
import Helpers from "@/services/Helpers";
import TripDates from "@/services/TripDates";

import BackButton from "@/components/common/BackButton.vue";
import Running from "@/components/common/Running.vue";
import CarnetHeader from "@/components/layout/CarnetHeader.vue";
import SomeTripHeader from "@/components/trip/SomeTripHeader.vue";
import CatchPreviewList from "@/components/trip/CatchPreviewList.vue";
import CarnetFooter from "@/components/layout/CarnetFooter.vue";

import { Component, Prop, Vue } from "vue-facing-decorator";
import router from "../../router";

@Component({
  components: {
    CarnetHeader,
    SomeTripHeader,
    BackButton,
    Running,
    CatchPreviewList,
    CarnetFooter,
  },
})
export default class TripCatchsView extends Vue {
  @Prop() id!: string;

  trip?: TripMain = {
    id: "",
    name: "",
    mode: "Live",
    startedAt: "",
    catchs: [],
  };

  duration?: string = "";
  liveRunning: boolean = false;
  paused: boolean = false;
  pauseLabel: string = "";

  ready: boolean = false;

  interval?: number;
  multiDay: boolean = false;

  created() {
    TripsService.getTrip(this.id, this.tripLoaded);
  }

  tripLoaded(someTrip: TripMain) {
    console.debug("Trip chargé", someTrip);
    this.trip = someTrip;
    this.multiDay = TripDates.isMultiDay(someTrip);

    if (this.trip.mode == "Live") {
      this.computeDuration();
      if (this.id == Constants.RUNNING_ID) {
        this.liveRunning = true;
        this.interval = setInterval(this.computeDuration, 1000);
      }
    }

    this.ready = true;
  }

  beforeUnmount() {
    clearInterval(this.interval);
  }

  editSpecies() {
    RouterUtils.pushRouteNoDuplicate(this.$router, {
      name: "trip-species",
      params: { id: this.id },
    });
  }

  /**
   * Durée de pêche effective (#381), pauses déduites ; sur les dates (#237) : une sortie en
   * direct peut durer plusieurs jours.
   */
  computeDuration() {
    if (this.trip! && this.trip!.startedAt) {
      const period = this.id == Constants.RUNNING_ID
        ? { date: this.trip!.date, startedAt: this.trip!.startedAt, pauses: this.trip!.pauses }
        : this.trip!;
      this.duration = TripDates.formatFishingDuration(period);
      this.paused = TripDates.isPaused(period);
      this.pauseLabel = TripDates.pauseLabel(period);
    }
  }

  pause() {
    TripsService.pauseTrip(this.trip!).then(this.computeDuration);
  }

  resume() {
    return TripsService.resumeTrip(this.trip!).then(this.computeDuration);
  }

  finish() {
    if (this.trip!.mode == "Live") {
      this.computeDuration();
      this.liveRunning = false;
    }
    TripsService.finishTripCatchs(this.trip!).then(this.tripSaved);
  }

  tripSaved() {
    RouterUtils.pushRouteNoDuplicate(this.$router, {
      name: "trip-summary",
      params: { id: this.id },
    });
  }

  giveup() {
    Helpers.confirm(
      "Voulez-vous vraiment abandonner cette sortie ?"
    ).then(this.giveupConfirmed);
  }

  giveupConfirmed() {
    TripsService.cancelCreations();
    RouterUtils.pushRouteNoDuplicate(this.$router, "/trips");
  }

  /** Une capture ne peut pas être saisie pendant une pause (#381) : on propose de reprendre. */
  newCatch() {
    if (this.liveRunning && this.paused) {
      Helpers.confirm("La sortie est en pause. Reprendre la pêche pour saisir la capture ?",
        "Sortie en pause", "Annuler", "Reprendre")
        .then(() => this.resume().then(this.goToNewCatch));
      return;
    }
    this.goToNewCatch();
  }

  goToNewCatch() {
    RouterUtils.pushRouteNoDuplicate(this.$router, {
      name: "catch",
      params: { tripId: this.id, catchId: Constants.NEW_CATCH_ID },
    });
  }

  openCatch(catchId: string) {
    RouterUtils.pushRouteNoDuplicate(this.$router, {
      name: "catch",
      params: { tripId: this.id, catchId: catchId },
    });
  }
}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style lang="less">


.edit-trip-catchs-page {
  .pane {
    h1 {
      color: @gunmetal;

      @media (max-height: 610px) {
        margin-top: calc(@fontsize-title * 1);
        margin-bottom: calc(@fontsize-title * 1);
        line-height: calc(@fontsize-title + @line-height-padding-medium);
      }
    }

    .pane-content {
      text-align: center;

      .catchs-list {
        display: flex;
        flex-direction: row;
        align-items: center;
        overflow-x: auto;
        overflow-y: hidden;

        height: calc(100vw - 120px);

        @media (max-height: 610px) {
          height: calc(100vw - 100px);
        }
      }
    }

    .edit-trip-catchs-pause {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: center;
      gap: @margin-x-small;
      margin-top: calc(-1 * @vertical-margin-medium);
      margin-bottom: @vertical-margin-medium;

      .edit-trip-catchs-pause-label {
        color: @gunmetal;
        font-style: italic;
      }

      button {
        height: 36px;
        font-weight: bold;
        font-size: @fontsize-button;
        color: @pelorous;
        background-color: @white;
        border: 1px solid @pelorous;
        border-radius: 22px;
        padding-left: @margin-medium;
        padding-right: @margin-medium;
      }
    }

    .edit-trip-catchs-new-catch-button {
      margin-top: @vertical-margin-large;
      margin-bottom: @vertical-margin-xx-large;

      @media (max-height: 610px) {
        margin-top: @vertical-margin-x-small;
      }

      height: 52px;

      @media (max-height: 610px) {
        height: 80px;
      }

      width: 100%;

      // Bouton plein et agrandi (#206) : c'est l'action principale de l'écran.
      button {
        height: 52px;
        min-width: 70%;

        @media (max-height: 610px) {
          height: 44px;
        }

        font-style: normal;
        font-weight: bold;
        font-size: @fontsize-button;
        line-height: calc(@fontsize-button + @line-height-padding-x-large);

        color: @white;
        background-color: @pelorous;
        box-shadow: 0 2px 6px #0003;

        border: 1px solid @accent-text;
        border-radius: 22px;
        padding-left: @margin-medium;
        padding-right: @margin-medium;

        i {
          margin-right: @margin-x-small;
          font-size: @fontsize-button-big;
        }
      }
    }
  }

  @media screen and (min-width: @desktop-min-width) {
    .pane {
      h1 {
        color: @accent-text;
      }

      .pane-content {
        .catchs-list {
          height: 200px;
        }
      }
    }
  }
}
</style>
