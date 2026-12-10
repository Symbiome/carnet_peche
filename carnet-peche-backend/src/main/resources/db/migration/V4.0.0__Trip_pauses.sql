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

-- Temps de pause pendant une sortie (#381). La durée de pêche effective (durée de la
-- sortie moins les pauses) sert au calcul de l'effort de pêche et des captures par unité
-- d'effort : une sortie de 8 h avec 1 h de pause compte 7 h de pêche.
--
-- - En direct, le pêcheur met la sortie en pause puis la reprend : chaque pause est
--   horodatée dans trip_pause, et aucune capture ne peut être horodatée pendant une pause.
-- - Après coup, il indique seulement une durée de pause totale, sans horodatage.
--
-- trip.pause_minutes porte la durée totale des pauses dans les deux cas (somme des pauses
-- horodatées quand il y en a) : statistiques, exports et ETL n'ont qu'une colonne à lire.
ALTER TABLE public.trip
    ADD COLUMN pause_minutes integer DEFAULT 0 NOT NULL,
    ADD CONSTRAINT trip_pause_minutes_check CHECK (pause_minutes >= 0);

COMMENT ON COLUMN public.trip.pause_minutes IS 'Durée totale des pauses de la sortie, en minutes (#381) : somme des pauses horodatées de trip_pause, ou durée saisie après coup';

CREATE TABLE public.trip_pause (
    id uuid DEFAULT public.uuid_generate_v4() NOT NULL,
    trip_id uuid NOT NULL,
    begin_timestamp timestamp without time zone NOT NULL,
    end_timestamp timestamp without time zone NOT NULL,
    CONSTRAINT trip_pause_pkey PRIMARY KEY (id),
    CONSTRAINT trip_pause_trip_id_fkey FOREIGN KEY (trip_id) REFERENCES public.trip (id) ON DELETE CASCADE,
    CONSTRAINT trip_pause_end_after_begin CHECK (end_timestamp > begin_timestamp)
);

CREATE INDEX trip_pause_trip_id_idx ON public.trip_pause (trip_id);

COMMENT ON TABLE public.trip_pause IS 'Pauses horodatées d''une sortie en direct (#381)';
COMMENT ON COLUMN public.trip_pause.trip_id IS 'Sortie mise en pause';
COMMENT ON COLUMN public.trip_pause.begin_timestamp IS 'Mise en pause (heure locale du pêcheur, comme trip.begin_timestamp)';
COMMENT ON COLUMN public.trip_pause.end_timestamp IS 'Reprise de la pêche';

-- Vues d'export : reprise à l'identique de V3.6.0 (catchs_openadom_export,
-- catchs_pending_validation) et de V2.0.0 (personal_catchs_export), deux colonnes ajoutées
-- en fin de liste (CREATE OR REPLACE VIEW ne peut ni retirer ni réordonner les colonnes
-- existantes). duree_de_la_sortie reste la durée entre le début et la fin ;
-- duree_de_peche_effective est l'effort de pêche.
--
-- Nommée V4.0.0 et non V3.14.0 : la génération jOOQ concatène les migrations dans l'ordre
-- lexical, où V3.14.0 passerait avant V3.6.0, qui redéfinirait ces vues sans les colonnes.
CREATE OR REPLACE VIEW public.catchs_openadom_export AS
 SELECT 'fishola'::text AS nom_du_projet,
    public.normalize_for_export((l.export_as)::character varying) AS nom_du_site,
    public.normalize_for_export(((l.export_as || ':peche amateur'::text))::character varying) AS nom_de_la_plateforme,
    to_char(t.begin_timestamp, 'DD/MM/YYYY'::text) AS date_de_la_sortie,
    u.id AS id_login,
    to_char(t.begin_timestamp, 'MM'::text) AS mois_de_la_sortie,
    to_char(t.begin_timestamp, 'YYYY'::text) AS annee_de_la_sortie,
        CASE t.type
            WHEN 'Craft'::public.trip_type THEN 'embarcation'::text
            WHEN 'Border'::public.trip_type THEN 'bord'::text
            ELSE NULL::text
        END AS type_de_peche,
    t.id AS id_sortie,
    COALESCE(public.normalize_for_export((tsn.species)::character varying),
        public.normalize_for_export((es.export_as)::character varying)) AS espece_recherchee,
    to_char(t.begin_timestamp, 'HH24:MI:SS'::text) AS debut_de_peche,
    to_char(t.end_timestamp, 'HH24:MI:SS'::text) AS fin_de_peche,
    (t.end_timestamp - t.begin_timestamp) AS duree_de_la_sortie,
    ttn.techniques AS technique_de_peche_par_sortie,
    c.id AS id_capture,
    public.normalize_for_export((ct.export_as)::character varying) AS technique_de_peche_par_capture,
    public.normalize_for_export((s.export_as)::character varying) AS espece_capturee,
        CASE
            WHEN ((c.edited_size IS NOT NULL) AND (c.edited_size > 0)) THEN c.edited_size
            ELSE (c.size * 10)
        END AS longueur_totale_du_poisson,
    (c.automatic_measure * 10) AS longueur_totale_du_poisson_calculee,
        CASE
            WHEN ((c.edited_weight IS NOT NULL) AND (c.edited_weight > 0)) THEN c.edited_weight
            ELSE c.weight
        END AS poids_du_poisson,
        CASE c.kept
            WHEN true THEN 'non'::text
            WHEN false THEN 'oui'::text
            ELSE NULL::text
        END AS poisson_relache,
    c.sample_id AS id_prelevement,
    public.normalize_for_export((w.export_as)::character varying) AS conditions_meteo,
        CASE t.mode
            WHEN 'Live'::public.trip_mode THEN 'en_direct'::text
            WHEN 'Afterwards'::public.trip_mode THEN 'a_posteriori'::text
            ELSE NULL::text
        END AS mode_de_peche,
        CASE c.exclude_from_exports
            WHEN true THEN 'oui'::text
            ELSE 'non'::text
        END AS a_exclure,
    c.id AS catch_id,
    c.quantity AS nombre_de_poissons,
    c.department AS departement,
    c.certainty::text AS certitude,
        CASE
            WHEN ((c.certainty <> 'CERTAIN'::public.identification_certainty) AND (c.validated_at IS NULL)) THEN 'oui'::text
            ELSE 'non'::text
        END AS a_valider,
    (c.lot_min_size_cm * 10) AS taille_min_du_lot,
    (c.lot_max_size_cm * 10) AS taille_max_du_lot,
    to_char(t.end_timestamp, 'DD/MM/YYYY'::text) AS date_de_fin_de_la_sortie,
    (t.collection_method)::text AS origine_donnee,
    t.session_code AS code_session,
    s.code_espece AS code_espece_capturee,
    COALESCE(es.code_espece, tec.codes) AS code_espece_recherchee,
    make_interval(mins => t.pause_minutes) AS duree_des_pauses,
    ((t.end_timestamp - t.begin_timestamp) - make_interval(mins => t.pause_minutes)) AS duree_de_peche_effective
   FROM (((((((((public.trip t
     JOIN public.water_entity l ON ((l.id = t.water_entity_id)))
     LEFT JOIN public.fishola_user u ON ((u.id = t.owner_id)))
     LEFT JOIN public.trip_species_names tsn ON ((tsn.trip_id = t.id)))
     LEFT JOIN public.trip_techniques_names ttn ON ((ttn.trip_id = t.id)))
     LEFT JOIN public.weather w ON ((w.id = t.weather_id)))
     LEFT JOIN public.catch c ON ((t.id = c.trip_id)))
     LEFT JOIN public.technique ct ON ((ct.id = c.technique_id)))
     LEFT JOIN public.species s ON ((s.id =
        CASE
            WHEN (c.edited_species_id IS NOT NULL) THEN c.edited_species_id
            ELSE c.species_id
        END)))
     LEFT JOIN public.catch_picture_joined_urls cpju ON ((cpju.catch_id = c.id)))
     LEFT JOIN public.species es ON ((es.id = t.expected_species_id))
     LEFT JOIN public.trip_expected_species_codes tec ON ((tec.trip_id = t.id))
  WHERE (((t.owner_id IS NULL) OR (u.exclude_from_exports = false)) AND ((t.collection_method IS DISTINCT FROM 'saisie_pecheur'::public.collection_method)
       OR (t.created_on < ((now() - '168:00:00'::interval) AT TIME ZONE 'Europe/Paris'::text))));

CREATE OR REPLACE VIEW public.catchs_pending_validation AS
 SELECT 'fishola'::text AS nom_du_projet,
    public.normalize_for_export((l.export_as)::character varying) AS nom_du_site,
    public.normalize_for_export(((l.export_as || ':peche amateur'::text))::character varying) AS nom_de_la_plateforme,
    to_char(t.begin_timestamp, 'DD/MM/YYYY'::text) AS date_de_la_sortie,
    u.id AS id_login,
    to_char(t.begin_timestamp, 'MM'::text) AS mois_de_la_sortie,
    to_char(t.begin_timestamp, 'YYYY'::text) AS annee_de_la_sortie,
        CASE t.type
            WHEN 'Craft'::public.trip_type THEN 'embarcation'::text
            WHEN 'Border'::public.trip_type THEN 'bord'::text
            ELSE NULL::text
        END AS type_de_peche,
    t.id AS id_sortie,
    COALESCE(public.normalize_for_export((tsn.species)::character varying),
        public.normalize_for_export((es.export_as)::character varying)) AS espece_recherchee,
    to_char(t.begin_timestamp, 'HH24:MI:SS'::text) AS debut_de_peche,
    to_char(t.end_timestamp, 'HH24:MI:SS'::text) AS fin_de_peche,
    (t.end_timestamp - t.begin_timestamp) AS duree_de_la_sortie,
    ttn.techniques AS technique_de_peche_par_sortie,
    c.id AS id_capture,
    public.normalize_for_export((ct.export_as)::character varying) AS technique_de_peche_par_capture,
    public.normalize_for_export((s.export_as)::character varying) AS espece_capturee,
        CASE
            WHEN ((c.edited_size IS NOT NULL) AND (c.edited_size > 0)) THEN c.edited_size
            ELSE (c.size * 10)
        END AS longueur_totale_du_poisson,
    (c.automatic_measure * 10) AS longueur_totale_du_poisson_calculee,
        CASE
            WHEN ((c.edited_weight IS NOT NULL) AND (c.edited_weight > 0)) THEN c.edited_weight
            ELSE c.weight
        END AS poids_du_poisson,
        CASE c.kept
            WHEN true THEN 'non'::text
            WHEN false THEN 'oui'::text
            ELSE NULL::text
        END AS poisson_relache,
    c.sample_id AS id_prelevement,
    public.normalize_for_export((w.export_as)::character varying) AS conditions_meteo,
        CASE t.mode
            WHEN 'Live'::public.trip_mode THEN 'en_direct'::text
            WHEN 'Afterwards'::public.trip_mode THEN 'a_posteriori'::text
            ELSE NULL::text
        END AS mode_de_peche,
        CASE c.exclude_from_exports
            WHEN true THEN 'oui'::text
            ELSE 'non'::text
        END AS a_exclure,
    c.id AS catch_id,
    c.quantity AS nombre_de_poissons,
    c.department AS departement,
    c.certainty::text AS certitude,
        CASE
            WHEN ((c.certainty <> 'CERTAIN'::public.identification_certainty) AND (c.validated_at IS NULL)) THEN 'oui'::text
            ELSE 'non'::text
        END AS a_valider,
    (c.lot_min_size_cm * 10) AS taille_min_du_lot,
    (c.lot_max_size_cm * 10) AS taille_max_du_lot,
    to_char(t.end_timestamp, 'DD/MM/YYYY'::text) AS date_de_fin_de_la_sortie,
    (t.collection_method)::text AS origine_donnee,
    t.session_code AS code_session,
    s.code_espece AS code_espece_capturee,
    COALESCE(es.code_espece, tec.codes) AS code_espece_recherchee,
    make_interval(mins => t.pause_minutes) AS duree_des_pauses,
    ((t.end_timestamp - t.begin_timestamp) - make_interval(mins => t.pause_minutes)) AS duree_de_peche_effective
   FROM (((((((((public.trip t
     JOIN public.water_entity l ON ((l.id = t.water_entity_id)))
     LEFT JOIN public.fishola_user u ON ((u.id = t.owner_id)))
     LEFT JOIN public.trip_species_names tsn ON ((tsn.trip_id = t.id)))
     LEFT JOIN public.trip_techniques_names ttn ON ((ttn.trip_id = t.id)))
     LEFT JOIN public.weather w ON ((w.id = t.weather_id)))
     LEFT JOIN public.catch c ON ((t.id = c.trip_id)))
     LEFT JOIN public.technique ct ON ((ct.id = c.technique_id)))
     LEFT JOIN public.species s ON ((s.id =
        CASE
            WHEN (c.edited_species_id IS NOT NULL) THEN c.edited_species_id
            ELSE c.species_id
        END)))
     LEFT JOIN public.catch_picture_joined_urls cpju ON ((cpju.catch_id = c.id)))
     LEFT JOIN public.species es ON ((es.id = t.expected_species_id))
     LEFT JOIN public.trip_expected_species_codes tec ON ((tec.trip_id = t.id));

CREATE OR REPLACE VIEW public.personal_catchs_export AS
 SELECT l.export_as AS nom_du_site,
    to_char(t.begin_timestamp, 'DD/MM/YYYY'::text) AS date_de_la_sortie,
    u.id AS id_login,
    to_char(t.begin_timestamp, 'MM'::text) AS mois_de_la_sortie,
    to_char(t.begin_timestamp, 'YYYY'::text) AS annee_de_la_sortie,
        CASE t.type
            WHEN 'Craft'::public.trip_type THEN 'embarcation'::text
            WHEN 'Border'::public.trip_type THEN 'bord'::text
            ELSE NULL::text
        END AS type_de_peche,
    t.name AS nom_de_la_sortie,
    tsn.species AS espece_recherchee,
    to_char(t.begin_timestamp, 'HH24:MI:SS'::text) AS debut_de_peche,
    to_char(t.end_timestamp, 'HH24:MI:SS'::text) AS fin_de_peche,
    (t.end_timestamp - t.begin_timestamp) AS duree_de_la_sortie,
    ttn.techniques AS technique_de_peche_par_sortie,
    ct.export_as AS technique_de_peche_par_capture,
    s.export_as AS espece_capturee,
    (c.size * 10) AS longueur_totale_du_poisson,
    (c.automatic_measure * 10) AS longueur_totale_du_poisson_calculee,
    c.weight AS poids_du_poisson,
    public.st_y(c."position") AS latitude_de_la_capture,
    public.st_x(c."position") AS longitude_de_la_capture,
    public.st_y(t.begin_position) AS latitude_debut_de_peche,
    public.st_x(t.begin_position) AS longitude_debut_de_peche,
    public.st_y(t.end_position) AS latitude_fin_de_peche,
    public.st_x(t.end_position) AS longitude_fin_de_peche,
        CASE c.kept
            WHEN true THEN 'non'::text
            WHEN false THEN 'oui'::text
            ELSE NULL::text
        END AS poisson_relache,
    cpju.urls AS url_photos,
    c.sample_id AS id_prelevement,
    w.export_as AS conditions_meteo,
    c.description AS commentaires,
        CASE t.mode
            WHEN 'Live'::public.trip_mode THEN 'En direct'::text
            WHEN 'Afterwards'::public.trip_mode THEN 'A posteriori'::text
            ELSE NULL::text
        END AS mode_de_peche,
    c.quantity AS nombre_de_poissons,
    c.department AS departement,
    make_interval(mins => t.pause_minutes) AS duree_des_pauses,
    ((t.end_timestamp - t.begin_timestamp) - make_interval(mins => t.pause_minutes)) AS duree_de_peche_effective
   FROM (((((((((public.trip t
     JOIN public.water_entity l ON ((l.id = t.water_entity_id)))
     LEFT JOIN public.fishola_user u ON ((u.id = t.owner_id)))
     LEFT JOIN public.trip_species_names tsn ON ((tsn.trip_id = t.id)))
     LEFT JOIN public.trip_techniques_names ttn ON ((ttn.trip_id = t.id)))
     LEFT JOIN public.weather w ON ((w.id = t.weather_id)))
     LEFT JOIN public.catch c ON ((t.id = c.trip_id)))
     LEFT JOIN public.technique ct ON ((ct.id = c.technique_id)))
     LEFT JOIN public.species s ON ((s.id = c.species_id)))
     LEFT JOIN public.catch_picture_joined_urls cpju ON ((cpju.catch_id = c.id)))
  WHERE (t.hidden = false);
