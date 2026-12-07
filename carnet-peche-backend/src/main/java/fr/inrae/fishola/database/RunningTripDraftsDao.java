package fr.inrae.fishola.database;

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

import jakarta.inject.Singleton;
import org.jooq.JSONB;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static fr.inrae.fishola.entities.Tables.RUNNING_TRIP_DRAFT;

/**
 * Sortie en cours sauvegardée sur le serveur par l'app pêcheur (#378), une par
 * pêcheur. Ce n'est pas une sortie : rien d'autre que l'app pêcheur ne la lit.
 */
@Singleton
public class RunningTripDraftsDao extends AbstractCarnetDao {

    /**
     * Enregistre la sortie en cours du pêcheur, en remplaçant la précédente.
     *
     * @param ownerId     pêcheur propriétaire
     * @param draftId     identifiant de la sortie en cours, attribué par l'app
     * @param contentJson copie de la sortie en cours, objet JSON
     */
    public void save(UUID ownerId, String draftId, String contentJson) {
        JSONB content = JSONB.valueOf(contentJson);
        OffsetDateTime now = OffsetDateTime.now();
        withContextNoResult(context -> context.insertInto(RUNNING_TRIP_DRAFT)
                .set(RUNNING_TRIP_DRAFT.OWNER_ID, ownerId)
                .set(RUNNING_TRIP_DRAFT.DRAFT_ID, draftId)
                .set(RUNNING_TRIP_DRAFT.CONTENT, content)
                .set(RUNNING_TRIP_DRAFT.UPDATED_ON, now)
                .onConflict(RUNNING_TRIP_DRAFT.OWNER_ID)
                .doUpdate()
                .set(RUNNING_TRIP_DRAFT.DRAFT_ID, draftId)
                .set(RUNNING_TRIP_DRAFT.CONTENT, content)
                .set(RUNNING_TRIP_DRAFT.UPDATED_ON, now)
                .execute());
    }

    /**
     * @param ownerId pêcheur propriétaire
     * @return l'identifiant et le contenu JSON de la sortie en cours du pêcheur, s'il en a une
     */
    public Optional<StoredRunningTripDraft> find(UUID ownerId) {
        return withContext(context -> context
                .select(RUNNING_TRIP_DRAFT.DRAFT_ID, RUNNING_TRIP_DRAFT.CONTENT)
                .from(RUNNING_TRIP_DRAFT)
                .where(RUNNING_TRIP_DRAFT.OWNER_ID.eq(ownerId))
                .fetchOptional(rec -> new StoredRunningTripDraft(rec.value1(), rec.value2().data())));
    }

    /**
     * Supprime la sortie en cours du pêcheur si elle porte cet identifiant : une
     * sortie plus récente, démarrée depuis, est conservée.
     *
     * @param ownerId pêcheur propriétaire
     * @param draftId identifiant de la sortie en cours à supprimer
     * @return {@code true} si une sortie en cours a été supprimée
     */
    public boolean delete(UUID ownerId, String draftId) {
        return withContext(context -> context.deleteFrom(RUNNING_TRIP_DRAFT)
                .where(RUNNING_TRIP_DRAFT.OWNER_ID.eq(ownerId))
                .and(RUNNING_TRIP_DRAFT.DRAFT_ID.eq(draftId))
                .execute()) > 0;
    }

    /**
     * Supprime la sortie en cours du pêcheur, quel que soit son identifiant
     * (anonymisation du compte).
     *
     * @param ownerId pêcheur propriétaire
     */
    public void deleteAll(UUID ownerId) {
        withContextNoResult(context -> context.deleteFrom(RUNNING_TRIP_DRAFT)
                .where(RUNNING_TRIP_DRAFT.OWNER_ID.eq(ownerId))
                .execute());
    }

    /**
     * Sortie en cours telle que stockée.
     *
     * @param draftId     identifiant attribué par l'app
     * @param contentJson copie de la sortie en cours, objet JSON
     */
    public record StoredRunningTripDraft(String draftId, String contentJson) {
    }
}
