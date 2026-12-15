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
  <div class="my-trips-wrapper">
    <div class="my-trips-top">
      <MyTripsHeader
        v-bind:count="count"
        v-bind:offline="offline"
        v-bind:sortDown="sortDown"
        v-bind:selectedCount="selectedTripIds.length"
        v-on:reverseSortOrder="reverseSortOrder"
        v-on:exportSelectedTrips="exportSelectedTrips"
      >
        <MyTripsSearch
          class="hide-on-desktop header-search"
          v-model="term"
          v-bind:offline="offline"
        />
      </MyTripsHeader>
      <div class="search-and-new hide-on-mobile">
        <div
          v-if="!hasRunningTrip"
          class="button button-primary"
          :class="{ delete: selectedTripIds.length > 0 }"
        >
          <button v-on:click="footerButtonClicked" class="new-button">
            <i v-bind:class="getButtonIcon()" />
            {{ getButtonText() }}
          </button>
        </div>
        <MyTripsSearch v-model="term" v-bind:offline="offline" />
      </div>
    </div>
    <MyTripsFilterBar
      v-bind:spots="filterOptions.spots"
      v-bind:years="filterOptions.years"
      v-model:waterEntityId="spotFilter"
      v-model:year="yearFilter"
      v-bind:tripsCount="count"
      v-bind:allSelected="allSelected"
      v-on:toggle-select-all="toggleSelectAll"
    />
    <MyTripsList
      v-bind:trips="trips"
      v-bind:selectedTripIds="selectedTripIds"
      v-bind:hasSearchTerm="!!currentSearchTerm || !!spotFilter || !!yearFilter"
      v-bind:noTripYet="totalCount == 0"
      v-bind:offline="offline"
      v-bind:loading="loading"
      v-on:more-trips="loadNextPage"
      v-on:trip-selected="tripSelected"
      v-on:trip-unselected="tripUnselected"
      v-on:sync-now="syncNow"
    />
    <BottomNav
      :deleteMode="selectedTripIds.length > 0"
      @delete="footerButtonClicked"
    />
  </div>
</template>

<script lang="ts">
import { RouterUtils } from "@/router/RouterUtils";

import { TripLight } from "@/pojos/BackendPojos";

import TripsService from "@/services/TripsService";
import { MyTripsFilters, TripsAndCount } from "@/services/TripsService";
import Helpers from "@/services/Helpers";

import CarnetHeader from "@/components/layout/CarnetHeader.vue";
import MyTripsHeader from "@/components/my-trips/MyTripsHeader.vue";
import MyTripsSearch from "@/components/my-trips/MyTripsSearch.vue";
import MyTripsList from "@/components/my-trips/MyTripsList.vue";
import MyTripsFilterBar from "@/components/my-trips/MyTripsFilterBar.vue";
import BottomNav from "@/components/layout/BottomNav.vue";

import { Component, Watch, Vue, Prop } from "vue-facing-decorator";
import debounce from "lodash/debounce";
import EventBus from "@/services/EventBus";

@Component({
  components: {
    CarnetHeader,
    MyTripsHeader,
    MyTripsSearch,
    MyTripsList,
    MyTripsFilterBar,
    BottomNav,
  },
})
export default class MyTripsView extends Vue {
  @Prop()
  hasRunningTrip: boolean;
  
  trips: TripLight[] = [];
  loading: boolean = true;
  offline: boolean = false;
  sortDown: boolean = true;
  term: string = "";
  currentSearchTerm: string = "";
  currentPage: number = 0;
  count: number = 0;
  totalCount: number = -1;

  refreshTimer: any = undefined;

  selectedTripIds: string[] = [];

  filterOptions: MyTripsFilters = { spots: [], years: [] };
  spotFilter: string = "";
  yearFilter: string = "";

  @Watch("spotFilter")
  onSpotFilterChanged() {
    this.loadTrips();
  }

  @Watch("yearFilter")
  onYearFilterChanged() {
    this.loadTrips();
  }

  @Watch("term")
  onTermChanged(_value: string, _oldValue: string) {
    if (this.refreshTimer) {
      this.refreshTimer.cancel();
    }
    this.refreshTimer = debounce(this.loadTrips, 1000);
    this.refreshTimer();
  }

  constructor() {
    super();
    this.trips = [];
  }

  loadTrips() {
    this.currentPage = 0;
    this.currentSearchTerm = this.term;
    this.selectedTripIds = [];
    TripsService.listTrips(this.sortDown, this.term, 0, 10, this.currentFilter()).then(
      this.tripsLoaded,
      this.loadError
    );
    this.loading = true;
  }

  currentFilter() {
    return { waterEntityId: this.spotFilter, year: this.yearFilter };
  }

  /** Charge les lieux et années proposés dans les filtres ; rien hors connexion (#416). */
  loadFilterOptions() {
    TripsService.getMyTripsFilters().then(
      (filters: MyTripsFilters) => (this.filterOptions = filters),
      (error: any) => console.debug("Filtres de « Mes sorties » indisponibles", error)
    );
  }

  get allSelected(): boolean {
    return this.trips.length > 0 && this.trips.length >= this.count
      && this.trips.every((t) => this.selectedTripIds.includes(t.id));
  }

  /**
   * Coche ou décoche toutes les sorties du filtre courant (#416), y compris celles des
   * pages pas encore affichées : on charge d'abord la liste complète.
   */
  async toggleSelectAll() {
    if (this.allSelected) {
      this.selectedTripIds = [];
      return;
    }
    if (this.trips.length < this.count) {
      const all = await TripsService.listTrips(
        this.sortDown, this.currentSearchTerm, 0, -1, this.currentFilter());
      this.trips = all.trips;
      this.count = all.count;
    }
    this.selectedTripIds = this.trips.map((t) => t.id);
  }

  loadNextPage() {
    if (this.trips.length < this.count) {
      TripsService.listTrips(
        this.sortDown,
        this.currentSearchTerm,
        this.currentPage + 1,
        10,
        this.currentFilter()
      ).then(this.moreTripsLoaded, this.loadError);
    }
  }

  created() {
    this.loadTrips();
    this.loadFilterOptions();
  }

  mounted() {
    EventBus.on("trips-saved", () => {
      console.debug(
        "La liste des sorties a été mise à jour, on rafraichit ..."
      );
      this.loadTrips();
      this.loadFilterOptions();
    });
  }

  beforeUnmount() {
    // On fait en sortie de ne plus écouter les évènements si le composant n'est plus actif
    EventBus.off("trips-saved");
  }

  tripsLoaded(data: TripsAndCount) {
    this.trips.slice();
    this.trips = data.trips;
    this.loading = false;
    this.count = data.count;
    this.offline = data.offlineMarker;

    // On considère que le premier appel renvoie toujours le total
    if (this.totalCount == -1) {
      this.totalCount = data.count;
    }
  }

  moreTripsLoaded(data: TripsAndCount) {
    this.currentPage++;
    data.trips.forEach((t) => this.trips.push(t));
  }

  loadError(data: any) {
    console.error("Erreur au chargement des sorties", data);
    if (data && data.status == 401) {
      EventBus.emit("toaster-warning", "Vous n'êtes plus connecté\u00B7e");
      RouterUtils.pushRouteNoDuplicate(this.$router, "/login");
    }
  }

  // Synchronisation à la demande (#53) : même passe que le polling d'App.vue,
  // qui émet « trips-saved » (et donc le rechargement de la liste) en cas de
  // succès, mais sans le délai de 30 min après une modification.
  syncNow() {
    EventBus.emit("ask-for-sync-now");
    EventBus.emit("toaster-success", "Synchronisation lancée");
  }

  reverseSortOrder() {
    this.sortDown = !this.sortDown;
    this.loadTrips();
  }

  getButtonIcon() {
    return this.selectedTripIds.length == 0
      ? this.totalCount == 0
        ? "icon-fishing"
        : "icon-plus"
      : "icon-delete";
  }

  getButtonText() {
    return this.selectedTripIds.length == 0
      ? this.totalCount == 0
        ? "Commencer"
        : "Nouvelle sortie"
      : "Supprimer";
  }

  footerButtonClicked() {
    if (this.selectedTripIds.length == 0) {
      this.newTrip();
    } else {
      this.confirmDeletion();
    }
  }

  /**
   * Seules les sorties de moins de 30 jours se suppriment : les autres
   * restent sélectionnées (export PDF) mais sont écartées de la suppression.
   */
  deletableSelectedTripIds(): string[] {
    return this.selectedTripIds.filter((id) => {
      const trip = this.trips.find((t) => t.id == id);
      return !trip || trip.deletable !== false;
    });
  }

  confirmDeletion() {
    const deletableCount = this.deletableSelectedTripIds().length;
    const tooOldCount = this.selectedTripIds.length - deletableCount;
    if (deletableCount == 0) {
      EventBus.emit("toaster-error", "Une sortie ne peut plus être supprimée 30 jours après sa création.");
      return;
    }
    let message = deletableCount > 1 ? "Voulez-vous supprimer ces sorties ?" : "Voulez-vous supprimer cette sortie ?";
    if (tooOldCount > 0) {
      const plural = tooOldCount > 1 ? "s" : "";
      const verb = tooOldCount > 1 ? "seront" : "sera";
      message += ` ${tooOldCount} sortie${plural} de plus de 30 jours ne ${verb} pas supprimée${plural}.`;
    }
    Helpers.confirm(message).then(this.deleteSelectedTrips);
  }

  newTrip() {
    RouterUtils.startNewTrip(this.$router);
  }

  tripSelected(tripId: string) {
    if (!this.selectedTripIds.includes(tripId)) {
      this.selectedTripIds.push(tripId);
    }
  }

  tripUnselected(tripId: string) {
    const index = this.selectedTripIds.indexOf(tripId);
    if (index != -1) {
      this.selectedTripIds.splice(index, 1);
    }
  }

  deleteSelectedTrips() {
    const deletableIds = this.deletableSelectedTripIds();
    TripsService.deleteTrips(deletableIds).then(() => this.tripsDeleted(deletableIds.length));
  }

  tripsDeleted(deletedCount: number) {
    const plural = deletedCount > 1 ? "s" : "";
    const message = `${deletedCount} sortie${plural} supprimée${plural}`;
    EventBus.emit("toaster-success", message);
    this.loadTrips();
    this.loadFilterOptions();
  }

  // Export PDF (#173) : on conserve l'ordre d'affichage de la liste (et non
  // l'ordre de clic) pour un document lisible, plutôt que l'ordre de
  // sélection brut dans `selectedTripIds`.
  exportSelectedTrips() {
    if (!this.selectedTripIds.length) {
      return;
    }
    const orderedIds = this.trips
      .map((t) => t.id)
      .filter((id) => this.selectedTripIds.includes(id));
    EventBus.emit("open-trip-pdf-export", orderedIds);
  }
}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style scoped lang="less">
// Mobile : la recherche occupe la place laissée par les icônes du bandeau,
// sans marge propre, pour s'aligner sur les filtres en dessous.
@media screen and (max-width: 770px) {
  .my-trips-search.header-search {
    flex: 1 1 auto;
    min-width: 0;
    height: auto;
    padding: 0;
  }
}

.my-trips-page {
  display: flex;
  flex-direction: column;

  .my-trips-list {
    flex-grow: 1;
    overflow: hidden;
    height: 100%;;
    border-radius: 0;
  }

  .my-trips-wrapper {
    display: flex;
    flex-direction: column;
    height: 100%;
  }

  .bottom {
    position: absolute;
    bottom: 0px;
    width: 100%;
    margin-left: -30px;
  }

  @media screen and (max-width: 1150px) and (min-width: 770px) {
    .new-button {
      font-size: 14px;
    }
  }
  @media screen and (min-width: @desktop-min-width) {
    background-color: @white-smoke;

    h1 {
      font-style: normal;
      font-weight: normal;

      color: @accent-text;
      margin-top: @margin-medium;
      font-size: @fontsize-title-desktop;
      height: calc(@fontsize-title-desktop + @line-height-padding-xx-large);
      line-height: calc(
        @fontsize-title-desktop + @line-height-padding-xx-large
      );
      text-align: left;

      margin-left: @margin-large-desktop;
      margin-right: @margin-large-desktop;
    }

    .my-trips-top {
      color: @accent-text;
      display: flex;
      flex-direction: row-reverse;
      justify-content: space-between;
      align-items: center;
      margin-right: @margin-large-desktop;

      .search-and-new {
        display: flex;
        flex-direction: row;
        align-items: center;
        .button {
          margin-left: 0px;
          margin-right: 0px;

          &.delete {
            button {
              background-color: @cardinal;
            }
          }
        }
      }
    }
    .bottom {
      position: absolute;
      bottom: 0px;
      width: calc(100% - @desktop-menu-width);
      margin-left: 0;
    }
  }
}
</style>
