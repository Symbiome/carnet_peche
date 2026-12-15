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
  <!-- Filtres avant export PDF (#416) : lieu de pêche, année, puis « Tout sélectionner ». -->
  <div class="my-trips-filter-bar">
    <select v-if="spots.length > 1"
            name="trips_spot_filter"
            aria-label="Filtrer par lieu de pêche"
            v-bind:value="waterEntityId"
            v-on:change="$emit('update:waterEntityId', ($event.target as HTMLSelectElement).value)">
      <option value="">Tous les lieux</option>
      <option v-for="s in spots" v-bind:key="s.id" v-bind:value="s.id">{{ s.name }}</option>
    </select>
    <select v-if="years.length > 1"
            name="trips_year_filter"
            aria-label="Filtrer par année"
            v-bind:value="year"
            v-on:change="$emit('update:year', ($event.target as HTMLSelectElement).value)">
      <option value="">Toutes les années</option>
      <option v-for="y in years" v-bind:key="y" v-bind:value="String(y)">{{ y }}</option>
    </select>
    <button v-if="tripsCount > 0"
            type="button"
            class="select-all-button"
            v-on:click="$emit('toggle-select-all')">
      {{ allSelected ? "Tout désélectionner" : "Tout sélectionner" }}
    </button>
  </div>
</template>

<script lang="ts">
import { Component, Prop, Vue } from "vue-facing-decorator";
import { MyTripsSpot } from "@/services/TripsService";

/** Barre de filtres de « Mes sorties » : lieu de pêche, année et sélection de toutes les sorties (#416). */
@Component({ emits: ["update:waterEntityId", "update:year", "toggle-select-all"] })
export default class MyTripsFilterBar extends Vue {
  @Prop({ default: () => [] }) spots!: MyTripsSpot[];
  @Prop({ default: () => [] }) years!: number[];
  @Prop({ default: "" }) waterEntityId!: string;
  @Prop({ default: "" }) year!: string;
  @Prop({ default: 0 }) tripsCount!: number;
  @Prop({ default: false }) allSelected!: boolean;
}
</script>

<style scoped lang="less">
.my-trips-filter-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: @margin-small;
  padding: 0 @margin-medium @margin-small @margin-medium;

  select {
    flex: 1 1 140px;
    min-width: 0;
    height: 36px;
    padding: 0 @margin-small;
    border: 1px solid @link-water;
    border-radius: 18px;
    background-color: @surface;
    color: @gunmetal;
    font-size: @fontsize-small-paragraph;
  }

  .select-all-button {
    flex: 0 0 auto;
    height: 36px;
    padding: 0 @margin-small;
    white-space: nowrap;
    border: 1px solid @accent-text;
    border-radius: 18px;
    background-color: transparent;
    color: @accent-text;
    font-weight: bold;
    font-size: @fontsize-small-paragraph;
    cursor: pointer;
  }
}
</style>
