-- Droits du data warehouse Darwin Core, à jouer en superutilisateur sur la
-- base applicative, après les migrations Flyway (les tables lues doivent
-- exister) et après création des rôles dwh_etl et dwh_reader (Ansible,
-- mots de passe du vault). Idempotent. Voir docs/architecture-dwh.md.
--
--   dwh_etl    : dbt. Lit uniquement les tables utiles de `public` (pas les
--                emails ni les noms : colonnes id et exclude_from_exports
--                seulement sur fishola_user). Propriétaire du schéma `dwh`.
--   dwh_reader : Superset. Lecture seule de `dwh` ; aucun droit sur les
--                tables de `public` (PUBLIC n'y a que USAGE, pas SELECT).
--                Le SELECT sur les tables de `dwh` est redonné par dbt
--                (config grants) à chaque reconstruction.

CREATE SCHEMA IF NOT EXISTS dwh AUTHORIZATION dwh_etl;
ALTER SCHEMA dwh OWNER TO dwh_etl;

GRANT SELECT ON
    public.trip,
    public.catch,
    public.species,
    public.water_entity,
    public.weather,
    public.departement,
    public.trip_expected_species
TO dwh_etl;
GRANT SELECT (id, exclude_from_exports) ON public.fishola_user TO dwh_etl;

GRANT USAGE ON SCHEMA dwh TO dwh_reader;

ALTER ROLE dwh_reader SET search_path = dwh;
ALTER ROLE dwh_reader SET default_transaction_read_only = on;
ALTER ROLE dwh_reader SET statement_timeout = '60s';
