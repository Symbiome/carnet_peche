--
-- #%L
-- Carnet de pêche :: Backend
-- %%
-- Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
-- %%
-- This program is free software: you can redistribute it and/or modify
-- it under the terms of the GNU Affero General Public License as published by
-- the Free Software Foundation, either version 3 of the License, or
-- (at your option) any later version.
--
-- This program is distributed in the hope that it will be useful,
-- but WITHOUT ANY WARRANTY; without even the implied warranty of
-- MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
-- GNU General Public License for more details.
--
-- You should have received a copy of the GNU Affero General Public License
-- along with this program.  If not, see <http://www.gnu.org/licenses/>.
-- #L%
--

-- Sortie en cours sauvegardée sur le serveur (#378) : l'app pêcheur y recopie la
-- sortie en direct à chaque étape (début, chaque prise), pour la retrouver si le
-- stockage du téléphone est vidé. Ce n'est pas une sortie : aucune statistique,
-- aucun export ni l'ETL ne lisent cette table. Le brouillon est supprimé quand la
-- sortie est validée (POST /api/v1/trips) ou abandonnée.

CREATE TABLE running_trip_draft (
    owner_id uuid NOT NULL,
    draft_id character varying(64) NOT NULL,
    content jsonb NOT NULL,
    updated_on timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT running_trip_draft_pkey PRIMARY KEY (owner_id),
    CONSTRAINT running_trip_draft_owner_fkey FOREIGN KEY (owner_id)
        REFERENCES fishola_user (id) ON DELETE CASCADE
);

COMMENT ON TABLE running_trip_draft IS 'Sortie en cours de saisie dans l''app pêcheur (#378), une par pêcheur ; jamais lue par les statistiques, les exports ni l''ETL';
COMMENT ON COLUMN running_trip_draft.owner_id IS 'Pêcheur propriétaire de la sortie en cours';
COMMENT ON COLUMN running_trip_draft.draft_id IS 'Identifiant de la sortie en cours, attribué par l''app au démarrage de la sortie';
COMMENT ON COLUMN running_trip_draft.content IS 'Copie de la sortie en cours telle que stockée par l''app (captures comprises, sans les photos)';
COMMENT ON COLUMN running_trip_draft.updated_on IS 'Date de la dernière sauvegarde reçue';
