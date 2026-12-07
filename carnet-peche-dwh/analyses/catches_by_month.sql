-- Catches per month (local time of the trip), all departments together.
-- A catch line (occurrence) can hold several fish: individuals sums
-- organism_quantity, a line without quantity counting as one fish.
-- Trips without any catch still count in trips.
with trip as (
    select
        event_id as trip_event_id,
        make_date(year, month, 1) as month
    from dwh.event
    where event_type = 'SiteVisit'
),

trip_catch as (
    select
        catch_event.parent_event_id as trip_event_id,
        o.recorded_by_id,
        o.scientific_name,
        coalesce(nullif(o.organism_quantity, '')::integer, 1) as individuals
    from dwh.event as catch_event
    inner join dwh.occurrence as o on o.event_id = catch_event.event_id
    where catch_event.event_type = 'Observation'
)

select
    t.month,
    count(distinct t.trip_event_id) as trips,
    count(distinct t.trip_event_id) filter (where c.trip_event_id is not null) as trips_with_catch,
    count(distinct c.recorded_by_id) as anglers_with_catch,
    count(c.trip_event_id) as catch_lines,
    coalesce(sum(c.individuals), 0) as individuals,
    count(distinct c.scientific_name) as species
from trip as t
left join trip_catch as c on c.trip_event_id = t.trip_event_id
group by t.month
order by t.month
