package fr.inrae.fishola.rest.trips;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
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

/**
 * Pause horodatée d'une sortie en direct (#381) : le pêcheur a mis la sortie en pause
 * puis l'a reprise. Début et fin en date et heure locales ISO 8601
 * ({@code 2026-12-10T12:05:30}), comme saisies sur l'appareil.
 */
public class TripPauseBean {

    public String begin;
    public String end;

    @Override
    public String toString() {
        return "TripPauseBean{begin=" + begin + ", end=" + end + '}';
    }
}
