<!--
  #%L
  Carnet de pêche :: Mobile
  %%
  Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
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
<!--
  Carte des captures du pêcheur (#33) : migration Leaflet → MapLibre. Les captures
  sont rendues via une source GeoJSON au-dessus des fonds IGN + réseau hydro
  (« nos layers »), un pin par lieu de pêche visible à tous les zooms (#136, pas
  de clustering). Le pin est coloré selon si la sortie a au moins une capture
  enregistrée ; un clic ouvre une infobulle avec un accès à la sortie.
  Le pêcheur choisit d'afficher soit ses sessions (un pin par sortie, à son point
  de départ), soit ses prises (un pin par capture, à sa position).
  -->
<template>
    <div class="pane " v-if="visible">
        <span v-if="mapIsLoading" class="is-loading">
            <div class="loader" />
            Chargement de la carte...
        </span>
        <div class="map" v-if="validMarkers.length > 0">
            <div ref="mapContainer" class="mtm-container" />
            <BaseLayerToggle :baseLayer="baseLayer" @toggle="toggleBase" />
            <button
                type="button"
                class="mtm-recenter-btn"
                @click="recenterOnMarkers"
                title="Recadrer la vue sur toutes mes sorties"
            >
                <i class="icon-fishing" /> Mes sorties
            </button>
        </div>
        <div class="mtm-bottom-bar" v-if="validMarkers.length > 0">
            <div class="mtm-display-mode" role="group" aria-label="Afficher sur la carte">
                <button
                    v-for="mode in DISPLAY_MODES"
                    :key="mode.value"
                    type="button"
                    :class="{ active: displayMode === mode.value }"
                    :aria-pressed="displayMode === mode.value"
                    @click="changeDisplayMode(mode.value)"
                >
                    {{ mode.label }}
                </button>
            </div>
            <div class="legend">
                <div class="legend-item" v-if="displayMode === 'catches' || displayedFeatureCount('withCatch') > 0">
                    <svg class="legend-swatch" viewBox="0 0 20 20" width="20" height="20" aria-hidden="true">
                        <circle cx="10" cy="10" r="9" fill="#0000E0" />
                        <path d="M13.3 9.9c0 1.5-1.6 2.8-3.5 2.8-1.4 0-2.6-.6-3.2-1.5-.1-.2-.1-.4 0-.6.6-.9 1.8-1.5 3.2-1.5 1.9 0 3.5 1.3 3.5 2.8z" fill="#fff" />
                        <path d="M13.5 8.5c.3-.2.6 0 .6.3v2c0 .3-.3.5-.6.3l-1.4-.8c-.2-.2-.2-.5 0-.7l1.4-1.1z" fill="#fff" />
                    </svg>
                    {{ displayMode === 'catches' ? 'Prise' : 'Avec prise(s)' }}
                </div>
                <div class="legend-item" v-if="displayMode === 'sessions'">
                    <svg class="legend-swatch" viewBox="0 0 20 20" width="20" height="20" aria-hidden="true">
                        <circle cx="10" cy="10" r="9" fill="#5B6B78" />
                        <path d="M6 14 L14 6" stroke="#fff" stroke-width="1.4" stroke-linecap="round" />
                        <path d="M12.8 7.2 Q10 10.5 9.5 13.5" stroke="#fff" stroke-width="1.4" fill="none" stroke-linecap="round" />
                        <circle cx="9.5" cy="14" r="0.9" fill="#fff" />
                    </svg>
                    Sans prise
                </div>
                <div class="error-markers" v-if="invalidMarkers.length > 0">
                    <b>{{ invalidMarkers.length }}</b> sans position
                </div>
            </div>
        </div>
        <div v-if="!mapIsLoading && validMarkers.length == 0 && invalidMarkers.length == 0">
            Aucune sortie enregistrée
        </div>
    </div>
</template>

<script lang="ts">
import { CARNET_MAP_COLORS } from "@/services/CarnetPalette";
import { CatchMarker } from '@/pojos/BackendPojos';
import TripsService from '@/services/TripsService';
import { medianLatitudeTrip } from '@/services/MapFraming';
import Helpers from '@/services/Helpers';
import { Component, Prop, Vue, Watch } from "vue-facing-decorator";
import BaseLayerToggle from '@/components/common/BaseLayerToggle.vue';

import maplibregl, { Map as MlMap, GeoJSONSource, MapGeoJSONFeature } from 'maplibre-gl';
import { markRaw } from "vue";
import 'maplibre-gl/dist/maplibre-gl.css';
import { addCatchPinIcon, attachHydroHover, BaseLayer, buildCarnetStyle, DEFAULT_CENTER, DEFAULT_ZOOM, setBaseLayer } from '@/components/common/maplibreStyle';

// Zoom minimal de la carte « Mes sorties » (#136). Cohérent avec une emprise
// nationale : à ce niveau la France entière tient à l'écran et le fond IGN
// reste lisible. Empêche de dézoomer jusqu'à une carte quasi vide où les
// marqueurs sortaient du cadre sans moyen d'y revenir.
const MAP_MIN_ZOOM = 4;

type DisplayMode = 'sessions' | 'catches';

const DISPLAY_MODES: { value: DisplayMode; label: string }[] = [
    { value: 'sessions', label: 'Sessions' },
    { value: 'catches', label: 'Prises' },
];

// Identifiants des pins « sortie » enregistrés dans la carte (cf. addCatchPinIcon).
// Couleur du pin = la sortie a au moins une capture enregistrée, ou aucune (#33).
// Doit rester synchronisé avec les couleurs `.legend-swatch` du template.
const CATCH_PIN_AVEC_CAPTURE = 'catch-pin-avec-capture';
const CATCH_PIN_SANS_CAPTURE = 'catch-pin-sans-capture';

@Component({ components: { BaseLayerToggle } })
export default class MyTripsMapView extends Vue {
    @Prop() visible: boolean;

    validMarkers: CatchMarker[] = [];
    invalidMarkers: CatchMarker[] = [];
    mapIsLoading = false;
    baseLayer: BaseLayer = 'plan';
    displayMode: DisplayMode = 'sessions';
    readonly DISPLAY_MODES = DISPLAY_MODES;

    private map: MlMap | null = null;
    private detachHydroHover: (() => void) | null = null;

    mounted() {
        this.computeMapIfVisible();
    }

    beforeUnmount() {
        this.detachHydroHover?.();
        this.detachHydroHover = null;
        this.map?.remove();
        this.map = null;
    }

    @Watch('visible')
    computeMapIfVisible() {
        if (this.visible && this.validMarkers.length === 0) {
            this.mapIsLoading = true;
            TripsService.catchMarkers().then(
                (markers) => {
                    this.validMarkers = markers.filter((m: CatchMarker) => m.hasValidCoordinates);
                    this.invalidMarkers = markers.filter((m: CatchMarker) => !m.hasValidCoordinates);
                    this.$nextTick(() => this.initOrUpdateMap());
                },
                (error: Error) => {
                    console.error(error);
                    this.mapIsLoading = false;
                },
            );
        } else if (this.visible) {
            this.$nextTick(() => {
                this.map?.resize();
                this.frameOnMedianTrip();
            });
        }
    }

    private buildGeoJson(): any {
        return {
            type: 'FeatureCollection',
            features: this.displayMode === 'catches' ? this.catchFeatures() : this.sessionFeatures(),
        };
    }

    /** Un pin par prise positionnée, à la position de la capture. */
    private catchFeatures(): any[] {
        return this.validMarkers
            .filter((c) => !!c.id)
            .map((c) => this.feature(c, [c.longitude, c.latitude], { id: c.id, hasCatch: true }));
    }

    /** Un pin par session, à son point de départ, avec son nombre de prises. */
    private sessionFeatures(): any[] {
        const markersByTrip = new Map<string, CatchMarker[]>();
        this.validMarkers.forEach((m) => {
            markersByTrip.set(m.tripId, [...(markersByTrip.get(m.tripId) || []), m]);
        });
        return [...markersByTrip.values()].map((markers) => {
            const first = markers[0];
            const catchCount = markers.filter((m) => !!m.id).length;
            const coordinates: [number, number] = first.tripLongitude != null && first.tripLatitude != null
                ? [first.tripLongitude, first.tripLatitude]
                : [first.longitude, first.latitude];
            return this.feature(first, coordinates, { id: null, hasCatch: catchCount > 0, catchCount });
        });
    }

    private feature(marker: CatchMarker, coordinates: [number, number], extra: any): any {
        return {
            type: 'Feature',
            geometry: { type: 'Point', coordinates },
            properties: {
                tripId: marker.tripId,
                tripName: marker.tripName,
                specieName: marker.specieName || null,
                maillage: marker.maillage || null,
                lakeName: marker.waterEntityName,
                dateLabel: this.formattedDate(marker.date),
                ...extra,
            },
        };
    }

    /** Nombre de pins affichés, pour n'afficher que les légendes utiles. */
    displayedFeatureCount(kind: 'withCatch' | 'all'): number {
        const features = this.buildGeoJson().features;
        return kind === 'all' ? features.length : features.filter((f: any) => f.properties.hasCatch).length;
    }

    changeDisplayMode(mode: DisplayMode) {
        this.displayMode = mode;
        const source = this.map?.getSource('catches') as GeoJSONSource | undefined;
        source?.setData(this.buildGeoJson());
    }

    private initOrUpdateMap() {
        if (this.validMarkers.length === 0) {
            this.mapIsLoading = false;
            return;
        }
        if (this.map) {
            const source = this.map.getSource('catches') as GeoJSONSource | undefined;
            source?.setData(this.buildGeoJson());
            this.frameOnMedianTrip();
            this.mapIsLoading = false;
            return;
        }
        const container = this.$refs.mapContainer as HTMLElement;
        if (!container) {
            this.mapIsLoading = false;
            return;
        }
        const style = buildCarnetStyle(this.baseLayer);
        this.map = markRaw(new maplibregl.Map({
            container,
            style,
            center: DEFAULT_CENTER,
            zoom: DEFAULT_ZOOM,
            minZoom: MAP_MIN_ZOOM,
            // Une seule Terre : aux bas zooms, les copies du monde projetaient
            // les marqueurs hors de la bande visible sur les écrans étroits (#136).
            renderWorldCopies: false,
            attributionControl: { compact: true },
        }));
        this.map.addControl(new maplibregl.NavigationControl({ showCompass: false }), 'top-left');
        // Informations du réseau hydro au survol, comme sur les autres cartes.
        this.detachHydroHover = attachHydroHover(this.map);
        // Les pins « sortie » sont enregistrés à la demande quand une couche les
        // réclame (couleur selon présence d'une capture enregistrée).
        this.map.on('styleimagemissing', (e: any) => {
            if (!this.map) {
                return;
            }
            if (e.id === CATCH_PIN_AVEC_CAPTURE) {
                addCatchPinIcon(this.map, CATCH_PIN_AVEC_CAPTURE, CARNET_MAP_COLORS.catchPin, 'fish');
            } else if (e.id === CATCH_PIN_SANS_CAPTURE) {
                addCatchPinIcon(this.map, CATCH_PIN_SANS_CAPTURE, CARNET_MAP_COLORS.emptyPin, 'rod');
            }
        });
        this.map.on('load', () => {
            this.addCatchLayers();
            this.frameOnMedianTrip();
            this.mapIsLoading = false;
        });
    }

    private addCatchLayers() {
        if (!this.map) {
            return;
        }
        // Pas de clustering (#136) : le pêcheur veut voir chacun de ses lieux de
        // pêche comme un pin distinct à TOUS les niveaux de zoom, y compris carte
        // complètement dézoomée — un regroupement en amas les masquait tant qu'on
        // n'avait pas zoomé très localement.
        this.map.addSource('catches', {
            type: 'geojson',
            data: this.buildGeoJson(),
        });
        // Pin « poisson » (sortie avec capture) ou « canne à pêche » (sortie sans
        // capture enregistrée), ancré par sa pointe sur la position exacte
        // (cf. légende sous la carte). `icon-allow-overlap` : les pins qui se
        // chevauchent aux bas zooms restent tous rendus.
        this.map.addLayer({
            id: 'catch-points', type: 'symbol', source: 'catches',
            layout: {
                'icon-image': ['case', ['get', 'hasCatch'], CATCH_PIN_AVEC_CAPTURE, CATCH_PIN_SANS_CAPTURE],
                'icon-size': 1,
                'icon-anchor': 'bottom',
                'icon-allow-overlap': true,
            },
        });

        this.map.on('click', 'catch-points', (e) => this.onPointClick(e.features && e.features[0]));
        this.map.on('mouseenter', 'catch-points', () => { this.map!.getCanvas().style.cursor = 'pointer'; });
        this.map.on('mouseleave', 'catch-points', () => { this.map!.getCanvas().style.cursor = ''; });
    }

    private onPointClick(feature?: MapGeoJSONFeature) {
        if (!this.map || !feature) {
            return;
        }
        const p = feature.properties || {};
        const coords = (feature.geometry as any).coordinates as [number, number];
        const hasCatch = !!p.hasCatch;
        const maillageLabel = p.maillage === 'MAILLEE' ? ' (maillé)'
            : (p.maillage && p.maillage !== 'NON_DEFINI' ? ' (non maillé)' : '');
        const isSession = this.displayMode === 'sessions';
        const catchCount = Number(p.catchCount || 0);
        const sessionLine = catchCount > 0
            ? `<p><i class="fish icon-fish"></i> ${catchCount} capture${catchCount > 1 ? 's' : ''}</p>`
            : `<p><i class="fish icon-fish"></i> Aucune capture enregistrée</p>`;
        const speciesLine = isSession
            ? sessionLine
            : `<p><i class="fish icon-fish"></i> ${this.escapeHtml(p.specieName)}${maillageLabel}</p>`;
        const html = `<div class="catch-marker">`
            + `<p class="title">${this.escapeHtml(p.tripName)}</p>`
            + speciesLine
            + `<p class="infos"><span class="trip-date">${this.escapeHtml(p.dateLabel)}</span> - ${this.escapeHtml(p.lakeName)}</p>`
            + `<button type="button" class="button">Voir la sortie</button>`
            + `</div>`;
        const popup = new maplibregl.Popup({ offset: 16 }).setLngLat(coords).setHTML(html).addTo(this.map);
        const btn = popup.getElement().querySelector('button');
        btn?.addEventListener('click', () => {
            popup.remove();
            if (!isSession && hasCatch) {
                this.showCatch(p.tripId as string, p.id as string);
            } else {
                this.showTrip(p.tripId as string);
            }
        });
    }

    // Bouton « Mes sorties » sur la carte (#136) : ramène la vue sur l'emprise
    // de tous les marqueurs, comme le cadrage à l'ouverture de l'onglet.
    recenterOnMarkers() {
        this.fitToMarkers();
    }

    toggleBase() {
        this.baseLayer = this.baseLayer === 'plan' ? 'satellite' : 'plan';
        if (this.map) {
            setBaseLayer(this.map, this.baseLayer);
        }
    }

    // Cadrage à l'ouverture : zoom englobant toutes les sorties, mais centré sur
    // la sortie médiane en latitude. Le centre de l'emprise tombait entre deux
    // zones de pêche éloignées, loin de toute sortie.
    private frameOnMedianTrip() {
        const median = medianLatitudeTrip(this.validMarkers);
        if (!this.map || !median || this.validMarkers.length === 1) {
            this.fitToMarkers();
            return;
        }
        const bounds = new maplibregl.LngLatBounds();
        this.validMarkers.forEach((m) => bounds.extend([m.longitude, m.latitude] as [number, number]));
        const camera = this.map.cameraForBounds(bounds, { padding: 50, maxZoom: 13 });
        this.map.jumpTo({
            center: [median.longitude, median.latitude],
            zoom: camera && camera.zoom !== undefined ? camera.zoom : DEFAULT_ZOOM,
        });
    }

    private fitToMarkers() {
        if (!this.map || this.validMarkers.length === 0) {
            return;
        }
        if (this.validMarkers.length === 1) {
            const m = this.validMarkers[0];
            this.map.flyTo({ center: [m.longitude, m.latitude], zoom: 13 });
            return;
        }
        const bounds = new maplibregl.LngLatBounds();
        this.validMarkers.forEach((m) => bounds.extend([m.longitude, m.latitude] as [number, number]));
        this.map.fitBounds(bounds, { padding: 50, maxZoom: 13 });
    }

    private escapeHtml(value: string): string {
        return (value || '').replace(/[&<>"']/g, (c) => (
            { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c] as string
        ));
    }

    formattedDate(tripDate: Date): string {
        const dayOptions: Intl.DateTimeFormatOptions = { month: 'numeric', day: 'numeric', year: 'numeric' };
        // @ts-ignore
        const date = Helpers.parseLocalDate(tripDate);
        return date.toLocaleDateString('fr-FR', dayOptions);
    }

    showCatch(tripId: string, catchId: string) {
        this.$router.push({ name: 'catch', params: { tripId, catchId } });
    }

    showTrip(tripId: string) {
        this.$router.push({ name: 'trip', params: { id: tripId } });
    }
}
</script>

<!-- Add "scoped" attribute to limit CSS to this component only -->
<style scoped lang="less">
// La carte occupe la hauteur laissée par la légende. Sur mobile, la page
// s'arrête déjà au-dessus de la barre de navigation : seul le « + » qui en
// déborde reste à dégager sous la légende (#379).
.pane {
    height: 100%;
    padding-bottom: calc(@footer-button-overhang + 8px);

    @media screen and (max-width: @mobile-max-width) {
        margin-top: 0;
    }

    @media screen and (min-width: @desktop-min-width) {
        padding-bottom: @margin-small;
    }
}

// Le z-index ouvre un contexte d'empilement qui garde les contrôles MapLibre
// sous le menu ; il reste sous la barre de navigation (z-index 30), dont le
// « + » déborde sur la carte (#367).
.map {
    position: relative;
    flex: 1 1 auto;
    min-height: 0;
    z-index: 1;
}

// Choix Sessions / Prises, légende et prises sans position sur une seule ligne
// sous la carte, pour laisser à la carte toute la hauteur possible.
.mtm-bottom-bar {
    flex: none;
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    margin-top: 6px;
}

.mtm-container {
    width: 100%;
    height: 100%;
}


.mtm-display-mode {
    flex: none;
    display: flex;
    border: 2px solid @pelorous;
    border-radius: 20px;
    overflow: hidden;

    button {
        border: none;
        padding: 3px 10px;
        font-size: 0.8rem;
        font-weight: bold;
        background-color: @white;
        color: @pelorous;
        cursor: pointer;

        &.active {
            background-color: @pelorous;
            color: @white;
        }
    }
}

// Bas droite, au-dessus de l'attribution : le bas gauche est réservé à la
// bascule Plan/Satellite (#199).
.mtm-recenter-btn {
    position: absolute;
    bottom: 40px;
    right: 12px;
    z-index: 996;
    display: flex;
    align-items: center;
    gap: 6px;
    background-color: @pelorous;
    color: @white;
    border: none;
    border-radius: 20px;
    padding: 8px 14px;
    font-size: 0.85rem;
    font-weight: bold;
    cursor: pointer;
    box-shadow: 0 0 3px #0003;

    &:hover {
        background-color: @terra-cotta;
    }
}

.legend {
    display: flex;
    flex-wrap: wrap;
    justify-content: flex-end;
    gap: 2px 10px;
    min-width: 0;
}

.legend-item {
    display: flex;
    align-items: center;
    gap: 4px;
    font-size: 12px;
    white-space: nowrap;
}

.legend-swatch {
    flex-shrink: 0;
    width: 16px;
    height: 16px;
}

.error-markers {
    color: @cardinal;
    font-size: 12px;
    white-space: nowrap;
}

.is-loading {
    display: flex;
    flex-direction: column;
    align-items: center;
    gap: 30px;
    margin: 70px;
}
</style>

<!-- Mobile : la carte descend jusqu'à la barre de navigation ; la ligne
     Sessions / Prises + légende flotte sur le bas de la carte, juste au-dessus
     du « + », et les contrôles du bas de carte remontent au-dessus d'elle. -->
<style scoped lang="less">
@bar-bottom: calc(@footer-button-overhang + 8px);
@bar-height: 36px;
@above-bar: calc(@footer-button-overhang + 8px + @bar-height + 6px);

@media screen and (max-width: @mobile-max-width) {
    .pane {
        position: relative;
        padding-bottom: 0;
    }

    .mtm-bottom-bar {
        position: absolute;
        left: 6px;
        right: 6px;
        bottom: @bar-bottom;
        z-index: 2;
        height: @bar-height;
        margin-top: 0;
        padding: 0 8px 0 4px;
        border-radius: 18px;
        background-color: fade(@white, 92%);
        box-shadow: 0 1px 4px #0003;
    }

    .map .base-layer-toggle {
        bottom: @above-bar;
    }

    .map :deep(.maplibregl-ctrl-bottom-left),
    .map :deep(.maplibregl-ctrl-bottom-right) {
        bottom: calc(@above-bar - 10px);
    }

    .mtm-recenter-btn {
        bottom: calc(@above-bar + 28px);
    }
}
</style>

<!-- Infobulle de capture : rendue par MapLibre hors du DOM scopé → styles globaux. -->
<style lang="less">
.catch-marker {
    .title {
        font-size: 18px;
        color: @accent-text;
    }

    .trip-date {
        font-weight: bolder;
    }

    .fish {
        color: @accent-text;
    }

    .infos {
        padding-bottom: 10px;
    }

    .button {
        height: 44px;
        border-radius: 44px;
        font-weight: bold;
        border: 0;
        padding-left: @margin-medium;
        padding-right: @margin-medium;
        background-color: @terra-cotta;
        color: @white;
        cursor: pointer;

        &:hover {
            background-color: @surface;
            color: @accent-text;
            border: 2px solid @accent-text;
        }
    }
}
</style>
