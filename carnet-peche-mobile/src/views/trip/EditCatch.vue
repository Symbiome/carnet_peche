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
  <div class="edit-catch page-with-header-and-footer picture-background">
    <CarnetHeader />
    <div class="catch-picture keyboardSensitive hide-on-desktop">
      <!-- Show all gallery pics -->
      <PicturePreview v-if="allNonMeasurePictures.length" :key="allNonMeasurePictures[0].order"
        v-bind:src="allNonMeasurePictures[0].content" v-bind:deletable="modifiable" v-on:take-picture="takePicture"
        :otherPics="allNonMeasurePictures" :measurementPictureSrc="measurementPictureSrc" v-on:take-picure="takePicture"
        v-on:delete-picture="deletePicture" />
      <!-- Then measurement pic (if any) -->
      <PicturePreview v-if="measurementPictureSrc && !allNonMeasurePictures.length" v-bind:src="measurementPictureSrc"
        v-bind:deletable="modifiable" v-on:take-picture="takePicture" :otherPics="allNonMeasurePictures"
        :measurementPictureSrc="measurementPictureSrc" v-on:take-picure="takePicture"
        v-on:delete-picture="deletePicture" />
      <!-- Empty miniature picture for adding pictures -->
      <!-- Empty picture if no picture yet -->
      <PicturePreview
        v-else-if="!allNonMeasurePictures.length"
        :noPictureText="modifiable ? 'Appuyer pour ajouter une photo' : 'Aucune photo'"
        v-bind:deletable="false" v-on:take-picture="takePicture" />
    </div>
    <div class="edit-catch-page page">
      <div class="pane keyboardSensitive">
        <div class="pane-content rounded" v-if="ready">
          <h1>
            <BackButton class="hide-on-mobile" />
            Capture
          </h1>

          <span v-if="catchPositionError" class="position-error">
            <i class="icon-warning" />
            {{ catchPositionError }}
          </span>

          <div class="catch-picture-desktop-and-form">
            <div class="catch-picture-desktop hide-on-mobile">
              <!-- Show focused pic -->
              <PicturePreview class="pic-focused" v-bind:src="focusedPicSrc"
                :noPictureText="modifiable ? 'Appuyer pour ajouter une photo' : 'Aucune photo'"
                v-bind:deletable="focusedPicSrc != measurementPictureSrc"
                v-on:take-picture="takePicture" v-on:delete-picture="deletePicture" :otherPics="allNonMeasurePictures"
                :measurementPictureSrc="measurementPictureSrc" />
              <div class="pic-miniatures-container">
                <!-- Show all gallery pics -->
                <PicturePreview :enableModal="false" v-for="pictureSrc in allNonMeasurePictures" :key="pictureSrc.order"
                  v-bind:src="pictureSrc.content" v-bind:deletable="false"
                  @picture-clicked="focusedPicSrc = pictureSrc.content" v-on:take-picture="takePicture" :class="{
  'pic-miniature': true,
  'pic-selected': pictureSrc.content == focusedPicSrc,
}" />
                <!-- Then measurement pic (if any) -->
                <PicturePreview :enableModal="false" v-if="measurementPictureSrc" :key="measurementPictureSrc"
                  v-bind:src="measurementPictureSrc" v-bind:deletable="false" v-on:take-picture="takePicture"
                  @picture-clicked="focusedPicSrc = measurementPictureSrc" :class="{
  'pic-miniature': true,
  'pic-selected': measurementPictureSrc == focusedPicSrc,
}" />
                <!-- Empty miniature picture for adding pictures -->
                <div class="pic-miniature picture-preview" v-if="focusedPicSrc &&
                  (allNonMeasurePictures.length < 4 ||
                    (!measurementPictureSrc &&
                      allNonMeasurePictures.length < 5))
                ">
                  <div class="picture add-pic-button">
                    <img src="/img/add-pic-to-gallery.svg" alt="Ajouter une photo" class="picture"
                      v-on:click="takePicture" />
                  </div>
                </div>
              </div>
            </div>
            <div class="edit-catch-form">
              <div :class="{
                'two-columns-row-on-desktop': aCatch.speciesId == '__other__',
              }">
                <SpeciesCombobox name="species" label="Espèce" v-bind:options="allSpeciesWithAliases"
                  pinned-option-id="__other__" v-model="aCatch.speciesId" v-bind:error="speciesIdError"
                  v-bind:readonly="!modifiable" />
                <FormInput name="otherSpecies" label="Si autre" type="text" placeholder="Renseigner l’espèce"
                  v-model="aCatch.otherSpecies" v-bind:error="otherSpeciesError" v-bind:readonly="!modifiable"
                  v-if="aCatch.speciesId == '__other__'" />
              </div>
              <div>
                <FormSelect name="certainty" label="Certitude d'identification"
                  v-bind:options="certaintyOptions" v-model="aCatch.certainty" v-bind:readonly="!modifiable" />
                <div class="certainty-hint" v-if="shouldSuggestPictureForCertainty">
                  <i class="icon-info" />
                  <span>
                    Une photo aidera un expert à confirmer l'identification de
                    cette prise.
                  </span>
                </div>
              </div>
              <div>
                <FormInput name="quantity" label="Nombre de prises" type="number" :min="1"
                  placeholder="1" v-model="aCatch.quantity" v-bind:error="quantityError" @badInput="badNumberInputs.quantity = $event"
                  v-bind:readonly="!modifiable" />
              </div>

              <FormToggle v-if="isLot" :label="lotSizeToggleLabel"
                v-model="lotSizeClassEnabled" v-bind:readonly="!modifiable" />

              <FormSelect v-if="useLotSizeClass" name="lotSizeClass"
                label="Classe de taille" v-bind:options="lotSizeClassOptions"
                v-model="selectedLotSizeClass" v-bind:error="lotSizeClassError"
                v-bind:readonly="!modifiable" />

              <div v-else-if="useLotSizeRange" class="two-columns-row-on-desktop">
                <FormInput name="lotMinSize" label="Taille du plus petit en cm" type="number" :min="1"
                  placeholder="Ex. 18" v-model="aCatch.lotMinSize" v-bind:error="lotMinSizeError"
                  @badInput="badNumberInputs.lotMinSize = $event" v-bind:readonly="!modifiable" />
                <FormInput name="lotMaxSize" label="Taille du plus grand en cm" type="number" :min="1"
                  placeholder="Ex. 28" v-model="aCatch.lotMaxSize" v-bind:error="lotMaxSizeError"
                  @badInput="badNumberInputs.lotMaxSize = $event" v-bind:readonly="!modifiable" />
              </div>

              <FormInput v-else name="size" :label="sizeLabel" type="number" :min="1"
                placeholder="Entrez une taille en centimètres" v-model="aCatch.size" v-bind:error="sizeError" @badInput="badNumberInputs.size = $event"
                v-bind:readonly="!modifiable" />

              <div class="two-columns-row-on-desktop">
                <div class="multiple-catchs-info" v-if="multipleCatchsAllowed">
                  <i class="icon-info" />
                  <span>
                    Indiquez le poids total de vos captures si vous en avez
                    plusieurs pour cette espèce
                  </span>
                </div>
                <FormInput v-if="aCatch.weight || (settings && settings.promptWeight)" name="weight"
                  :label="isLot ? 'Poids total en g (optionnel)' : 'Poids en g (optionnel)'" type="number" :min="1" placeholder="Entrez un poids en grammes"
                  v-model="aCatch.weight" v-bind:error="weightError" @badInput="badNumberInputs.weight = $event" v-bind:warning="weightWarning"
                  v-bind:readonly="!modifiable" />
                <FormYesNo name="keep" v-bind:label="tripMode == 'Live'
                  ? 'Conservez-vous ce poisson ?'
                  : 'Avez-vous conservé ce poisson ?'
                  " v-model="aCatch.keep" v-bind:error="keepError" v-bind:readonly="!modifiable" />
              </div>
              <div class="two-columns-row-on-desktop">
                <!-- AThimel 27/02/2020 On désactive la saisie de l'état du poisson relâché. Cf cocoo n°9 -->
                <!--FormSelect name="releaseState"
                            label="État du poisson relâché"
                            v-bind:options="allReleasedFishStates"
                            v-model="aCatch.releasedStateId"
                            v-bind:error="releasedStateIdError"
                            v-bind:readonly="!modifiable"/-->
                <FormSelect name="technique" label="Technique de pêche" v-bind:options="allTechniques"
                  v-model="aCatch.techniqueId" v-bind:error="techniqueIdError" v-bind:readonly="!modifiable" />
                <FormInput v-if="multiDayTrip" name="caughtOn" label="Date de la capture" type="date"
                  v-model="caughtOn" v-bind:readonly="!modifiable" />
                <FormInput name="caughtAt" label="Heure de la capture (optionnelle)" type="time" v-model="caughtAt"
                  v-bind:error="caughtAtError" v-bind:readonly="!modifiable" />
              </div>
              <div>
                <FormTextarea name="description" label="Observation (optionnelle)"
                  placeholder="Écrivez une description, une observation, une remarque à propos de votre capture"
                  v-model="aCatch.description" v-bind:readonly="!modifiable" />
              </div>
              <FormToggle v-if="showSampleToggle" label="Prélèvement (optionnel)" v-model="withSample"
                v-bind:readonly="!modifiable" />
              <div class="sample two-columns-row-on-desktop" v-if="withSample">
                <div class="info" v-if="samplesDocumentationUrl && scaleSamplingEnabled">
                  Pour pouvoir effectuer des prélèvements, vous devez vous munir
                  d'un kit dans un des points de collecte :
                  <a :href="samplesDocumentationUrl" target="_blank">consulter la liste</a>
                </div>

                <div class="sample-id-container">
                  <div class="description">
                    Numéro d'échantillon à reporter :
                  </div>
                  <div v-if="!sampleIdReady" class="spinner">&nbsp;</div>
                  <div class="sample-id" v-if="sampleIdReady">
                    {{ aCatch.sampleId }}
                  </div>
                </div>
              </div>

              <div class="location" v-show="!watchingGPS">
                <div class="empty" v-if="!gpsLocation">
                  <i class="icon icon-warning"></i> Aucune position enregistrée
                  pour cette prise
                  <button v-if="modifiable" class="button" @click="initMarkerPosition">Renseigner une position</button>
                </div>
                <div class="map" v-if="gpsLocation">
                  <MapLibrePositionMap :lat="gpsLocation.lat" :lng="gpsLocation.lng"
                    :editable="modifiable" :click-to-place="modifiable" :zoom="11"
                    @position="markerDrag" />
                </div>
              </div>

              <div class="buttons-bar hide-on-mobile">
                <div class="button button-primary" v-if="modifiable">
                  <button v-on:click="validateClicked">
                    <i class="icon-fish" />
                    {{ inCreation ? "Valider" : "Enregistrer" }}
                  </button>
                </div>
                <div class="button button-secondary" v-if="inCreation">
                  <button v-on:click="cancel">Annuler</button>
                </div>
                <div class="button button-danger" v-if="!inCreation && modifiable">
                  <button v-on:click="deleteCatch">
                    <i class="icon-delete" /> Supprimer
                  </button>
                </div>
              </div>
            </div>
            <!-- edit-catch-form -->
          </div>
          <!-- catch-picture-desktop-and-form -->

          <div class="bottom-page-spacer keyboardSensitive"></div>
        </div>
      </div>
    </div>
    <PictureSourceChoice :visible="requestNewPicture" @close="requestNewPicture = false" @pictureTaken="pictureTaken"
      :directlyOpenGaleryInWebMode="true" />
    <CarnetFooter v-if="ready && modifiable" v-bind:button-text="inCreation ? 'Valider' : 'Enregistrer'"
      button-icon="icon-fish" v-on:buttonClicked="validateClicked" v-on:deleteClicked="deleteCatch"
      v-bind:shortcuts="'back,' + middleShortcut + ',' + rightShortcut" />
    <CarnetFooter v-if="ready && !modifiable" shortcuts="back,spacer,blank" />
  </div>
</template>

<script lang="ts">
import {
  TripBean,
  CatchBean,
  Technique,
  SpeciesWithAlias,
  TripMode
} from "@/pojos/BackendPojos";
import CatchSummary from "@/pojos/CatchSummary";

import PicturesService from "@/services/PicturesService";
import TripsService from "@/services/TripsService";
import { SpeciesWithAliasAndTechnique } from "@/services/ReferentialService";
import ReferentialService from "@/services/ReferentialService";
import Helpers from "@/services/Helpers";
import TripDates, { TripPeriodFields } from "@/services/TripDates";
import GeolocationService from "@/services/GeolocationService";

import { UserSettings } from "@/pojos/BackendPojos";
import PictureContentWithOrder from "@/pojos/PictureContentWithOrder";
import ProfileService from "@/services/ProfileService";

import CarnetHeader from "@/components/layout/CarnetHeader.vue";
import PictureSourceChoice from "@/components/trip/PictureSourceChoice.vue";
import BackButton from "@/components/common/BackButton.vue";
import FormSelect from "@/components/common/FormSelect.vue";
import SpeciesCombobox from "@/components/common/SpeciesCombobox.vue";
import FormToggle from "@/components/common/FormToggle.vue";
import FormInput from "@/components/common/FormInput.vue";
import FormYesNo from "@/components/common/FormYesNo.vue";
import FormTextarea from "@/components/common/FormTextarea.vue";
import PicturePreview from "@/components/trip/PicturePreview.vue";
import CarnetFooter from "@/components/layout/CarnetFooter.vue";

import { Component, Prop, Vue, Watch } from "vue-facing-decorator";
import orderBy from "lodash/orderBy";
import EventBus from "@/services/EventBus";
import { RouterUtils } from "@/router/RouterUtils";

import Constants from "../../services/Constants";
import DocumentationService from "@/services/DocumentationService";
import ScaleSampling from "@/services/ScaleSampling";

import MapLibrePositionMap from "@/components/common/MapLibrePositionMap.vue";

/** Résultat du contrôle d'un champ (#308) : obligatoire manquant, valeur incorrecte, ou valide. */
type FieldCheck = "missing" | "invalid" | null;

@Component({
  components: {
    CarnetHeader,
    BackButton,
    FormInput,
    FormYesNo,
    FormTextarea,
    FormSelect,
    SpeciesCombobox,
    FormToggle,
    PicturePreview,
    MapLibrePositionMap,
    PictureSourceChoice,
    CarnetFooter,
  },
})
export default class EditCatchView extends Vue {
  @Prop() tripId!: string;
  @Prop() catchId!: string;

  settings: UserSettings | null = null;

  // On est obligés de gérer un flag de ce genre, sinon les FormSelect
  // sont créés à vide et ne sélectionnent pas les bonnes valeurs
  ready: boolean = false;

  tripDate?: Date;
  tripPeriod: TripPeriodFields = {};
  multiDayTrip: boolean = false;
  lakeId: string = "";
  tripMode: TripMode = "Live";
  tripSpeciesIds: string[] = [];
  tripTechniqueIds: string[] = [];
  tripOtherSpecies: string = "";
  aCatch: CatchSummary = { id: "" };

  allNonMeasurePictures: PictureContentWithOrder[] = [];
  measurementPictureSrc: string = "";
  focusedPicSrc: string = "";
  // Pictures that have just been taken and hence should be saved in local DB when validating
  newTakenPictures: PictureContentWithOrder[] = [];
  // Picture that should be deleted at next save
  picturesToDelete: PictureContentWithOrder[] = [];

  caughtAt: string = "";
  caughtOn: string = "";
  caughtAtError: string = "";

  defaultSizeLabel: string = "Taille en cm";
  sizeLabel: string = this.defaultSizeLabel;
  multipleCatchsAllowed: boolean = false;

  catchPositionError: string = "";
  speciesIdError: string = "";
  otherSpeciesError: string = "";
  sizeError: string = "";
  weightError: string = "";
  quantityError: string = "";
  // Champs numériques contenant un texte que le navigateur ne sait pas lire : ils
  // ne sont pas vides, c'est une erreur de saisie et non un champ manquant.
  badNumberInputs: { [field: string]: boolean } = {};
  lotSizeClassEnabled: boolean = false;
  lotSizeClassError: string = "";
  lotMinSizeError: string = "";
  lotMaxSizeError: string = "";
  // Maillage et taille maximale de l'espèce sur le milieu (#196) : bornes des
  // classes de taille proposées pour un lot. Maillage absent (non défini par
  // l'administrateur, ou hors-ligne) → pas de classe de taille.
  meshSize: number | null = null;
  speciesMaxSize: number = 1000;
  private sizeLimitsSeq: number = 0;
  keepError: string = "";
  releasedStateIdError: string = "";
  techniqueIdError: string = "";

  modifiable: boolean = true;
  inCreation: boolean = true;
  inTripCreation: boolean = true;
  middleShortcut: string = "";
  rightShortcut: string = "delete";

  allSpeciesWithAliases: SpeciesWithAlias[] = [];
  allTechniques: Technique[] = [];
  // Certitude d'identification (#87) : le pêcheur signale une identification incertaine,
  // revue ensuite par un opérateur dans la file "Prises à valider".
  certaintyOptions = [
    { id: "CERTAIN", name: "Certain" },
    { id: "PROBABLE", name: "Probable" },
    { id: "UNCERTAIN", name: "Incertain" },
  ];
  // allReleasedFishStates:ReleasedFishState[] = [];

  withSample: boolean = false;
  samplesDocumentationUrl: string = "";
  sampleIdReady: boolean = false;
  authorizedSampleSpeciesIds: string[] = [];
  scaleSamplingEnabled: boolean = ScaleSampling.isEnabled();

  gpsLocation: { lat: number; lng: number } | null = null;

  requestNewPicture = false;

  lastUsedPicOrder = 0;
  watchingGPS = false;

  created() {
    TripsService.getTripAndCatch(
      this.tripId,
      this.catchId,
      this.tripAndCatchLoaded
    );
    this.inCreation = this.catchId == Constants.NEW_CATCH_ID;
    this.loadSettings();
  }

  mounted() {
    this.samplesDocumentationUrl =
      DocumentationService.getSamplesDocumentationUrl();
  }

  loadSettings() {
    ProfileService.getSettings().then(this.settingsLoaded);
  }

  settingsLoaded(settings: UserSettings) {
    this.settings = settings;
  }

  async tripAndCatchLoaded(someTrip: TripBean, someCatch: CatchSummary) {
    this.lakeId = someTrip.lakeId;
    this.tripDate = someTrip.date;
    this.tripPeriod = {
      date: someTrip.date,
      startedAt: someTrip.startedAt,
      endDate: (someTrip as any).endDate,
      finishedAt: someTrip.finishedAt,
      pauses: (someTrip as any).pauses,
    };
    // Sortie de plusieurs jours (#237) : la capture se saisit avec sa date et son heure.
    this.multiDayTrip = TripDates.isMultiDay(this.tripPeriod);
    this.tripSpeciesIds = someTrip.speciesIds;
    this.tripTechniqueIds = someTrip.techniqueIds || [];
    this.tripOtherSpecies = someTrip.otherSpecies;
    if (!someCatch.speciesId && someCatch.otherSpecies) {
      someCatch.speciesId = "__other__";
    }
    this.inTripCreation = !someTrip.createdOn;
    this.middleShortcut = this.inTripCreation ? "step-3-4" : "spacer";
    this.modifiable = this.inTripCreation || !!someTrip.modifiableUntil;
    this.tripMode = someTrip.mode;
    this.aCatch = someCatch;

    if (!this.aCatch.quantity) {
      this.aCatch.quantity = 1;
    }
    this.lotSizeClassEnabled = !!this.aCatch.lotMinSize || !!this.aCatch.lotMaxSize;

    if (!this.aCatch.certainty) {
      this.aCatch.certainty = "CERTAIN";
    }

    if (this.aCatch.automaticMeasure && !this.aCatch.size) {
      this.aCatch.size = this.aCatch.automaticMeasure;
    }

    const caughtMoment = TripDates.catchMoment(this.tripPeriod, someCatch);
    this.caughtOn = someCatch.caughtOn
      || (caughtMoment ? caughtMoment.format("YYYY-MM-DD") : "")
      || (someTrip.date ? TripDates.toIsoDate(someTrip.date) : "");
    if (someCatch.caughtAt) {
      this.caughtAt = Helpers.truncateTimeToMinutes(someCatch.caughtAt);

      if (this.inCreation && this.inTripCreation && this.tripMode == "Live" && caughtMoment) {
        const seconds: number = caughtMoment.diff(TripDates.begin(this.tripPeriod), "seconds");
        this.rightShortcut = "timer-" + seconds;
      }
    }

    if (someCatch.sampleId) {
      this.sampleIdReady = true;
      this.withSample = true;
    }

    ReferentialService.getSpeciesAndTechniques().then(
      this.referentialLoaded
    );

    if (this.inCreation && this.inTripCreation && this.tripMode == "Live") {
      GeolocationService.checkWatchAndGetPositionUntilTimeout().then(
        (position) => {
          this.watchingGPS = true;
          this.gpsLocation = { lat: position.coords.latitude, lng: position.coords.longitude };
          console.info(
            `Coordonnées de capture : ${this.aCatch.latitude},${this.aCatch.longitude}`
          );
        },
        (e) => {
          console.error(
            "Error while geting location from geolocation service",
            JSON.stringify(e)
          );
          if (JSON.stringify(e).indexOf("location unavailable") != -1) {
            this.catchPositionError =
              "La position n'est pas activée, la capture ne sera pas geolocalisée";
            if (!GeolocationService.notifiedPositionDisabled) {
              GeolocationService.notifiedPositionDisabled = true;
              Helpers.alert(
                "Vous devez activer la localisation de l'appareil pour que Carnet de pêche puisse acquérir votre position",
                "La position n'est pas activée"
              );
            }
          } else if (JSON.stringify(e).indexOf("User denied") != -1) {
            this.catchPositionError =
              "Partage de position refusé, la capture ne sera pas geolocalisée";
          }
        }
      );
    }

    if (!this.inCreation && this.aCatch.latitude && this.aCatch.longitude) {
      this.gpsLocation = { lat: this.aCatch.latitude, lng: this.aCatch.longitude };
    }

    // Get pictures stored locally (not yet synchronized)
    const localPics = await PicturesService.getPicturesFromLocalDB(
      someCatch.id
    );
    if (localPics.length) {
      this.focusedPicSrc = localPics[0].content;
    }
    this.allNonMeasurePictures = localPics.filter(
      (pic) => !pic.isMeasurementPicture
    );
    const potentialMeasurePic = localPics.filter(
      (pic) => pic.isMeasurementPicture
    );
    if (potentialMeasurePic.length) {
      this.measurementPictureSrc = potentialMeasurePic[0].content;
    }

    // Get server pictures that have been deleted since last sync (and hence should not be displayed)
    const toDeletePics = await PicturesService.getAboutToBeDeletedPictures(
      someCatch.id
    );
    const toDeletePicsOrders = toDeletePics.map((pic) => pic.order);

    // Get server gallery pics (reconstructed through the "orders" field)
    this.aCatch.pictureOrders?.forEach((order) => {
      // Make sure picture has not been deleted locally
      if (!toDeletePicsOrders.includes(order)) {
        const pictureFromServer: PictureContentWithOrder = {
          order: order,
          isMeasurementPicture: false,
          content: Constants.apiUrl(
            `/v1/pictures/${this.aCatch.id}/preview/${order}`
          ),
        };
        this.allNonMeasurePictures.push(pictureFromServer);

        if (!this.focusedPicSrc) {
          this.focusedPicSrc = pictureFromServer.content;
        }
      }
    });

    // Finally get measurement pic (if any)
    if (this.aCatch.hasMeasurementPicture) {
      // Ignore server measurement pic if we have a local one
      if (!this.measurementPictureSrc) {
        this.measurementPictureSrc = Constants.apiUrl(
          `/v1/pictures/measure/${this.aCatch.id}/preview`
        );

        if (!this.focusedPicSrc) {
          this.focusedPicSrc = this.measurementPictureSrc;
        }
      }
    }
  }

  embedAlias(s: SpeciesWithAlias): SpeciesWithAlias {
    const result: SpeciesWithAlias = {
      id: s.id,
      name: s.alias ? `${s.alias} (${s.name})` : s.name,
      scientificName: s.scientificName,
      builtIn: s.builtIn,
      mandatorySize: s.mandatorySize,
      mandatoryReport: s.mandatoryReport,
      reportLink: s.reportLink,
      archived: s.archived,
      authorizedSample: s.authorizedSample,
      minSize: 0,
      maxSize: 1000
    };
    return result;
  }

  referentialLoaded(data: SpeciesWithAliasAndTechnique) {
    data.species.forEach((s) => {
      // Espèce archivée (#202) : plus proposée, sauf si c'est celle de la capture.
      if (s.archived && this.aCatch.speciesId != s.id) {
        return;
      }
      if (
          (s.present || ((localStorage.getItem("manual-species")?.indexOf(s.id) ?? -1) > -1)) && (
          s.builtIn || // Espèce de base
          this.aCatch.speciesId == s.id || // Espèce custom sélectionnée pour la capture
          this.tripSpeciesIds.indexOf(s.id) != -1 // Espèce custom sélectionnée pour la sortie
        )
      ) {
        const speciesWithAlias: SpeciesWithAlias = this.embedAlias(s);
        this.allSpeciesWithAliases.push(speciesWithAlias);
        if (s.authorizedSample) {
          this.authorizedSampleSpeciesIds.push(s.id);
        }
      }
    });
    // Espèce custom sélectionnée pour la sortie mais pas encore synchro
    if (this.tripOtherSpecies) {
      this.tripOtherSpecies.split(",").forEach((name) => {
        const customSpecies: SpeciesWithAlias = {
          id: name,
          name: name,
          builtIn: false,
          mandatorySize: false,
          mandatoryReport: false,
          archived: false,
          authorizedSample: false,
          minSize: 0,
          maxSize: 1000,
        };
        this.allSpeciesWithAliases.push(customSpecies);
      });
    }
    this.allSpeciesWithAliases = orderBy(
      this.allSpeciesWithAliases,
      "name"
    );
    this.allSpeciesWithAliases.push({
      id: "__other__",
      name: "Autre ...",
      builtIn: false,
      mandatorySize: false,
      mandatoryReport: false,
      archived: false,
      authorizedSample: false,
      minSize: 0,
      maxSize: 1000
    });
    // Techniques déclarées pour la sortie en tête de liste (#411), le reste dans l'ordre du référentiel
    const tripTechniqueIds = new Set(this.tripTechniqueIds);
    data.techniques
      .filter((t) => !t.archived || t.id == this.aCatch.techniqueId)
      .sort((a, b) => Number(tripTechniqueIds.has(b.id)) - Number(tripTechniqueIds.has(a.id)))
      .forEach((t) => this.allTechniques.push(t));
    // data.states.forEach((s) => this.allReleasedFishStates.push(s));
    this.ready = true;

    // On déclenche l'ouverture de l'APN dès le début de la capture
    if (this.inCreation) {
      // Comportement supprimé suite aux retours des pêcheurs
      // Décommenter ceci pour réactiver : this.takePicture();
    }
  }

  get showSampleToggle(): boolean {
    const speciesId = this.aCatch.speciesId;
    return ScaleSampling.showSampleToggle(
      this.scaleSamplingEnabled,
      this.withSample,
      !!(this.settings && this.settings.promptSamples),
      !!speciesId && this.authorizedSampleSpeciesIds.indexOf(speciesId) != -1
    );
  }

  // Une photo aide l'opérateur/expert à trancher sur une identification non
  // certaine (#87, file "Prises à valider") : on le rappelle au pêcheur tant
  // qu'aucune photo (galerie ou mesure) n'a encore été prise.
  get shouldSuggestPictureForCertainty(): boolean {
    return (
      !!this.aCatch.certainty &&
      this.aCatch.certainty !== "CERTAIN" &&
      !this.allNonMeasurePictures.length &&
      !this.measurementPictureSrc
    );
  }

  /** Contrôle de la taille exacte. */
  validateSize(): FieldCheck {
    const mandatorySize = this.isMandatorySize(this.aCatch.speciesId);
    this.sizeError = "";
    if (this.badNumberInputs.size) {
      this.sizeError = "La taille doit être un nombre entier";
      return "invalid";
    }
    if (mandatorySize && !this.aCatch.size) {
      this.sizeError = "Taille obligatoire";
      return "missing";
    }
    if (!this.aCatch.size) {
      return null;
    }
    if (this.aCatch.size <= 0) {
      this.sizeError = "La taille doit être strictement positive";
      return "invalid";
    }
    if (this.aCatch.size != Math.floor(this.aCatch.size)) {
      this.sizeError = "La taille doit être un nombre entier";
      return "invalid";
    }
    // On force pour stocker uniquement la valeur tronquée
    this.aCatch.size = Math.floor(this.aCatch.size);
    return null;
  }

  /** Classe de taille choisie parmi celles du maillage (#196). */
  validateMeshSizeClass(): FieldCheck {
    this.lotSizeClassError = this.selectedLotSizeClass ? "" : "Classe de taille obligatoire";
    return this.lotSizeClassError ? "missing" : null;
  }

  get lotSizeClassOptions(): { id: string; name: string }[] {
    const classes = this.meshSize ? Helpers.sizeClasses(this.meshSize, this.speciesMaxSize) : [];
    const current = this.selectedLotSizeClass;
    // Lot saisi avant le maillage actuel : sa classe reste proposée pour ne
    // pas la perdre en réouvrant la capture.
    if (current && !classes.some((c) => `${c.min}-${c.max}` === current)) {
      classes.push({ min: this.aCatch.lotMinSize as number, max: this.aCatch.lotMaxSize as number });
    }
    return classes.map((c) => ({ id: `${c.min}-${c.max}`, name: `${c.min} – ${c.max} cm` }));
  }

  get selectedLotSizeClass(): string {
    const { lotMinSize, lotMaxSize } = this.aCatch;
    return lotMinSize != null && lotMaxSize != null ? `${lotMinSize}-${lotMaxSize}` : "";
  }

  set selectedLotSizeClass(value: string) {
    const [min, max] = (value || "").split("-").map(Number);
    this.aCatch.lotMinSize = value ? min : undefined;
    this.aCatch.lotMaxSize = value ? max : undefined;
  }

  /** Charge maillage et taille maximale de l'espèce sur le milieu de la sortie (#196). */
  async loadSizeLimits(speciesId?: string) {
    const seq = ++this.sizeLimitsSeq;
    let meshSize: number | null = null;
    if (speciesId && this.lakeId && speciesId != "__other__") {
      try {
        meshSize = (await ReferentialService.getAuthorizedSampleMeshSize(this.lakeId, speciesId)) || null;
      } catch (e) {
        console.error("Maillage indisponible, pas de classe de taille proposée", e);
      }
    }
    const maxSize = await this.getMaxSize(this.lakeId, speciesId);
    if (seq === this.sizeLimitsSeq) {
      this.meshSize = meshSize;
      this.speciesMaxSize = maxSize;
      this.lotSizeClassError = "";
    }
  }

  get isLot(): boolean {
    return !!this.aCatch.quantity && this.aCatch.quantity > 1;
  }

  // Classe de taille d'un lot (#196) : remplace la taille exacte, ex. « 10 truites de 40 à 50 cm ».
  get useLotSizeClass(): boolean {
    return this.isLot && this.lotSizeClassEnabled && this.hasLotSizeClasses;
  }

  // Classes proposées seulement si l'administrateur a défini un maillage ; la classe
  // d'un lot déjà saisi reste alors proposée (cf. lotSizeClassOptions).
  get hasLotSizeClasses(): boolean {
    return !!this.meshSize;
  }

  // Lot sans maillage (#377) : taille du plus petit et du plus grand poisson, saisies librement.
  get useLotSizeRange(): boolean {
    return this.isLot && this.lotSizeClassEnabled && !this.hasLotSizeClasses;
  }

  get lotSizeToggleLabel(): string {
    return this.hasLotSizeClasses
      ? "Indiquer une classe de taille (min – max)"
      : "Indiquer la taille du plus petit et du plus grand poisson";
  }

  /** Fourchette de taille d'un lot (#377) : deux tailles entières, la plus petite d'abord. */
  validateLotSizeRange(): FieldCheck {
    const [minCheck, minError] = this.checkLotSizeBound("lotMinSize");
    const [maxCheck, maxError] = this.checkLotSizeBound("lotMaxSize");
    this.lotMinSizeError = minError;
    this.lotMaxSizeError = maxError;
    if (minCheck === "missing" || maxCheck === "missing") {
      return "missing";
    }
    if (minCheck || maxCheck) {
      return "invalid";
    }
    if ((this.aCatch.lotMinSize as number) > (this.aCatch.lotMaxSize as number)) {
      this.lotMaxSizeError = "La taille du plus grand doit être supérieure ou égale à celle du plus petit";
      return "invalid";
    }
    return null;
  }

  /**
   * Contrôle d'une borne de la fourchette de taille ; une borne correcte est
   * enregistrée comme nombre entier.
   */
  checkLotSizeBound(field: "lotMinSize" | "lotMaxSize"): [FieldCheck, string] {
    const raw = this.aCatch[field] as unknown;
    if (this.badNumberInputs[field]) {
      return ["invalid", "La taille doit être un nombre entier"];
    }
    if (raw === undefined || raw === null || raw === "") {
      return ["missing", "Taille obligatoire"];
    }
    const value = Number(raw);
    if (!Number.isInteger(value)) {
      return ["invalid", "La taille doit être un nombre entier"];
    }
    if (value <= 0) {
      return ["invalid", "La taille doit être strictement positive"];
    }
    this.aCatch[field] = value;
    return [null, ""];
  }

  isMandatorySize(speciesId?: string): boolean {
    let result = true;
    if (speciesId) {
      this.allSpeciesWithAliases.forEach((s: SpeciesWithAlias) => {
        if (s.id == speciesId && s.mandatorySize === false) {
          result = false;
        }
      });
    }
    return result;
  }

  async getMaxSize(lakeId: string, speciesId?: string): Promise<number> {
    let result = 1000;
    if (!speciesId) {
      return result;
    }
    // Contrôle non bloquant : hors ligne et sans référentiel en cache, on
    // conserve la borne permissive par défaut plutôt que de laisser rejeter
    // la promesse — sinon `validateClicked` s'interrompait et la capture ne
    // pouvait plus être enregistrée, sans aucun message pour l'utilisateur.
    try {
      result = await ReferentialService.getAuthorizedSampleMaxSize(lakeId, speciesId);
    } catch (e) {
      console.error(
        "Taille maximale autorisée indisponible, contrôle de taille maximale ignoré",
        e
      );
    }
    return result;
  }

  @Watch("aCatch.speciesId")
  speciesChanged(newValue: string, _oldValue: string) {
    this.loadSizeLimits(newValue);
    this.sizeLabel = this.defaultSizeLabel;
    this.multipleCatchsAllowed = false;
    if (newValue && this.isMandatorySize(newValue) === false) {
      this.sizeLabel = this.defaultSizeLabel + " (optionnelle)";
      this.multipleCatchsAllowed = true;
    }
  }

  async takePicture() {
    if (this.modifiable) {
      this.requestNewPicture = true;
    }
  }

  async deletePicture(pictureToDeleteSrc: string) {
    const isANonSavedPicture =
      this.newTakenPictures.filter((pic) => pic.content == pictureToDeleteSrc)
        .length > 0;
    if (!isANonSavedPicture) {
      // Add pic to list of pictures to delete on local storage / server
      this.picturesToDelete = this.picturesToDelete.concat(
        this.allNonMeasurePictures.filter(
          (pic) => pic.content == pictureToDeleteSrc
        )
      );
    } else {
      // Remove pic from pictures that are about to be stored in local storage
      this.newTakenPictures = this.newTakenPictures.filter(
        (pic) => pic.content != pictureToDeleteSrc
      );
    }

    // Filter currently displayed list
    this.allNonMeasurePictures = this.allNonMeasurePictures.filter(
      (pic) => pic.content != pictureToDeleteSrc
    );

    // Update focused pic
    if (this.focusedPicSrc == pictureToDeleteSrc) {
      if (this.allNonMeasurePictures.length) {
        this.focusedPicSrc = this.allNonMeasurePictures[0].content;
      } else if (this.measurementPictureSrc) {
        this.focusedPicSrc = this.measurementPictureSrc;
      } else {
        this.focusedPicSrc = "";
      }
    }
  }

  pictureTaken(pictureContent: string) {
    this.requestNewPicture = false;
    // First check that we do not already have the picture in the gallery
    let alreadyInGalery = false;
    this.allNonMeasurePictures.forEach((pic) => {
      alreadyInGalery = alreadyInGalery || pic.content == pictureContent;
    });
    if (!alreadyInGalery) {
      let  maxOrder = Math.max(
        this.lastUsedPicOrder,
        Math.max.apply(
          Math,
          this.allNonMeasurePictures.map(function (o) {
            return o.order;
          })
        )
      );
      maxOrder += 1;
      this.lastUsedPicOrder = maxOrder;
      const pictureInDb: PictureContentWithOrder = {
        order: maxOrder,
        content: pictureContent,
        isMeasurementPicture: false,
      };
      this.allNonMeasurePictures.unshift(pictureInDb);
      this.newTakenPictures.unshift(pictureInDb);
      this.focusedPicSrc = pictureInDb.content;
    } else {
      EventBus.emit(
        "toaster-error",
        "Cette photo est déjà dans votre gallerie"
      );
    }
  }

  @Watch("withSample")
  onWithSampleChanged(value: boolean, _oldValue: boolean) {
    if (value && !this.aCatch.sampleId && this.scaleSamplingEnabled) {
      TripsService.newSampleId().then(this.onNewSampleId);
    }
  }

  onNewSampleId(newSampleId: string) {
    this.aCatch.sampleId = newSampleId;
    this.sampleIdReady = true;
  }

  /** Espèce choisie dans la liste, ou saisie en texte libre pour « Autre ». */
  validateSpecies(): FieldCheck {
    this.speciesIdError = "";
    this.otherSpeciesError = "";
    if (this.aCatch.speciesId != "__other__") {
      this.speciesIdError = this.aCatch.speciesId ? "" : "Espèce obligatoire";
      return this.speciesIdError ? "missing" : null;
    }
    if (!this.aCatch.otherSpecies) {
      this.otherSpeciesError = "Espèce obligatoire";
      return "missing";
    }
    if (this.aCatch.otherSpecies.indexOf(",") != -1) {
      this.otherSpeciesError = "Vous ne pouvez pas spécifier plusieurs espèces ici";
      return "invalid";
    }
    return null;
  }

  /** Taille exacte, ou classe de taille si l'espèce est soumise au maillage (#196). */
  validateSizeOrSizeClass(): FieldCheck {
    if (this.useLotSizeClass) {
      this.aCatch.size = undefined;
      this.sizeError = "";
      return this.validateMeshSizeClass();
    }
    if (this.useLotSizeRange) {
      this.aCatch.size = undefined;
      this.sizeError = "";
      return this.validateLotSizeRange();
    }
    this.lotMinSizeError = "";
    this.lotMaxSizeError = "";
    this.aCatch.lotMinSize = undefined;
    this.aCatch.lotMaxSize = undefined;
    return this.validateSize();
  }

  /** Poids optionnel, entier strictement positif ; sa cohérence n'est qu'un avertissement (#308). */
  validateWeight(): FieldCheck {
    this.weightError = "";
    if (this.badNumberInputs.weight) {
      this.weightError = "Le poids doit être un nombre entier";
      return "invalid";
    }
    if (!this.aCatch.weight) {
      return null;
    }
    if (this.aCatch.weight <= 0) {
      this.weightError = "Le poids doit être strictement positif";
      return "invalid";
    }
    if (this.aCatch.weight != Math.floor(this.aCatch.weight)) {
      this.weightError = "Le poids doit être un nombre entier";
      return "invalid";
    }
    // On force pour stocker uniquement la valeur tronquée
    this.aCatch.weight = Math.floor(this.aCatch.weight);
    return null;
  }

  /** Poids incohérent avec la taille (#308) : averti sous le champ, sans bloquer l'enregistrement. */
  get weightWarning(): string {
    const size = Number(this.aCatch.size);
    const weight = Number(this.aCatch.weight);
    // Le poids d'un lot est un poids total : rien à comparer à la taille d'un poisson.
    if (this.isLot || !(size > 0) || !(weight > 0)) {
      return "";
    }
    return Helpers.isWeightConsistentWithSize(size, weight) ? "" : "Le poids n'est pas cohérent";
  }

  validateQuantity(): FieldCheck {
    if (this.badNumberInputs.quantity) {
      this.quantityError = "Le nombre de prises doit être un nombre entier";
      return "invalid";
    }
    if (!this.aCatch.quantity || this.aCatch.quantity < 1) {
      this.aCatch.quantity = 1;
    }
    if (this.aCatch.quantity != Math.floor(this.aCatch.quantity)) {
      this.quantityError = "Le nombre de prises doit être un nombre entier";
      return "invalid";
    }
    this.aCatch.quantity = Math.floor(this.aCatch.quantity);
    this.quantityError = "";
    return null;
  }

  validateKeepAndTechnique(): FieldCheck[] {
    const keepAnswered = this.aCatch.keep === true || this.aCatch.keep === false;
    this.keepError = keepAnswered ? "" : "Information obligatoire";
    this.releasedStateIdError = "";
    this.techniqueIdError = this.aCatch.techniqueId ? "" : "Technique de pêche obligatoire";
    return [this.keepError ? "missing" : null, this.techniqueIdError ? "missing" : null];
  }

  /** Heure (et jour, sortie de plusieurs jours #237) de la capture, dans la sortie. */
  validateCaughtAt(): FieldCheck {
    this.caughtAtError = "";
    if (!this.caughtAt || this.caughtAt.length == 0) {
      delete this.aCatch.caughtAt;
      delete this.aCatch.caughtOn;
      return null;
    }
    if (!TripDates.isValidTime(this.caughtAt)) {
      this.caughtAtError = Helpers.TIME_FORMAT_ERROR;
      return "invalid";
    }
    this.aCatch.caughtAt = this.caughtAt;
    // Sortie d'un jour : le jour se déduit de la sortie, jamais du jour de saisie.
    if (this.multiDayTrip && this.caughtOn) {
      this.aCatch.caughtOn = this.caughtOn;
    } else {
      delete this.aCatch.caughtOn;
    }
    if (!TripDates.isCatchWithinTrip(this.tripPeriod, this.aCatch)) {
      this.caughtAtError = TripDates.catchOutOfTripMessage(this.tripPeriod);
      return "invalid";
    }
    // Aucune capture pendant une pause de la sortie (#381).
    const pause = TripDates.pauseContaining(this.tripPeriod, this.aCatch);
    if (pause) {
      this.caughtAtError = TripDates.catchDuringPauseMessage(pause);
      return "invalid";
    }
    return null;
  }

  /**
   * Bandeau d'erreur selon la vraie cause (#308) : champ obligatoire manquant,
   * sinon heure hors de la sortie, sinon valeur incorrecte ; vide si tout est valide.
   */
  validationErrorMessage(checks: FieldCheck[]): string {
    if (checks.indexOf("missing") != -1) {
      return "Vous devez renseigner les champs obligatoires";
    }
    if (checks.indexOf("invalid") == -1) {
      return "";
    }
    return this.caughtAtError || "Certaines valeurs saisies sont incorrectes, vérifiez les champs en rouge";
  }

  async validateClicked() {
    // First make sure that the custom species enterred here is not an already available species
    this.checkExistingSpecie(this.allSpeciesWithAliases);
    const checks: FieldCheck[] = [
      this.validateSpecies(),
      this.validateSizeOrSizeClass(),
      this.validateWeight(),
      this.validateQuantity(),
      ...this.validateKeepAndTechnique(),
      this.validateCaughtAt(),
    ];
    const errorMessage = this.validationErrorMessage(checks);
    if (errorMessage) {
      EventBus.emit("toaster-error", errorMessage);
      return;
    }
    const aCatchBean: CatchBean = this.castToBean(this.aCatch);
    if (aCatchBean.speciesId == "__other__") {
      aCatchBean.speciesId = "";
    }
    aCatchBean.hasPicture =
      this.allNonMeasurePictures && this.allNonMeasurePictures.length > 0;
    if (!this.withSample) {
      aCatchBean.sampleId = "";
    }
    if (this.gpsLocation) {
      aCatchBean.latitude = this.gpsLocation.lat;
      aCatchBean.longitude = this.gpsLocation.lng;
    }
    if (!(await this.confirmSizeAboveMax())) {
      this.focusSizeField();
      return;
    }
    TripsService.saveCatch(this.tripId, aCatchBean, this.catchSaved);
  }

  /**
   * Taille exacte supérieure à la taille maximale admin (#229) : confirmation
   * plutôt qu'erreur bloquante ; `false` si le pêcheur choisit de corriger.
   */
  async confirmSizeAboveMax(): Promise<boolean> {
    if (this.useLotSizeClass || !this.aCatch.size) {
      return true;
    }
    const maxSize = await this.getMaxSize(this.lakeId, this.aCatch.speciesId);
    return Helpers.confirmSizeAboveMax(this.aCatch.size, maxSize);
  }

  focusSizeField() {
    this.$nextTick(() => {
      const sizeInput = document.getElementById("field-size") as HTMLInputElement | null;
      if (sizeInput) {
        sizeInput.focus();
      }
    });
  }

  castToBean(input: any): CatchBean {
    return input;
  }

  async catchSaved(catchId: string) {
    for (let i = 0; i < this.newTakenPictures.length; i++) {
      const picToSaveInLocalDb = this.newTakenPictures[i];
      await PicturesService.savePictureInLocalDB(
        catchId + picToSaveInLocalDb.order,
        catchId,
        picToSaveInLocalDb.content,
        picToSaveInLocalDb.isMeasurementPicture,
        picToSaveInLocalDb.order
      );
    }
    for (let j = 0; j < this.picturesToDelete.length; j++) {
      const pictureToDelete = this.picturesToDelete[j];
      await PicturesService.deletePicture(
        catchId + pictureToDelete.order,
        catchId,
        pictureToDelete.order
      );
    }
    await this.alertIfMandatoryReport();
    this.leavePage();
  }

  // #91 : après l'enregistrement, alerte si l'espèce saisie est soumise à
  // déclaration obligatoire (avec lien vers le formulaire officiel s'il existe).
  async alertIfMandatoryReport() {
    const species = this.allSpeciesWithAliases.find(
      (s) => s.id === this.aCatch.speciesId
    );
    if (species && species.mandatoryReport) {
      await Helpers.declareCatchAlert(species.reportLink);
    }
  }

  deleteCatch() {
    Helpers.confirm("Voulez-vous supprimer la capture ?").then(
      () => {
        TripsService.deleteCatch(this.tripId, this.catchId, this.leavePage);
      }
    );
  }

  cancel() {
    TripsService.deleteCatch(this.tripId, this.catchId, this.leavePage);
  }

  leavePage() {
    if (this.inTripCreation) {
      RouterUtils.pushRouteNoDuplicate(this.$router, {
        name: "trip-catchs",
        params: { id: this.tripId },
      });
    } else {
      RouterUtils.pushRouteNoDuplicate(this.$router, {
        name: "trip",
        params: { id: this.tripId },
      });
    }
  }

  checkExistingSpecie(existingSpecies: SpeciesWithAlias[]): void {
    if (this.aCatch.speciesId == "__other__") {
      // Search through existing species to see if the entered custom specie would match one of them
      let foundMatchingSpecie: SpeciesWithAlias | undefined = undefined;
      const customSpecie = this.lowerCaseAndRemovePlural(
        this.aCatch.otherSpecies
      );
      existingSpecies.forEach((existingSpecie) => {
        if (
          this.lowerCaseAndRemovePlural(existingSpecie.name) == customSpecie ||
          this.lowerCaseAndRemovePlural(existingSpecie.alias) == customSpecie
        ) {
          foundMatchingSpecie = existingSpecie;
        }
      });

      // If we found an existing specie matching custom name, let's use the existing specie
      if (foundMatchingSpecie) {
        this.aCatch.speciesId = (foundMatchingSpecie as SpeciesWithAlias)!.id;
        this.aCatch.otherSpecies = "";
      }
    }
  }

  lowerCaseAndRemovePlural(specieName: string | undefined): string {
    let lowerCaseAndPluralRemoved = specieName
      ? specieName
        .toLowerCase()
        .replace("s", "")
        .replace(" ", "")
        .replace("(", "")
        .replace(")", "")
      : "";
    lowerCaseAndPluralRemoved = lowerCaseAndPluralRemoved.replace(
      "chevaine",
      "chevesne"
    );
    return lowerCaseAndPluralRemoved;
  }

  async initMarkerPosition() {
    const lake = (await ReferentialService.getLakes()).filter(l => l.id === this.lakeId)
    if (lake.length > 0) {
      this.gpsLocation = { lat: lake[0].latitude, lng: lake[0].longitude }
    }
  }

  markerDrag(pos: { lat: number; lng: number }) {
    this.gpsLocation = pos;
  }
}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style lang="less">


.edit-catch {
  .edit-catch-form {
    padding-bottom: @margin-xx-large;
  }


  .catch-picture {
    height: calc(165px + env(safe-area-inset-top));
    width: 100%;
    position: absolute;
    top: env(safe-area-inset-top);
    background-color: @gainsboro;

    &.keyboardShowing {
      display: none;
    }
  }

  .pic-miniatures-container {
    display: flex;
    margin-top: 10px;
    column-gap: 10px;

    .pic-miniature {
      cursor: pointer;

      :hover {
        img {
          -webkit-transform: scale(1.05);
          -moz-transform: scale(1.05);
          -o-transform: scale(1.05);
          transform: scale(1.05);
        }
      }

      max-width: 137px;
      height: 90px;
      flex: 1 1 auto;

      &.pic-selected {
        border: 4px solid @accent-text;
        -webkit-transform: scale(1.05);
        -moz-transform: scale(1.05);
        -o-transform: scale(1.05);
        transform: scale(1.05);

        :hover {
          img {
            -webkit-transform: scale(1);
            -moz-transform: scale(1);
            -o-transform: scale(1);
            transform: scale(1);
          }
        }
      }
    }

    .add-pic-button {
      cursor: pointer;
      border: 2px solid @gainsboro;
      border-radius: 2px;

      img {
        object-fit: contain;
      }

      padding: 10px;
    }
  }

  .position-error {
    font-size: 14px;
    color: @carrot-orange;
    font-style: italic;
  }

  .info {
    font-style: italic;
    font-weight: 300;
    font-size: @fontsize-info;
    line-height: calc(@fontsize-info + @line-height-padding-medium);
    color: @pale-sky;
    text-align: center;
  }

  .multiple-catchs-info,
  .certainty-hint {
    width: 100%;
    display: flex;
    align-items: center;
    color: @carrot-orange;

    i {
      margin-right: @margin-small;
    }

    span {
      font-style: italic;
      font-weight: normal;
      font-size: @fontsize-info;
    }
  }

  .certainty-hint {
    margin-top: @vertical-margin-small;
  }

  .sample-id-container {
    width: 100%;
    display: flex;
    flex-direction: column;
    align-items: center;
    margin-top: @vertical-margin-medium;
    margin-bottom: @vertical-margin-medium;

    .description {
      font-size: @fontsize-header-paragraph;
      line-height: calc(@fontsize-header-paragraph + @line-height-padding-small );
      color: @text-strong;
      margin: @vertical-margin-small;
    }

    @keyframes spin {
      100% {
        -webkit-transform: rotate(360deg);
        transform: rotate(360deg);
      }
    }

    .spinner {
      height: 40px;
      width: 40px;
      border-radius: 50%;
      border-top: 3px solid @accent-text;
      border-left: 3px solid @accent-text;
      animation: spin 2s linear infinite;
    }

    .sample-id {
      font-family: monospace, sans-serif;
      font-size: @fontsize-span-big;
      background-color: @gainsboro;
      padding-left: @margin-small;
      padding-right: @margin-small;
      padding-top: @vertical-margin-xx-small;
      padding-bottom: @vertical-margin-xx-small;
      border: 1px solid @gunmetal;
      border-radius: 5px;
      width: fit-content;
    }
  }

  .location {
    font-size: 14px;
    padding-top: 30px;
    display: flex;
    flex-direction: column;
    align-items: center;

    .separator {
      height: 1px;
      border-top: 1px solid @very-light-grey;
      border-radius: 1px;
      width: 80%;
    }

    .empty {
      color: @warning-text;
      font-style: italic;
    }

    .map {
      width: 100%;
      height: 200px;
      // Petit écran : on borne la carte pour ne pas repousser le bouton
      // d'enregistrement (barre d'action) hors de la vue (#138). `svh` suit les
      // barres dynamiques du navigateur mobile, comme le reste des cartes (#97).
      max-height: 45vh;
      max-height: 45svh;
    }
  }





  @media screen and (min-width: @desktop-min-width) {
    &.picture-background .edit-catch-page {
      .pane {
        margin-top: unset;

        .pane-content {
          height: 100%;

          .catch-picture-desktop-and-form {
            display: flex;
            flex-direction: column;
          }
        }
      }
    }

    .catch-picture-desktop {
      width: 100%;
      height: 320px;

      .no-picture {
        border: 1px dashed @pale-sky;
        border-radius: 8px;
        height: 300px;
      }

      .pic-focused {
        height: 215px;
      }
    }

    .sample {
      &.two-columns-row-on-desktop {
        align-items: center;
      }

      .info {
        font-size: @fontsize-info-desktop;
        line-height: calc(@fontsize-info-desktop + @line-height-padding-medium);
      }

      .sample-id-container {
        margin-top: 0px;
        margin-bottom: 0px;
      }
    }
  }

  @media screen and (min-width: 1264px) {
    &.picture-background .edit-catch-page .pane .pane-content .catch-picture-desktop-and-form {
      flex-direction: row;
      justify-content: space-between;
    }

    .catch-picture-desktop {
      .no-picture {
        border: 1px dashed @pale-sky;
        border-radius: 8px;
        height: 100%;
      }

      .pic-focused {
        height: 100%;
      }
    }
  }

  @media screen and (min-width: 1264px) and (max-width: 1407px) {
    .catch-picture-desktop {
      width: 339px;
      height: 437px;
    }

    .edit-catch-form {
      width: calc(100% - 339px - @margin-large);
    }
  }

  @media screen and (min-width: 1408px) and (max-width: 1599px) {
    .catch-picture-desktop {
      width: 424px;
      height: 547px;
    }

    .edit-catch-form {
      width: calc(100% - 424px - @margin-large);
    }
  }

  @media screen and (min-width: 1600px) {
    .catch-picture-desktop {
      width: 530px;
      height: 684px;
    }

    .edit-catch-form {
      width: calc(100% - 530px - @margin-large);
    }
  }
}
</style>
