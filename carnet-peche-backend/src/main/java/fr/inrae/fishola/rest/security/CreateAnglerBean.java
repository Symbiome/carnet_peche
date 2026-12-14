package fr.inrae.fishola.rest.security;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2025 INRAE - UMR CARRTEL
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
 * Compte pêcheur créé depuis le back-office (#376). Le mot de passe n'est pas saisi :
 * le titulaire le définit depuis l'e-mail qu'il reçoit.
 */
public class CreateAnglerBean {

    public String email;
    public String firstName;
    public String lastName;
    /** Code postal : rattache le pêcheur au périmètre de l'administrateur départemental. */
    public String postalCode;
}
