package fr.inrae.fishola.rest.feedback;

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

import java.util.Arrays;
import java.util.Optional;

/**
 * Priorité d'un retour utilisateur, fixée par un administrateur national.
 * Les codes sont ceux de la contrainte {@code user_feedback_priority_check}.
 */
public enum FeedbackPriority {

    LOW("low", "Basse"),
    MEDIUM("medium", "Moyenne"),
    HIGH("high", "Haute"),
    CRITICAL("critical", "Critique");

    private final String code;
    private final String label;

    FeedbackPriority(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /**
     * @param code code stocké en base ou reçu du frontend
     * @return la priorité, vide si le code est inconnu
     */
    public static Optional<FeedbackPriority> fromCode(String code) {
        return Arrays.stream(values()).filter(priority -> priority.code.equals(code)).findFirst();
    }

    /**
     * @param code code stocké en base, éventuellement vide
     * @return le libellé français, vide si aucune priorité, le code tel quel s'il est inconnu
     */
    public static String labelOf(String code) {
        if (code == null) {
            return null;
        }
        return fromCode(code).map(FeedbackPriority::label).orElse(code);
    }

    /** @return le code stocké en base */
    public String code() {
        return code;
    }

    /** @return le libellé affiché et exporté */
    public String label() {
        return label;
    }
}
