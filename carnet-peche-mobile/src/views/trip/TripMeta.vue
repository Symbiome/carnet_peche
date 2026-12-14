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
  <div class="edit-trip-meta page-with-header-and-footer shifted-background">
    <CarnetHeader />
    <div class="edit-trip-meta-page page">
      <SomeTripHeader v-bind:trip="trip" class="hide-on-desktop" />
      <div class="pane">
        <div class="pane-content rounded">
          <h1>
            <BackButton class="hide-on-mobile" />
            Information de pêche
          </h1>
          <div class="edit-trip-meta-form">
            <div class="form-block">
              <FormInput name="name" label="Nom de la sortie" placeholder="Nommez votre sortie" v-model="trip.name"
                v-bind:error="nameError" />
              <LakeSelection
                :selectedLakes="selectedLakes"
                :favoriteLakes="favoriteLakes"
                v-bind:error="lakeIdError"
                v-on:updated="selectLake"
                @positionPicked="onPositionPicked"
                @favoriteLakesChanged="favoriteLakesChanged" />

              <span v-if="hereIAmError" class="position-error">
                <i class="icon-warning" />
                {{ hereIAmError }}
              </span>

              <FormSelect name="type" label="Type de pêche" v-bind:options="types" orderBy="name" v-model="trip.type"
                v-bind:error="typeError" />
            </div>
            <div v-if="trip.mode == 'Afterwards'" class="form-block">
              <FormInput name="date" label="Date de début" type="date" v-model="date" v-bind:error="dateError" />
              <FormInput name="startAt" label="Heure de début" type="time" v-model="startedAt"
                v-bind:error="startedAtError" />
              <FormInput name="endDate" label="Date de fin" type="date" v-model="endDate"
                v-bind:error="endDateError" />
              <FormInput name="finishedat" label="Heure de fin" type="time" v-model="finishedAt"
                v-bind:error="finishedAtError" />
              <FormInput name="pauseMinutes" label="Temps de pause en minutes (optionnel)" type="number" min="0"
                placeholder="Repas, déplacement…" v-model="pauseMinutes" v-bind:error="pauseMinutesError" />
            </div>
          </div>

          <div class="buttons-bar hide-on-mobile">
            <div class="button button-primary">
              <button v-on:click="next">Suivant</button>
            </div>
            <div class="button button-secondary">
              <button v-on:click="giveup">Abandon</button>
            </div>
          </div>

          <div class="bottom-page-spacer keyboardSensitive"></div>
        </div>
      </div>
    </div>
    <CarnetFooter button-text="Suivant" v-on:buttonClicked="next" shortcuts="back,step-1-4,giveup" />
  </div>
</template>

<script lang="ts">
import TripMeta from "@/pojos/TripMeta";

import { WaterEntity as Lake } from "@/pojos/BackendPojos";
import Constants from "@/services/Constants";
import Helpers from "@/services/Helpers";
import TripDates from "@/services/TripDates";
import TripsService from "@/services/TripsService";
import ReferentialService from "@/services/ReferentialService";
import GeolocationService from "@/services/GeolocationService";

import BackButton from "@/components/common/BackButton.vue";
import FormInput from "@/components/common/FormInput.vue";
import FormSelect from "@/components/common/FormSelect.vue";
import LakeSelection from "@/components/common/LakeSelection.vue";

import CarnetHeader from "@/components/layout/CarnetHeader.vue";
import SomeTripHeader from "@/components/trip/SomeTripHeader.vue";
import CarnetFooter from "@/components/layout/CarnetFooter.vue";

import { Component, Prop, Vue, Watch } from "vue-facing-decorator";
import EventBus from "@/services/EventBus";
import router from "../../router";
import { RouterUtils } from "@/router/RouterUtils";
import ProfileService from "@/services/ProfileService";

@Component({
  components: {
    CarnetHeader,
    SomeTripHeader,
    BackButton,
    FormInput,
    FormSelect,
    CarnetFooter,
    LakeSelection,
  },
})
export default class TripMetaView extends Vue {
  @Prop() id!: string;

  trip: TripMeta = { id: "", mode: "Live", date: new Date(), startedAt: "" };

  date: string = "";
  startedAt: string = "";
  endDate: string = "";
  finishedAt: string = "";
  pauseMinutes: string = "";

  hereIAmError: string = "";

  dateError: string = "";
  startedAtError: string = "";
  endDateError: string = "";
  finishedAtError: string = "";
  pauseMinutesError: string = "";
  nameError: string = "";
  lakeIdError: string = "";
  typeError: string = "";

  selectedLakes : Lake[] = [];
  favoriteLakes: Lake[] = [];
  types: any[] = [];

  created() {
    ReferentialService.getTripTypes().then(this.referentialsLoaded);
  }

  tripLoaded(someTrip: TripMeta) {
    console.debug("Trip chargé", someTrip);
    this.trip = someTrip;
    if (someTrip.mode == "Afterwards") {
      if (someTrip.date) {
        this.date = Helpers.formatToDate(someTrip.date);
      }
      if (someTrip.startedAt) {
        this.startedAt = someTrip.startedAt;
      }
      this.endDate = TripDates.endIsoDate(someTrip) || this.date;
      if (someTrip.finishedAt) {
        this.finishedAt = someTrip.finishedAt;
      }
      this.pauseMinutes = someTrip.pauseMinutes ? String(someTrip.pauseMinutes) : "";
    }

    if (this.id == Constants.NEW_TRIP_ID) {
      localStorage.setItem("manual-species", "");
      GeolocationService.getClosestLake().then(
        (lake: Lake) => {
          console.debug("Le plan d'eau le plus proche est ", lake);
          this.trip.lakeId = lake.id;
          // Les lignes suivantes sont une bidouille pour que le Select s'affiche .......
          this.lakeIdError = lake.id;
          this.lakeIdError = "";
        },
        (e) => {
          console.error(
            "Impossible de récupérer les coordonnées",
            JSON.stringify(e)
          );
          if (JSON.stringify(e).indexOf("location unavailable") != -1) {
            this.hereIAmError =
              "La position n'est pas activée, il n'est pas possible de pré-sélectionner la localisation de la sortie";
            if (!GeolocationService.notifiedPositionDisabled) {
              GeolocationService.notifiedPositionDisabled = true;
              Helpers.alert(
                "Vous devez activer la localisation de l'appareil pour que Carnet de pêche puisse acquérir votre position",
                "La position n'est pas activée"
              );
            }
          } else if (JSON.stringify(e).indexOf("User denied") != -1) {
            this.hereIAmError =
              "Partage de position refusé, il n'est pas possible de pré-sélectionner la localisation de la sortie";
          }
        }
      );
    }
  }

  // Date de fin pré-remplie avec la date de début (#237) : une sortie d'une journée
  // se saisit comme avant. Elle suit la date de début tant qu'elle lui est égale.
  @Watch("date")
  onDateChanged(newDate: string, oldDate: string) {
    if (!this.endDate || this.endDate == oldDate) {
      this.endDate = newDate;
    }
  }

  referentialsLoaded(tripTypes: any[]) {
    tripTypes.forEach((type: any) => this.types.push(type));
    TripsService.getTrip(this.id, this.tripLoaded);
  }

  next() {
    let hasError = false;
    if (this.trip.lakeId) {
      this.lakeIdError = "";
    } else {
      hasError = true;
      this.lakeIdError = "Vous devez sélectionner la localisation de la sortie";
    }
    if (localStorage) {
      localStorage.latestSelectedLakeUUID = this.trip.lakeId
    }
    if (this.trip.name) {
      this.nameError = "";
    } else {
      hasError = true;
      this.nameError = "Vous devez nommer la sortie";
    }
    if (this.trip.type) {
      this.typeError = "";
    } else {
      hasError = true;
      this.typeError = "Vous devez spécifier le type de pêche";
    }

    if (this.trip!.mode == "Afterwards") {
      hasError = hasError || this.handleAfterwards();
    }

    if (hasError) {
      EventBus.emit(
        "toaster-error",
        "Vous devez renseigner les champs obligatoires"
      );
    } else if (this.trip!.mode == "Afterwards") {
      TripsService.confirmPlausibleTripDuration(this.trip!).then((confirmed) => {
        if (confirmed) {
          TripsService.saveTripMeta(this.trip!, this.tripSaved);
        }
      });
    } else {
      TripsService.saveTripMeta(this.trip!, this.tripSaved);
    }
  }

  handleAfterwards(): boolean {
    const period = {
      date: this.date ? TripDates.parseIsoDate(this.date) : undefined,
      startedAt: this.startedAt,
      endDate: this.endDate,
      finishedAt: this.finishedAt,
      pauseMinutes: this.pauseMinutes ? Number(this.pauseMinutes) : 0,
    };
    const errors = TripDates.validatePeriod(period, (this.trip as any).catchs);
    this.dateError = errors.dateError;
    this.startedAtError = errors.startedAtError;
    this.endDateError = errors.endDateError;
    this.finishedAtError = errors.finishedAtError;
    this.pauseMinutesError = errors.pauseMinutesError;
    Object.assign(this.trip!, period);
    return Object.values(errors).some((error) => !!error);
  }

  tripSaved() {
    RouterUtils.pushRouteNoDuplicate(this.$router, {
      name: "trip-species",
      params: { id: this.id },
    });
    if (this.trip.lakeId) {
      ProfileService.addFavoriteLakeIfNotAlreadyFavorite(this.trip.lakeId);
    }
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

  selectLake(lake : Lake) {
    if (lake) {
      this.selectedLakes = [lake];
      this.trip.lakeId = lake.id;
    } else {
      this.selectedLakes = [];
      delete this.trip.lakeId;
    }
  }

  // Point choisi sur la carte (#9) : devient la position de départ de la sortie.
  // Le backend recalcule l'attribution (entité/tronçon/point projeté) à la
  // création à partir de cette position.
  onPositionPicked(coords: { lat: number; lng: number }) {
    this.trip.beginLatitude = coords.lat;
    this.trip.beginLongitude = coords.lng;
  }

  favoriteLakesChanged(newFavoriteLakes: Lake[]) {
    this.favoriteLakes = newFavoriteLakes;
  }
}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style scoped lang="less">


.position-error {
  font-size: 14px;
  color: @carrot-orange;
  font-style: italic;
}

.edit-trip-meta-form {
  display: flex;
  flex-direction: column;

  div.form-block {
    width: 100%;
  }
}

@media screen and (min-width: @desktop-min-width) {
  .edit-trip-meta-form {
    flex-direction: row;

    div.form-block {
      &:nth-child(odd) {
        margin-right: @margin-medium;
      }

      &:nth-child(even) {
        margin-left: @margin-medium;
      }
    }
  }
}
</style>
