-- Catch per unit effort (fish per fishing hour) per month.
-- Effort = trip duration, read from the trip event_date interval
-- (begin/end, ISO 8601 UTC). Trips without an end, or lasting 0 h or more
-- than 24 h, are left out as unusable effort. Zero-catch trips are kept:
-- they lower the CPUE, as they should.
--   cpue_overall      : total fish / total hours (ratio of sums, robust)
--   cpue_trip_median  : median of the per-trip CPUE (typical trip)
with trip as (
    select
        event_id as trip_event_id,
        make_date(year, month, 1) as month,
        extract(epoch from (
            nullif(split_part(event_date, '/', 2), '')::timestamptz
            - split_part(event_date, '/', 1)::timestamptz
        )) / 3600.0 as fishing_hours
    from dwh.event
    where event_type = 'SiteVisit'
),

trip_individuals as (
    select
        catch_event.parent_event_id as trip_event_id,
        sum(coalesce(nullif(o.organism_quantity, '')::integer, 1)) as individuals
    from dwh.event as catch_event
    inner join dwh.occurrence as o on o.event_id = catch_event.event_id
    where catch_event.event_type = 'Observation'
    group by catch_event.parent_event_id
),

trip_effort as (
    select
        t.month,
        t.fishing_hours,
        coalesce(i.individuals, 0) as individuals
    from trip as t
    left join trip_individuals as i on i.trip_event_id = t.trip_event_id
    where t.fishing_hours > 0 and t.fishing_hours <= 24
)

select
    month,
    count(*) as trips,
    round(sum(fishing_hours)::numeric, 1) as fishing_hours,
    sum(individuals) as individuals,
    round((sum(individuals) / sum(fishing_hours))::numeric, 2) as cpue_overall,
    round((percentile_cont(0.5) within group (order by individuals / fishing_hours))::numeric, 2)
        as cpue_trip_median
from trip_effort
group by month
order by month
