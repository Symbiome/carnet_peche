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
  <div class="pane my-trips-list">
    <div v-if="!loading && trips.length > 0"
         class="pane-content"
         v-on:scroll="scrolled"
         id="scroll-container">
      <!-- File de synchronisation (#53) : les sorties locales sont regroupées
           sous un en-tête qui en donne le nombre, pour que le pêcheur sache ce
           qui n'est pas encore parti au serveur. -->
      <div v-if="pendingTrips().length > 0" class="sync-queue">
        <div class="sync-queue-header">
          <div class="sync-queue-title">
            <i class="icon-send" />{{ pendingTitle() }}
          </div>
          <div class="sync-queue-hint" v-if="offline">
            Elles seront envoyées automatiquement au retour du réseau.
          </div>
          <button v-else
                  type="button"
                  class="sync-queue-button"
                  v-on:click="$emit('sync-now')">
            Synchroniser maintenant
          </button>
        </div>
        <div v-for="t in pendingTrips()" v-bind:key="t.id">
          <MyTripsItem v-bind:trip="t"
                       v-bind:checked="selectedTripIds.includes(t.id)"
                       v-on:selected="tripSelected(t.id)"
                       v-on:unselected="tripUnselected(t.id)"/>
        </div>
        <div v-if="syncedTrips().length > 0" class="synced-header">
          Sorties synchronisées
        </div>
      </div>
      <div v-for="t in syncedTrips()" v-bind:key="t.id">
        <MyTripsItem v-bind:trip="t"
                     v-bind:checked="selectedTripIds.includes(t.id)"
                     v-on:selected="tripSelected(t.id)"
                     v-on:unselected="tripUnselected(t.id)"/>
      </div>
      <div v-if="offline" class="offline-with-trips">
        <div class="top">
          <img src="/img/illustration_fish_wire.svg" alt="Pas de connexion"/>
          <span>Pas de connexion internet</span>
        </div>
        <div class="bottom">
          <span>Vous pouvez créer<br/>une sortie !</span>
          <i class="icon-triangle"></i>
        </div>
      </div>
      <div class="bottom-page-spacer"></div>
    </div>
    <div v-if="!loading && !offline && trips.length == 0" class="pane-content no-trips">
      <div class="top">
        <img src="/img/illustration_fish.svg" alt="Aucune sortie"/>
        <span v-if="hasSearchTerm">Aucune sortie de pêche trouvée</span>
        <span v-if="!hasSearchTerm">Aucune sortie de pêche</span>
      </div>
      <div class="bottom" v-if="noTripYet">
        <span>Commencez votre <br/>première sortie !</span>
        <i class="icon-triangle"></i>
      </div>
    </div>
    <div v-if="!loading && offline && trips.length == 0" class="pane-content no-trips offline">
      <div class="top">
        <img src="/img/illustration_fish_wire.svg" alt="Pas de connexion"/>
        <span>Pas de connexion internet</span>
      </div>
      <div class="bottom">
        <span>Vous pouvez créer<br/>une sortie !</span>
        <i class="icon-triangle"></i>
      </div>
    </div>
    <div v-if="loading" class="loading">
      <div class="spinner">&nbsp;</div>
    </div>
  </div>
</template>

<script lang="ts">

import MyTripsItem from '@/components/my-trips/MyTripsItem.vue';

import {TripLight} from '@/pojos/BackendPojos';

import { Component, Prop, Vue } from "vue-facing-decorator";
import throttle from "lodash/throttle";

@Component({
  emits: ["more-trips", "sync-now", "trip-selected", "trip-unselected"],
  components: {
    MyTripsItem
  }
})
export default class MyTripsList extends Vue {
  @Prop() trips!:TripLight[];
  @Prop() loading!:boolean;
  @Prop() offline!:boolean;
  @Prop() hasSearchTerm!:boolean;
  @Prop() noTripYet!:boolean;
  @Prop({ default: () => [] }) selectedTripIds!:string[];

  moreTripsTimer:any = undefined;

  mounted() {
    // On fait en sorte qu'il n'y ait pas plus d'un appel par seconde
    this.moreTripsTimer = throttle(this.askForMoreTrips, 1000);
  }

  updated() {
    // Force le chargement de résultats supplémentaires pour les grandes résolutions d'écrans,
    // où l'espace disponible est plus grand que celui requis pour afficher les 10 premiers résultas
    // et l'évènement scroll ne sera pas détecté
    const elem = document.getElementById('scroll-container');
    if (elem) {
      if (elem.scrollHeight == elem.offsetHeight) {
        this.moreTripsTimer();
      }
    }
  }

  scrolled() {
    const elem = document.getElementById('scroll-container');
    if (elem) {
      const delta = elem.scrollHeight - elem.scrollTop - elem.offsetHeight;
      // Quand on arrive à moins de 300px du bas on demande le chargement de la suite
      if (delta < 300) {
        this.moreTripsTimer();
      }
    }
  }

  /** Sorties locales pas encore poussées au serveur (badge « Non synchronisée »). */
  pendingTrips(): TripLight[] {
    return this.trips.filter((t: any) => t.pending);
  }

  syncedTrips(): TripLight[] {
    return this.trips.filter((t: any) => !t.pending);
  }

  pendingTitle(): string {
    const count = this.pendingTrips().length;
    const plural = count > 1 ? 's' : '';
    return `${count} sortie${plural} en attente de synchronisation`;
  }

  askForMoreTrips() {
    this.$emit('more-trips');
  }

  tripSelected(tripId:string) {
    this.$emit('trip-selected', tripId);
  }

  tripUnselected(tripId:string) {
    this.$emit('trip-unselected', tripId);
  }

}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style scoped lang="less">
.my-trips-list {

  .pane-content {
    padding-left: 0px;
    padding-right: 0px;
    border-top-left-radius: 30px;
    border-top-right-radius: 30px;
  }

  .sync-queue {
    .sync-queue-header {
      margin: @margin-small @margin-medium 0 @margin-medium;
      padding: @margin-small @margin-medium;
      border-left: 4px solid @accent-text;
      border-radius: 8px;
      background-color: @white-smoke;

      .sync-queue-title {
        display: flex;
        align-items: center;
        gap: @margin-x-small;
        font-weight: bold;
        color: @accent-text;
      }

      .sync-queue-hint {
        margin-top: @margin-x-small;
        font-size: @fontsize-small-paragraph;
        color: @pale-sky;
      }

      .sync-queue-button {
        margin-top: @margin-x-small;
        padding: 4px 12px;
        border: 1px solid @accent-text;
        border-radius: 16px;
        background: none;
        color: @accent-text;
        font-size: @fontsize-small-paragraph;
        cursor: pointer;
      }
    }

    .synced-header {
      margin: @margin-medium @margin-medium 0 @margin-medium;
      font-size: @fontsize-small-paragraph;
      font-weight: bold;
      color: @pale-sky;
    }
  }

  .no-trips {
    height: 100%;
    min-height: 60vh; // fallback if dvh is not supported
    min-height: 60dvh;

    display: flex;
    flex-direction: column;
    justify-content: space-between;

    .top {
      flex: auto;
      display: flex;
      flex-direction: column;
      justify-content: center;
      align-items: center;

      img {
        width: 40%;
      }

      span {
        font-size: @fontsize-span-big;
        line-height: calc(@fontsize-span-big + @line-height-padding-x-large);
        color: @pale-sky;
        text-align: center;
        margin-top: @vertical-margin-large;
      }
    }

    .bottom {
      flex: 1;
      padding-bottom: @margin-x-large;

      height: 176px;
      min-height: 100px;
      display: flex;
      flex-direction: column;
      justify-content: end;

      text-align: center;

      span {
        color: @accent-text;
        font-size: @fontsize-span-big;
        line-height: calc(@fontsize-span-big + @line-height-padding-x-large);
      }
      i {
        color: @accent-text;
        font-size: @fontsize-small-paragraph;
        margin-top: @vertical-margin-small;
      }
    }

    &.offline {
      .top {
        span {
         color: @carrot-orange;
        }
      }
    }

    @media(max-height:600px) {
      .top {
        img {
          width: 30%;
        }
        span {
          font-size: @fontsize-paragraph;
          line-height: calc(@fontsize-paragraph + @line-height-padding-large);
          margin-top: @vertical-margin-medium;
        }
      }

      .bottom {
        height: 146px;

        span {
          font-size: @fontsize-paragraph;
          line-height: calc(@fontsize-paragraph + @line-height-padding-large);
        }
        i {
          font-size: @fontsize-small-paragraph;
          margin-top: @vertical-margin-x-small;
        }
      }

    }


  }

  .offline-with-trips {

    margin-top: @vertical-margin-large;

    display: flex;
    flex-direction: column;
    justify-content: space-between;

    .top {
      flex: auto;
      display: flex;
      flex-direction: column;
      justify-content: center;
      align-items: center;

      img {
        width: 40%;
      }

      span {
        font-size: @fontsize-span-big;
        line-height: calc(@fontsize-span-big + @line-height-padding-x-large);
        color: @carrot-orange; 
        text-align: center;
        margin-top: @vertical-margin-large;
      }
    }

    .bottom {
      height: 176px;
      min-height: 100px;
      display: flex;
      flex-direction: column;
      justify-content: center;

      text-align: center;

      span {
        color: @accent-text;
        font-size: @fontsize-span-big;
        line-height: calc(@fontsize-span-big + @line-height-padding-x-large);
      }
      i {
        color: @accent-text;
        font-size: @fontsize-small-paragraph;
        margin-top: @vertical-margin-small;
      }
    }

    @media(max-height:730px) {
      .top {
        img {
          width: 30%;
        }
        span {
          font-size: @fontsize-paragraph;
          line-height: calc(@fontsize-paragraph + @line-height-padding-large);
          margin-top: @vertical-margin-medium;
        }
      }

      .bottom {
        height: 146px;

        span {
          font-size: @fontsize-paragraph;
          line-height: calc(@fontsize-paragraph + @line-height-padding-large);
        }
        i {
          font-size: @fontsize-small-paragraph;
          margin-top: @vertical-margin-x-small;
        }
      }

    }

    @media(max-height:650px) {
      .top {
        img {
          width: 30%;
        }
      }

      .bottom {
        height: 76px;
        min-height: 76px;
      }

    }

    @media(max-height:600px) {
      .top {
        img {
          width: 20%;
        }
      }
    }

  }


  .loading {

    height: 100%;

    display: flex;
    flex-direction: column;
    justify-content: center;
    align-items: center;

    @keyframes spin { 100% { -webkit-transform: rotate(360deg); transform:rotate(360deg); } }

    .spinner {
      height: 60px;
      width: 60px;
      border-radius: 50%;
      border-top: 3px solid @accent-text;
      border-left: 3px solid @accent-text;
      animation:spin 2s linear infinite;
    }

  }


  @media screen and (min-width: @desktop-min-width) {
    .pane-content {
      border-top-left-radius: 0px;
      border-top-right-radius: 0px;
    }

    .no-trips {
      flex-direction: column-reverse;

      .top {
        height: calc(100% - 200px);
        img {
          height: 50%;
          max-height: 500px;
        }
        span {
          font-size: @fontsize-span-big-desktop;
          line-height: calc(@fontsize-span-big-desktop + @line-height-padding-x-large);
        }
      }

      .bottom {
        height: fit-content;
        width: 283px;
        flex-direction: column-reverse;
        padding-bottom: 0;

        i {
          transform: rotate(180deg);
        }
      }

    }

  }

}

</style>
