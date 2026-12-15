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
import {TripType} from '@/pojos/BackendPojos';
import { TripPauseFields } from '@/services/TripDates';

export default interface TripSummary {

    id: string;
    name: string;
    mode: string;
    lakeId: string;
    date: Date;
    type: TripType;
    startedAt: string;
    endDate?: string; // AAAA-MM-JJ (#237)
    finishedAt?: string;
    pauses?: TripPauseFields[]; // Pauses en direct (#381)
    pauseMinutes?: number; // Durée de pause saisie après coup (#381)
    modifiableUntil?: Date;
    deletableUntil?: Date; // Suppression possible 30 jours après la création
    speciesIds: string[];
    otherSpecies: string;
    allSpecies?: boolean;
    weatherId?: string;
    techniqueIds: string[];
    beginLatitude?: number;
    beginLongitude?: number;
    endLatitude?: number;
    endLongitude?: number;

}
