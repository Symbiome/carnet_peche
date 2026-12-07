-- Catches and catch per unit effort per department (event.county).
-- Same rules as cpue_by_month.sql: effort only from trips lasting
-- 0-24 h, zero-catch trips kept, a catch line without quantity = one fish.
-- Catch counts use every trip; CPUE columns use only trips with usable effort.
with trip as (
    select
        event_id as trip_event_id,
        coalesce(county, 'Non renseigné') as department,
        extract(epoch from (
            nullif(split_part(event_date, '/', 2), '')::timestamptz
            - split_part(event_date, '/', 1)::timestamptz
        )) / 3600.0 as fishing_hours
    from dwh.event
    where event_type = 'SiteVisit'
),

catch_line as (
    select
        catch_event.parent_event_id as trip_event_id,
        o.recorded_by_id,
        o.scientific_name,
        coalesce(nullif(o.organism_quantity, '')::integer, 1) as individuals
    from dwh.event as catch_event
    inner join dwh.occurrence as o on o.event_id = catch_event.event_id
    where catch_event.event_type = 'Observation'
),

trip_individuals as (
    select trip_event_id, count(*) as catch_lines, sum(individuals) as individuals
    from catch_line
    group by trip_event_id
),

department_diversity as (
    select
        t.department,
        count(distinct c.recorded_by_id) as anglers_with_catch,
        count(distinct c.scientific_name) as species
    from catch_line as c
    inner join trip as t on t.trip_event_id = c.trip_event_id
    group by t.department
),

trip_summary as (
    select
        t.department,
        t.fishing_hours,
        t.fishing_hours > 0 and t.fishing_hours <= 24 as has_usable_effort,
        coalesce(i.catch_lines, 0) as catch_lines,
        coalesce(i.individuals, 0) as individuals
    from trip as t
    left join trip_individuals as i on i.trip_event_id = t.trip_event_id
),

department_effort as (
    select
        department,
        count(*) as trips,
        sum(catch_lines) as catch_lines,
        sum(individuals) as individuals,
        sum(fishing_hours) filter (where has_usable_effort) as fishing_hours,
        sum(individuals) filter (where has_usable_effort) as individuals_with_effort,
        percentile_cont(0.5) within group (order by individuals / fishing_hours)
            filter (where has_usable_effort) as cpue_trip_median
    from trip_summary
    group by department
)

select
    e.department,
    e.trips,
    coalesce(d.anglers_with_catch, 0) as anglers_with_catch,
    e.catch_lines,
    e.individuals,
    coalesce(d.species, 0) as species,
    round(e.fishing_hours::numeric, 1) as fishing_hours,
    round((e.individuals_with_effort / e.fishing_hours)::numeric, 2) as cpue_overall,
    round(e.cpue_trip_median::numeric, 2) as cpue_trip_median
from department_effort as e
left join department_diversity as d on d.department = e.department
order by e.individuals desc, e.department
