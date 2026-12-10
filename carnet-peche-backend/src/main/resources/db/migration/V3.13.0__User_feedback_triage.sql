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

-- Suivi des retours utilisateurs par les administrateurs nationaux : statut de
-- traitement, priorité et note interne, modifiables depuis « Retours utilisateurs ».
-- Codes en text + CHECK plutôt qu'un enum Postgres, pour ajouter une valeur sans
-- migration séparée. Dépend uniquement de V3.10.0, qui la précède aussi dans
-- l'ordre lexical de la concat jOOQ.

ALTER TABLE user_feedback
    ADD COLUMN status text DEFAULT 'new' NOT NULL,
    ADD COLUMN priority text,
    ADD COLUMN status_changed_on timestamp with time zone,
    ADD COLUMN admin_note text,
    ADD CONSTRAINT user_feedback_status_check
        CHECK (status IN ('new', 'planned', 'doing', 'done', 'archived', 'rejected')),
    ADD CONSTRAINT user_feedback_priority_check
        CHECK (priority IN ('low', 'medium', 'high', 'critical'));

COMMENT ON COLUMN user_feedback.status IS 'Statut de traitement : new, planned, doing, done, archived ou rejected';
COMMENT ON COLUMN user_feedback.priority IS 'Priorité : low, medium, high ou critical ; vide tant que le retour n''est pas trié';
COMMENT ON COLUMN user_feedback.status_changed_on IS 'Date du dernier changement de statut';
COMMENT ON COLUMN user_feedback.admin_note IS 'Note interne des administrateurs nationaux (jamais montrée à l''auteur)';
