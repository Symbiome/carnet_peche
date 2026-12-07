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

import java.util.Map;

/**
 * Sortie en cours de l'app pêcheur, sauvegardée sur le serveur à chaque étape
 * (#378). Le contenu est la sortie telle que l'app la stocke ; le serveur ne
 * l'interprète pas.
 */
public class RunningTripDraft {

    /** Identifiant attribué par l'app au démarrage de la sortie. */
    public String draftId;

    /** Copie de la sortie en cours, captures comprises, sans les photos. */
    public Map<String, Object> content;
}
