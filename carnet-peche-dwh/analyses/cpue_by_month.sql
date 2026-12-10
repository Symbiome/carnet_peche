-- Catch per unit effort (fish per fishing hour) per month.
-- Effort = effective fishing hours of the trip (duration minus pauses, #381),
-- read from survey.event_duration_value. Trips without a duration, or fishing
-- 0 h or more than 24 h, are left out as unusable effort. Zero-catch trips are kept:
-- they lower the CPUE, as they should.
--   cpue_overall      : total fish / total hours (ratio of sums, robust)
--   cpue_trip_median  : median of the per-trip CPUE (typical trip)
with trip as (
    select
        e.event_id as trip_event_id,
        make_date(year, month, 1) as month,
        s.event_duration_value as fishing_hours
    from dwh.event as e
    left join dwh.survey as s on s.event_id = e.event_id
    where e.event_type = 'SiteVisit'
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
