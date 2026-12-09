-- Jeu de données Superset « cpue_departement_sortie_espece » du tableau de bord
-- CPUE par département. Mêmes règles que cpue_sortie_espece.sql : une ligne par
-- sortie à l'effort exploitable (durée connue, 0-24 h) et par espèce capturée
-- au moins une fois dans le data warehouse, 0 poisson si l'espèce n'a pas été
-- prise lors de la sortie ; les métriques divisent les heures par
-- COUNT(DISTINCT species) pour ne compter chaque sortie qu'une fois.
--
-- water_body_effort_rank classe les milieux d'un département par heures de
-- pêche décroissantes, toutes années et toutes espèces confondues (1 = le plus
-- pêché ; égalité départagée par identifiant de milieu). Il ne dépend donc pas
-- des filtres du tableau de bord : la liste des milieux les plus pêchés reste
-- la même quand on change d'année ou d'espèce. NULL pour une sortie sans milieu.
--
-- water_body_label est le nom du milieu, suivi de son identifiant BD TOPO quand
-- deux milieux d'un même département portent le même nom ; location_id est
-- cet identifiant (jointure avec les contours de dwh.water_body_shape pour la
-- carte).
with trip as (
    select
        event_id as trip_event_id,
        year,
        make_date(year, month, 1) as month,
        coalesce(county, 'Non renseigné') as department,
        location_id,
        coalesce(water_body, location_id) as water_body,
        case
            when habitat like 'STILL%' then 'Plan d''eau'
            when habitat like 'FLOWING%' then 'Cours d''eau'
            else 'Non renseigné'
        end as water_body_type,
        extract(epoch from (
            nullif(split_part(event_date, '/', 2), '')::timestamptz
            - split_part(event_date, '/', 1)::timestamptz
        )) / 3600.0 as fishing_hours
    from dwh.event
    where event_type = 'SiteVisit'
),

usable_trip as (
    select *
    from trip
    where fishing_hours > 0 and fishing_hours <= 24
),

water_body_effort as (
    select
        department,
        location_id,
        max(water_body) as water_body,
        sum(fishing_hours) as fishing_hours
    from usable_trip
    where location_id is not null
    group by department, location_id
),

water_body_rank as (
    select
        department,
        location_id,
        row_number() over (
            partition by department order by fishing_hours desc, location_id
        ) as effort_rank,
        case
            when count(*) over (partition by department, water_body) > 1
                then water_body || ' (' || location_id || ')'
            else water_body
        end as water_body_label
    from water_body_effort
),

catch_line as (
    select
        catch_event.parent_event_id as trip_event_id,
        coalesce(o.vernacular_name, o.scientific_name, 'Non renseignée') as species,
        coalesce(nullif(o.organism_quantity, '')::integer, 1) as individuals
    from dwh.event as catch_event
    inner join dwh.occurrence as o on o.event_id = catch_event.event_id
    where catch_event.event_type = 'Observation'
),

species as (
    select distinct species from catch_line
),

trip_species_catch as (
    select trip_event_id, species, sum(individuals) as individuals
    from catch_line
    group by trip_event_id, species
)

select
    t.trip_event_id,
    t.year,
    t.month,
    t.department,
    t.location_id,
    coalesce(r.water_body_label, 'Milieu non renseigné') as water_body,
    t.water_body_type,
    r.effort_rank as water_body_effort_rank,
    s.species,
    t.fishing_hours,
    coalesce(c.individuals, 0) as individuals
from usable_trip as t
cross join species as s
left join trip_species_catch as c
    on c.trip_event_id = t.trip_event_id and c.species = s.species
left join water_body_rank as r
    on r.department = t.department and r.location_id = t.location_id
