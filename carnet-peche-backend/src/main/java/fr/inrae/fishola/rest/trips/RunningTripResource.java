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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.common.base.Preconditions;
import fr.inrae.fishola.database.RunningTripDraftsDao;
import fr.inrae.fishola.database.RunningTripDraftsDao.StoredRunningTripDraft;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.UserIdAndRenewal;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.apache.commons.lang3.StringUtils;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Sortie en cours du pêcheur, sauvegardée sur le serveur à chaque étape de la
 * saisie (#378) pour la retrouver si le stockage du téléphone est vidé. Elle
 * reste hors des sorties : ni statistiques, ni exports, ni ETL. Elle est
 * supprimée quand la sortie est validée (cf. {@link TripResource#createTrip})
 * ou abandonnée.
 */
@Path("/api/v1/running-trip")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class RunningTripResource extends AbstractCarnetResource {

    static final int MAX_DRAFT_ID_LENGTH = 64;
    static final int MAX_CONTENT_LENGTH = 1_000_000;

    @Inject
    protected RunningTripDraftsDao runningTripDraftsDao;

    @Inject
    protected ObjectMapper objectMapper;

    /**
     * @return la sortie en cours du pêcheur, ou 204 s'il n'en a pas
     */
    @GET
    @Path("/")
    public Response getRunningTrip() {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        Optional<StoredRunningTripDraft> stored = runningTripDraftsDao.find(userIdAndRenewal.userId());
        if (stored.isEmpty()) {
            return noContent(userIdAndRenewal);
        }
        return wrapEntity(toBean(stored.get()), userIdAndRenewal);
    }

    /**
     * Enregistre la sortie en cours du pêcheur, en remplaçant la précédente.
     *
     * @param draft sortie en cours envoyée par l'app
     * @return 204
     */
    @PUT
    @Path("/")
    public Response saveRunningTrip(RunningTripDraft draft) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        Preconditions.checkArgument(draft != null, "Sortie en cours absente");
        checkDraftId(draft.draftId);
        Preconditions.checkArgument(draft.content != null, "Contenu de la sortie en cours absent");
        String contentJson = toJson(draft.content);
        Preconditions.checkArgument(contentJson.length() <= MAX_CONTENT_LENGTH,
                "Sortie en cours trop volumineuse");
        runningTripDraftsDao.save(userIdAndRenewal.userId(), draft.draftId, contentJson);
        return noContent(userIdAndRenewal);
    }

    /**
     * Supprime la sortie en cours abandonnée par le pêcheur. Sans effet si la
     * sortie en cours enregistrée porte un autre identifiant.
     *
     * @param draftId identifiant de la sortie en cours abandonnée
     * @return 204
     */
    @DELETE
    @Path("/{draftId}")
    public Response deleteRunningTrip(@PathParam("draftId") String draftId) {
        UserIdAndRenewal userIdAndRenewal = getUserIdOrRenew();
        checkDraftId(draftId);
        runningTripDraftsDao.delete(userIdAndRenewal.userId(), draftId);
        return noContent(userIdAndRenewal);
    }

    static void checkDraftId(String draftId) {
        Preconditions.checkArgument(StringUtils.isNotBlank(draftId), "Identifiant de sortie en cours absent");
        Preconditions.checkArgument(draftId.length() <= MAX_DRAFT_ID_LENGTH,
                "Identifiant de sortie en cours trop long");
    }

    private String toJson(Map<String, Object> content) {
        try {
            return objectMapper.writeValueAsString(content);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Sortie en cours illisible", e);
        }
    }

    @SuppressWarnings("unchecked")
    private RunningTripDraft toBean(StoredRunningTripDraft stored) {
        RunningTripDraft bean = new RunningTripDraft();
        bean.draftId = stored.draftId();
        try {
            bean.content = objectMapper.readValue(stored.contentJson(), Map.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Sortie en cours stockée illisible", e);
        }
        return bean;
    }
}
