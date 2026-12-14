<!--
  #%L
  Carnet de pêche :: Mobile
  %%
  Copyright (C) 2019 - 2025 INRAE - UMR CARRTEL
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
    <div class="lake-selection">
      <label for="lakes-autocomplete-input">
        {{ allowMultipleSelection ? "Spots de pêche" : "Localisation de la sortie" }}
      </label>
      <span class="input-wrapper">
        <input
          id="lakes-autocomplete-input"
          type="text"
          v-model="search"
          inputmode="search"
          autocomplete="off"
          :class="{
            'isSearching' : search.toLowerCase() != selectedLabel.toLowerCase(),
            'field-error' : error
          }"
          v-on:keydown="updateSuggestions"
          v-on:input="updateSearch"
          v-on:focusin="showSuggestions"
          v-on:focusout="closeSuggestions"
        />
        <i
          v-if="!allowMultipleSelection && search != '' &&  (search.toLowerCase() == selectedLabel.toLowerCase())"
          class="icon-error input-delete"
          @click="clearSelection"
          title="Retirer la sélection"
        />
        <span class="input-actions">
          <i class="icon-chevron" @click="toggleSuggestionsDisplay" title="Voir les suggestions" />
          <i class="icon-magnifying-glass" @click="toggleCommuneSearchDisplay" title="Rechercher par commune" />
          <i class="icon-fishing" @click="toggleNearbyDisplay" title="Spots de pêche autour de moi" />
          <i class="icon-map" @click="toggleMapDisplay" title="Voir les suggestions sur une carte"/>
        </span>
        <ul class="suggestions" v-show="displaySuggestions">
          <li
            v-for="lake in suggestedFavorites"
            :key="'fav-' + lake.id"
            class="favorite"
            :class="selectedLakesId.includes(lake.id) ? 'selected' : ''"
            @click="selectLake(lake)"
          >
            <span v-html="highlightMatchingText(labelOf(lake))" />
            <span v-if="formatCommune(lake)" class="suggestion-commune">{{ formatCommune(lake) }}</span>
          </li>
          <li
            v-for="lake in suggestedLakes"
            :key="lake.id"
            :class="selectedLakesId.includes(lake.id) ? 'selected' : ''"
            @click="selectLake(lake)"
          >
            <span v-html="highlightMatchingText(labelOf(lake))" />
            <span v-if="formatCommune(lake)" class="suggestion-commune">{{ formatCommune(lake) }}</span>
          </li>
        </ul>
      </span>

      <div v-if="!allowMultipleSelection && selectedCommuneLabel" class="selected-commune">
        <i class="icon-lake" />{{ selectedCommuneLabel }}
      </div>

      <div class="input-error" :class="error ? 'field-error' : ''">
        <span v-if="error">
          {{ error }}
        </span>
      </div>

      <div v-if="allowMultipleSelection" class="selectedLakes">
        <span v-for="l in selectedLakes" :key="l.id">
          {{ l.name }} <i class="icon-error" @click="toggleLake(l)" />
        </span>
      </div>

      <MapLibreMap
        v-show="displayMap"
        :isVisible="displayMap"
        :favoriteLakes="favoriteLakes"
        :selectedLake="selectedLakes.length == 1 ? selectedLakes[0] : null"
        @selectLake="selectLakeById"
        @map-click="onMapClick"
        v-on:close="toggleMapDisplay"
      />

      <NearbyList
        v-if="displayNearby"
        :isVisible="displayNearby"
        @select="onNearbySelected"
        v-on:close="toggleNearbyDisplay"
      />

      <CommuneSearch
        v-if="displayCommuneSearch"
        :isVisible="displayCommuneSearch"
        @select="onNearbySelected"
        v-on:close="toggleCommuneSearchDisplay"
      />

      <AttributionConfirmSheet
        :attribution="attributionResult"
        :visible="showAttributionSheet"
        @confirm="onAttributionConfirm"
        @cancel="onAttributionCancel"
      />
    </div>
</template>

<script lang="ts">

import { WaterEntity as Lake, AttributionResponse, WaterEntityAttribution } from '@/pojos/BackendPojos';
import { Component, Vue, Prop, Watch } from "vue-facing-decorator";
import MapLibreMap from "@/components/common/MapLibreMap.vue";
import NearbyList from "@/components/common/NearbyList.vue";
import CommuneSearch from "@/components/common/CommuneSearch.vue";
import AttributionConfirmSheet from "@/components/common/AttributionConfirmSheet.vue";
import ReferentialService, { AnglerPosition } from '@/services/ReferentialService';
import GeolocationService from '@/services/GeolocationService';
import OfflineAreasService from '@/services/OfflineAreasService';
import NetworkStatusService from '@/services/NetworkStatusService';
import Helpers from '@/services/Helpers';

@Component({
  emits: ["favoriteLakesChanged", "positionPicked", "updated"],
  components: {
    MapLibreMap,
    NearbyList,
    CommuneSearch,
    AttributionConfirmSheet,
  },
})
export default class LakeSelection extends Vue {
  @Prop() selectedLakes: Lake[];
  @Prop() favoriteLakes: Lake[];
  @Prop({default : ""}) error: string;
  @Prop({default : false}) allowMultipleSelection: boolean;
  // Position connue du pêcheur (ex. début de la sortie), qui situe un cours
  // d'eau dans la commune où il pêche (#371).
  @Prop({default : null}) anglerPosition: AnglerPosition | null;

  displayMap: boolean = false;
  displayNearby: boolean = false;
  displayCommuneSearch: boolean = false;
  displaySuggestions: boolean = false;
  suggestedLakes: Lake[] = [];
  suggestedFavorites: Lake[] = [];
  search: string = "";
  selectedLabel: string = "";
  selectedCommuneLabel: string = "";
  selectedLakesId: string[] = [];
  // Libellé suffixé (#230) du milieu choisi parmi des homonymes, conservé
  // dans le champ après la sélection.
  private chosenLabel: { id: string; label: string } | null = null;
  private searchSeq: number = 0;
  private communeSeq: number = 0;
  private searchTimer: any = null;

  // Flux d'attribution hydro (#9) : pin sur la carte → proposition → confirmation.
  attributionResult: AttributionResponse | null = null;
  showAttributionSheet: boolean = false;
  private pendingPin: { lat: number; lng: number } | null = null;

  mounted() {
    this.loadLakes();
  }

  beforeUnmount() {
    // Évite qu'un debounce en vol ne déclenche une requête et ne mute l'état
    // d'un composant détruit.
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
    }
  }

  async loadLakes() {
      // Les favoris sont un confort : hors ligne et sans entrée en cache, leur
      // échec ne doit pas emporter tout le sélecteur. On repli sur une liste
      // vide plutôt que d'interrompre `loadLakes`, sinon plus aucun plan d'eau
      // n'était proposé.
      let favoriteLakes: Lake[] = [];
      try {
        favoriteLakes = await ReferentialService.getFavoriteLakes();
      } catch (e) {
        console.error("Favoris indisponibles, sélecteur sans favoris", e);
      }
      // Le référentiel national complet (~181k entités, cf. #126/#128) n'est
      // JAMAIS chargé ici : les suggestions passent exclusivement par la
      // recherche serveur (updateSuggestedLakes -> searchWaterEntities).
      this.suggestedLakes = [];
      this.suggestedFavorites = favoriteLakes;

      this.$emit('favoriteLakesChanged', favoriteLakes);

      // Préremplir le champ avec le plan d'eau déjà sélectionné (ex. écran
      // récapitulatif d'une sortie existante), sinon l'input paraît vide.
      if (!this.search && this.selectedLakes && this.selectedLakes.length === 1) {
        this.search = this.selectedLakes[0].name;
        this.selectedLabel = this.selectedLakes[0].name;
        this.selectedCommuneLabel = this.formatCommune(this.selectedLakes[0]);
        if (!this.selectedCommuneLabel) {
          this.resolveCommuneLabel(this.selectedLakes[0], this.communeSeq);
        }
      }
  }

  @Watch("favoriteLakes", { deep: true })
  favoriteLakesChanged() {
    this.suggestedLakes = [];
    this.updateSuggestedLakes();
  }

  @Watch("selectedLakes", { deep: true })
  updateSelectedLakeLabel() {
    this.selectedLakesId = this.selectedLakes.map(lake => { return lake.id });
    if (this.selectedLakesId.length == 1) {
      const selected = this.selectedLakes[0];
      this.selectedLabel = this.chosenLabel && this.chosenLabel.id === selected.id
        ? this.chosenLabel.label
        : selected.name || '';
      this.updateSuggestedLakes();
    }
  }

  @Watch("search")
  updateSuggestedLakes() {
    const term = this.search;
    const isSelectedLabel = this.selectedLabel.toLowerCase() == term.toLowerCase();

    // Pas de recherche active (champ vide ou = libellé déjà sélectionné) : on
    // ne propose que les favoris. La liste nationale complète (~181k
    // entités, cf. #126) ne doit jamais être rendue en une fois dans le
    // <li v-for>, sous peine de RangeError (pile de rendu Vue dépassée) ;
    // la recherche serveur (ci-dessous) prend le relais dès 2 caractères.
    if (term == "" || isSelectedLabel) {
      this.suggestedLakes = [];
      this.suggestedFavorites = this.favoriteLakes;
      return;
    }

    // Favoris filtrés côté client (petite liste, pas d'appel serveur).
    this.suggestedFavorites = Helpers.rankBySearch(this.favoriteLakes, term, (lake) => [lake.name]);

    // Moins de 2 caractères : on n'interroge pas le serveur.
    if (term.trim().length < 2) {
      this.suggestedLakes = [];
      return;
    }

    // Recherche serveur (pg_trgm/unaccent, #7) debouncée 250 ms, avec garde
    // anti-réponse obsolète : seule la réponse de la dernière frappe s'applique.
    if (this.searchTimer) {
      clearTimeout(this.searchTimer);
    }
    this.searchTimer = setTimeout(() => {
      const seq = ++this.searchSeq;
      ReferentialService.searchWaterEntities(term.trim(), this.knownPosition())
        .then((results) => {
          if (seq === this.searchSeq) {
            this.suggestedLakes = results;
          }
        })
        .catch(() => { /* recherche en échec : on conserve l'état courant */ });
    }, 250);
  }

  updateSearch(event: any) {
    /* Because v-model is not updated with mobile keyboard */
    if (event.isComposing) {
      this.search = event.data;
    }
  }

  // Seuls les marqueurs favoris sont cliquables sur la carte (le réseau hydro
  // se sélectionne via le flux d'attribution, onMapClick) : l'id reçu ici
  // désigne donc toujours un favori, jamais une entité du référentiel
  // national complet. On NE ferme PLUS la carte automatiquement : le pin
  // posé au point cliqué doit rester visible (position de départ) ;
  // l'utilisateur ferme via la croix.
  selectLakeById(id : string) {
    const match = (this.favoriteLakes || []).find((l) => l.id === id);
    if (match) {
      this.selectLake(match);
    }
  }

  selectLake(selected: Lake) {
    const seq = ++this.communeSeq;
    if (!this.allowMultipleSelection) {
      const label = this.labelOf(selected);
      this.chosenLabel = { id: selected.id, label };
      this.selectedLabel = label;
      this.search = label;
      this.selectedCommuneLabel = this.formatCommune(selected);
      // Entité choisie hors recherche (tap carte, mode liste, attribution) : les
      // objets du référentiel ne portent pas la commune → on la résout par id
      // (#15). Garde anti-obsolescence : une sélection plus récente l'emporte.
      if (!this.selectedCommuneLabel && selected && selected.id) {
        this.resolveCommuneLabel(selected, seq);
      }
    } else {
      this.clearSelection()
    }
    this.displaySuggestions = false;
    this.$emit("updated", selected);
  }

  clearSelection() {
    this.communeSeq++;
    this.chosenLabel = null;
    this.search = "";
    this.selectedCommuneLabel = "";
    this.$emit("updated", null);
  }

  // Homonymes des suggestions affichées (favoris compris) suffixés du
  // département (#230).
  get suggestionLabels(): Map<string, string> {
    return Helpers.waterEntityLabels([...this.suggestedFavorites, ...this.suggestedLakes] as any[]);
  }

  labelOf(lake: Lake): string {
    return this.suggestionLabels.get(lake.id) || lake.name;
  }

  // Garde anti-obsolescence : une sélection plus récente que `seq` l'emporte.
  private resolveCommuneLabel(selected: Lake, seq: number) {
    ReferentialService.getWaterEntityCommune(selected.id, this.knownPosition()).then((res) => {
      if (seq === this.communeSeq && res) {
        const label = this.formatCommune(res);
        if (label) {
          this.selectedCommuneLabel = label;
        }
      }
    });
  }

  // Pin posé sur la carte, sinon position fournie par le parent, sinon
  // dernière géolocalisation reçue (#371).
  private knownPosition(): AnglerPosition | null {
    if (this.pendingPin) {
      return this.pendingPin;
    }
    if (this.anglerPosition) {
      return this.anglerPosition;
    }
    const latest = GeolocationService.latestPosition;
    return latest ? { lat: latest.coords.latitude, lng: latest.coords.longitude } : null;
  }

  // « 74000 Annecy » (CP + commune), le cas échéant (#6/#15), ou les
  // départements d'un cours d'eau sans commune (#371). Champs portés par les
  // résultats de recherche serveur ; absents des entités du référentiel complet.
  formatCommune(lake: any): string {
    return Helpers.formatWaterEntityPlace(lake);
  }

  toggleLake(lake: Lake) {
    this.$emit("updated", lake);
  }

  // Échappe les métacaractères d'expression régulière du terme saisi. `RegExp.escape`
  // ferait l'affaire mais n'existe qu'à partir de Chrome 136 / Safari 18.4 : sur une
  // WebView plus ancienne l'appel lève, le rendu de la liste échoue et AUCUNE
  // suggestion ne s'affiche (le champ reste en état « recherche en cours »).
  private escapeForRegExp(value: string): string {
    return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
  }

  highlightMatchingText(text) {
    if (this.search != this.selectedLabel) {
      const regexp = new RegExp(this.escapeForRegExp(this.search), 'ig');
      return text.replace(regexp, `<span class="highlight">${this.search}</span>`)
    }
    return text;
  }

  showSuggestions() {
    console.log("showSuggestions")
    if (this.search && (this.search != this.selectedLabel)) {
      this.displaySuggestions = true;
    }
  }

  closeSuggestions(event:Event) {
    // Hide suggestions when leaving the input field, except when clicking on one of the suggestions
    // Timeout to be sure that another event is not dismissed, specially the click on a suggestion
    setTimeout(() => {
      this.displaySuggestions = false;
    }, "500");
  }

  updateSuggestions(event:KeyboardEvent) {
    // Hide suggestions when the Esc or Enter key is pressed
    if (event.key == "Escape" || event.key == "Enter") {
      this.displaySuggestions = false;
      if (this.allowMultipleSelection) {
        this.clearSelection();
      }
      // Hide suggestions and select the matching lake, it there is only one, when the Enter key is pressed
      if (event.key == "Enter" && (this.suggestedLakes.length + this.suggestedFavorites.length) == 1) {
        const selectedLake = this.suggestedLakes.length ? this.suggestedLakes[0] : this.suggestedFavorites[0]
        this.$emit("updated", selectedLake);
        if (!this.allowMultipleSelection) {
          this.search = selectedLake.name;
        }
      }
    } else {
      // Display suggestions when search term is inputted
      this.displaySuggestions = true;
      if (!this.allowMultipleSelection) {
        this.selectedLabel = "";
        this.$emit("updated", null);
      }
    }
  }

  // Tout clic sur la carte (entité tapée ou point libre, #86) : on interroge
  // l'attribution hydro et on ouvre la feuille de confirmation (#9). Le pin
  // posé par MapLibreMap reste visible sous la feuille (backdrop non opaque),
  // pour que l'utilisateur voie sa saisie confirmée avant de valider.
  onMapClick(coords: { lng: number; lat: number; offlineAttribution?: WaterEntityAttribution | null }) {
    this.pendingPin = { lat: coords.lat, lng: coords.lng };
    if (coords.offlineAttribution) {
      // Entité tapée directement sur la couche du pack hors-ligne (#174).
      this.showAttribution({ proposal: coords.offlineAttribution, alternatives: [] });
      return;
    }
    const attribution = NetworkStatusService.isOffline()
      ? this.attributeFromOfflinePacks(coords.lat, coords.lng)
      : ReferentialService.getAttribution(coords.lat, coords.lng)
        .catch(() => this.attributeFromOfflinePacks(coords.lat, coords.lng));
    attribution
      .then((res) => this.showAttribution(res))
      .catch(() => {
        // Ni réseau ni pack hors-ligne couvrant ce point (#174) : on oriente
        // vers le téléchargement d'un pack, la recherche par nom étant tout
        // aussi bloquée sans données locales.
        this.pendingPin = null;
        Helpers.offlineAttributionAlert(() => this.$router.push({ name: "offline-areas" }));
      });
  }

  // Attribution locale par proximité sur les packs téléchargés (#174) : un tap
  // à côté d'un cours d'eau fin doit aboutir comme en ligne, pas seulement un
  // tap pile sur le trait. Rejette si aucune entité locale n'est dans le rayon.
  private attributeFromOfflinePacks(lat: number, lng: number): Promise<AttributionResponse> {
    return OfflineAreasService.attributeLocally(lat, lng).then((res) => {
      if (!res.proposal) {
        throw new Error("Aucune entité hors-ligne à proximité");
      }
      return res;
    });
  }

  private showAttribution(res: AttributionResponse) {
    this.attributionResult = res;
    this.showAttributionSheet = true;
  }

  onAttributionConfirm(entity: WaterEntityAttribution) {
    const lake = {
      id: entity.waterEntityId,
      name: entity.name,
      kind: entity.kind,
      latitude: entity.closestPoint ? entity.closestPoint.lat : undefined,
      longitude: entity.closestPoint ? entity.closestPoint.lng : undefined,
      exportAs: entity.name,
      waterEntityCode: "",
      nature: "",
      altitudeMoyenne: 0,
      bdtopoCleabs: "",
      geom: "",
    } as unknown as Lake;
    this.selectLake(lake);
    if (this.pendingPin) {
      // Le point saisi devient la position de départ de la sortie ; le serveur
      // recalcule l'entité/point projeté/validation à l'enregistrement (#9).
      this.$emit("positionPicked", this.pendingPin);
    }
    this.showAttributionSheet = false;
    this.displayMap = false;
  }

  onAttributionCancel() {
    this.showAttributionSheet = false;
  }

  // Sélection depuis le mode liste « autour de moi » (#5) ou la recherche par
  // commune (#6) : l'item porte le point projeté le plus proche → Lake minimal
  // (même schéma que la sélection carte/attribution), puis on referme les
  // panneaux de découverte.
  onNearbySelected(item: any) {
    const lake = {
      id: item.waterEntityId,
      name: item.name,
      kind: item.kind,
      latitude: item.closestPoint ? item.closestPoint.lat : undefined,
      longitude: item.closestPoint ? item.closestPoint.lng : undefined,
      exportAs: item.name,
      waterEntityCode: "",
      nature: "",
      altitudeMoyenne: 0,
      bdtopoCleabs: "",
      geom: "",
    } as unknown as Lake;
    this.selectLake(lake);
    this.displayNearby = false;
    this.displayCommuneSearch = false;
  }

  toggleSuggestionsDisplay() {
    this.displayMap = false;
    this.displayNearby = false;
    this.displayCommuneSearch = false;
    this.displaySuggestions = !this.displaySuggestions;
  }
  toggleMapDisplay() {
    this.displaySuggestions = false;
    this.displayNearby = false;
    this.displayCommuneSearch = false;
    this.displayMap = !this.displayMap;
  }
  toggleNearbyDisplay() {
    this.displaySuggestions = false;
    this.displayMap = false;
    this.displayCommuneSearch = false;
    this.displayNearby = !this.displayNearby;
  }
  toggleCommuneSearchDisplay() {
    this.displaySuggestions = false;
    this.displayMap = false;
    this.displayNearby = false;
    this.displayCommuneSearch = !this.displayCommuneSearch;
  }
}
</script>

<style scoped lang="less">
.lake-selection {
  position: relative;
  margin-top: @vertical-margin-x-small;

  font-size: @fontsize-form-input;
  line-height: calc(@fontsize-form-input + @line-height-padding-medium);

  display: flex;
  flex-direction: column;
  align-items: flex-start;

  label {
    font-weight: 300;
    color: @text-strong;
  }

  .input-wrapper {
    width: 100%;
    position: relative;
  }

  .input-actions {
    margin-top: @vertical-margin-xx-small;
    position: absolute;
    top: 0;
    right: 0;
    display: flex;
    align-items: center;
    justify-content: space-around;
    background: @solitude;
    color: @gunmetal;
    border-radius: 0 4px 4px 0;
    border: 1px solid @pale-sky;
    width: 130px;
    height: 38px;
    padding: 0 10px;
    gap: 10px;

    i {
      cursor: pointer;
      &:hover {
        color: @accent-text;
      }
    }
    i.icon-chevron {
      font-size: 12px;
      margin-top: 7px;
    }
  }
  .input-delete {
    position: absolute;
    top:  calc(@vertical-margin-xx-small + 1px);
    right: 140px;
    height: 38px;
    display: flex;
    align-items: center;
    cursor: pointer;
    &:hover {
      color: @accent-text;
    }
  }

  input {
    padding-left: @margin-small;
    padding-right: 130px;
    margin-top: @vertical-margin-xx-small;
    width: 100%;
    height: 38px;
    border-radius: 4px;

    background: transparent;
    border: 1px solid @pale-sky;

    color: @gunmetal;
    font-size: @fontsize-form-input;
    font-family: @font-family;

    &.isSearching {
      font-style: italic;
      font-weight: normal;
      font-size: @fontsize-form-input;
      color: @pale-sky;
    }
    &.field-error {
      border: 1px solid @cardinal !important;
    }
  }

  .suggestions {
    position: absolute;
    top: 100%;
    left: 0;
    min-width: 100%;
    max-height: 250px;
    overflow-y: auto;
    margin: 0;
    padding: 0;
    list-style: none;
    background-color: @surface;
    box-shadow: 0 0 5px #0002;
    z-index: 100;

    & > li {
      padding: 6px 10px 6px 40px;
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      gap: 10px;

      .suggestion-commune {
        color: @pale-sky;
        font-size: 0.85em;
        white-space: nowrap;
        flex-shrink: 0;
      }

      &.favorite:before {
        font-family: "Carnet-Icons";
        content: '\f114';
        position: absolute;
        left: 15px;
        padding-top: 2px;
        color: @accent-text;
        font-weight: bold;
      }
      &:hover {
        cursor: pointer;
        background-color: #0001;
      }
      &.selected {
        background-color: @carnet-blue-soft;
      }
    }
  }

  .selectedLakes {
    height: auto;
    display: flex;
    flex: 1;
    flex-wrap: wrap;
    gap: 10px 15px;

    & > span {
      display: flex;
      align-items: center;
      border-radius: 20px;
      border: 1px solid @accent-text;
      padding: 5px 10px;
      i {
        margin-left: 5px;
        cursor: pointer;
        &:hover {
          opacity: 0.5;
        }
      }
    }
  }

  .selected-commune {
    display: flex;
    align-items: center;
    gap: 5px;
    margin-top: @vertical-margin-xx-small;
    color: @pale-sky;
    font-size: 0.85rem;

    i {
      font-size: 0.85rem;
    }
  }

  div.input-error {
    height: calc(@fontsize-form-error + @line-height-padding-medium);
  }

  div.field-error {
    background-color: transparent;
    color: @cardinal;
    font-size: @fontsize-form-error;
    line-height: calc(@fontsize-form-error + @line-height-padding-medium);
  }
  @media screen and (min-width: @desktop-min-width) {
    font-size: @fontsize-form-input-desktop;
    line-height: calc(@fontsize-form-input-desktop + @line-height-padding-medium);

    input {
      font-size: @fontsize-form-input-desktop;
      height: 42px;

      &::placeholder {
        font-size: @fontsize-form-input-desktop;
      }

    }
    .input-actions {
      height: 42px;
    }
  }
}
</style>
<style  lang="less">
.lake-selection .suggestions .highlight {
  font-weight: bold;
}
</style>