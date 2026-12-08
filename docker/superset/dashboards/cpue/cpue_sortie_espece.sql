-- Jeu de données Superset « cpue_sortie_espece » du tableau de bord CPUE.
-- Une ligne par sortie à l'effort exploitable (durée connue, 0-24 h) et par
-- espèce capturée ou ciblée au moins une fois dans le data warehouse, avec
-- 0 poisson si l'espèce n'a pas été prise lors de la sortie. Ainsi, filtrer une
-- espèce garde les heures de toutes les sorties. Les métriques du jeu de données
-- divisent les heures par COUNT(DISTINCT species) pour ne compter chaque sortie
-- qu'une fois. Mêmes règles que carnet-peche-dwh/analyses/cpue_by_month.sql.
--
-- target_fishing_hours répartit la durée de la sortie à parts égales entre les
-- espèces ciblées par le pêcheur (0 pour les autres) : leur somme donne l'effort
-- par espèce ciblée. Les sorties sans espèce ciblée n'y figurent pas. Le
-- data warehouse ne donne que le nom scientifique des espèces ciblées : leur nom
-- vernaculaire vient des captures de la même espèce, à défaut le nom scientifique.
--
-- department_code est le code ISO 3166-2 du département (FR-74) attendu par la
-- carte de France de Superset (Country Map) : le data warehouse ne garde que le
-- nom du département, rapproché ici des noms de la table departement de l'appli.
with trip as (
    select
        event_id as trip_event_id,
        year,
        make_date(year, month, 1) as month,
        coalesce(county, 'Non renseigné') as department,
        extract(epoch from (
            nullif(split_part(event_date, '/', 2), '')::timestamptz
            - split_part(event_date, '/', 1)::timestamptz
        )) / 3600.0 as fishing_hours
    from dwh.event
    where event_type = 'SiteVisit'
),

department_iso_code as (
    select department, iso_code
    from (values
        ('Ain', 'FR-01'),
        ('Aisne', 'FR-02'),
        ('Allier', 'FR-03'),
        ('Alpes-de-Haute-Provence', 'FR-04'),
        ('Hautes-Alpes', 'FR-05'),
        ('Alpes-Maritimes', 'FR-06'),
        ('Ardèche', 'FR-07'),
        ('Ardennes', 'FR-08'),
        ('Ariège', 'FR-09'),
        ('Aube', 'FR-10'),
        ('Aude', 'FR-11'),
        ('Aveyron', 'FR-12'),
        ('Bouches-du-Rhône', 'FR-13'),
        ('Calvados', 'FR-14'),
        ('Cantal', 'FR-15'),
        ('Charente', 'FR-16'),
        ('Charente-Maritime', 'FR-17'),
        ('Cher', 'FR-18'),
        ('Corrèze', 'FR-19'),
        ('Côte-d''Or', 'FR-21'),
        ('Côtes-d''Armor', 'FR-22'),
        ('Creuse', 'FR-23'),
        ('Dordogne', 'FR-24'),
        ('Doubs', 'FR-25'),
        ('Drôme', 'FR-26'),
        ('Eure', 'FR-27'),
        ('Eure-et-Loir', 'FR-28'),
        ('Finistère', 'FR-29'),
        ('Corse-du-Sud', 'FR-2A'),
        ('Haute-Corse', 'FR-2B'),
        ('Gard', 'FR-30'),
        ('Haute-Garonne', 'FR-31'),
        ('Gers', 'FR-32'),
        ('Gironde', 'FR-33'),
        ('Hérault', 'FR-34'),
        ('Ille-et-Vilaine', 'FR-35'),
        ('Indre', 'FR-36'),
        ('Indre-et-Loire', 'FR-37'),
        ('Isère', 'FR-38'),
        ('Jura', 'FR-39'),
        ('Landes', 'FR-40'),
        ('Loir-et-Cher', 'FR-41'),
        ('Loire', 'FR-42'),
        ('Haute-Loire', 'FR-43'),
        ('Loire-Atlantique', 'FR-44'),
        ('Loiret', 'FR-45'),
        ('Lot', 'FR-46'),
        ('Lot-et-Garonne', 'FR-47'),
        ('Lozère', 'FR-48'),
        ('Maine-et-Loire', 'FR-49'),
        ('Manche', 'FR-50'),
        ('Marne', 'FR-51'),
        ('Haute-Marne', 'FR-52'),
        ('Mayenne', 'FR-53'),
        ('Meurthe-et-Moselle', 'FR-54'),
        ('Meuse', 'FR-55'),
        ('Morbihan', 'FR-56'),
        ('Moselle', 'FR-57'),
        ('Nièvre', 'FR-58'),
        ('Nord', 'FR-59'),
        ('Oise', 'FR-60'),
        ('Orne', 'FR-61'),
        ('Pas-de-Calais', 'FR-62'),
        ('Puy-de-Dôme', 'FR-63'),
        ('Pyrénées-Atlantiques', 'FR-64'),
        ('Hautes-Pyrénées', 'FR-65'),
        ('Pyrénées-Orientales', 'FR-66'),
        ('Bas-Rhin', 'FR-67'),
        ('Haut-Rhin', 'FR-68'),
        ('Rhône', 'FR-69'),
        ('Haute-Saône', 'FR-70'),
        ('Saône-et-Loire', 'FR-71'),
        ('Sarthe', 'FR-72'),
        ('Savoie', 'FR-73'),
        ('Haute-Savoie', 'FR-74'),
        ('Paris', 'FR-75'),
        ('Seine-Maritime', 'FR-76'),
        ('Seine-et-Marne', 'FR-77'),
        ('Yvelines', 'FR-78'),
        ('Deux-Sèvres', 'FR-79'),
        ('Somme', 'FR-80'),
        ('Tarn', 'FR-81'),
        ('Tarn-et-Garonne', 'FR-82'),
        ('Var', 'FR-83'),
        ('Vaucluse', 'FR-84'),
        ('Vendée', 'FR-85'),
        ('Vienne', 'FR-86'),
        ('Haute-Vienne', 'FR-87'),
        ('Vosges', 'FR-88'),
        ('Yonne', 'FR-89'),
        ('Territoire de Belfort', 'FR-90'),
        ('Essonne', 'FR-91'),
        ('Hauts-de-Seine', 'FR-92'),
        ('Seine-Saint-Denis', 'FR-93'),
        ('Val-de-Marne', 'FR-94'),
        ('Val-d''Oise', 'FR-95'),
        ('Guyane', 'FR-GF'),
        ('Guadeloupe', 'FR-GP'),
        ('Martinique', 'FR-MQ'),
        ('La Réunion', 'FR-RE'),
        ('Mayotte', 'FR-YT')
    ) as d (department, iso_code)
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

vernacular_by_scientific_name as (
    select distinct on (scientific_name) scientific_name, vernacular_name
    from dwh.occurrence
    where scientific_name is not null and vernacular_name is not null
    order by scientific_name, vernacular_name
),

trip_target as (
    select
        s.event_id as trip_event_id,
        coalesce(v.vernacular_name, st.survey_target_value) as species,
        1.0 / count(*) over (partition by s.event_id) as effort_share
    from dwh.survey_target as st
    inner join dwh.survey as s on s.survey_id = st.survey_id
    left join vernacular_by_scientific_name as v
        on v.scientific_name = st.survey_target_value
),

trip_species_target as (
    select trip_event_id, species, sum(effort_share) as effort_share
    from trip_target
    group by trip_event_id, species
),

species as (
    select species from catch_line
    union
    select species from trip_target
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
    d.iso_code as department_code,
    s.species,
    t.fishing_hours,
    coalesce(c.individuals, 0) as individuals,
    t.fishing_hours * coalesce(g.effort_share, 0) as target_fishing_hours
from trip as t
cross join species as s
left join trip_species_catch as c
    on c.trip_event_id = t.trip_event_id and c.species = s.species
left join trip_species_target as g
    on g.trip_event_id = t.trip_event_id and g.species = s.species
left join department_iso_code as d on d.department = t.department
where t.fishing_hours > 0 and t.fishing_hours <= 24
