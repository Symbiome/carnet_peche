-- One DwC-DP Survey per fishing trip: the sampling effort that turns catches
-- into catch-per-unit-effort data (duration, number of rods, weather).
-- The survey duration is the effective fishing time: trip duration minus its
-- pauses (#381). The trip's begin and end stay in event.event_date.
{%- set populated_columns = [
    'survey_id', 'event_id', 'reported_weather', 'event_duration_value', 'event_duration_unit',
    'taxon_completeness_reported', 'verbatim_target_scope', 'protocol_names', 'is_abundance_reported',
    'sampling_performed_by_id', 'is_sampling_effort_reported', 'sampling_effort_value',
    'sampling_effort_unit'
] %}

with trip as (
    select
        t.*,
        p.protocol_name,
        case
            when t.end_timestamp >= t.begin_timestamp
                then round(greatest(
                    (extract(epoch from t.end_timestamp - t.begin_timestamp) - t.pause_minutes * 60) / 3600, 0
                )::numeric, 2)
        end as duration_hours
    from {{ ref('stg_trip') }} as t
    left join {{ ref('protocol') }} as p on p.protocol_id = 'carnet-peche:' || t.collection_method
),

target_scope as (
    select
        trip_id,
        string_agg(coalesce(species_scientific_name, species_vernacular_name), ', '
            order by coalesce(species_scientific_name, species_vernacular_name)) as targeted_species
    from {{ ref('stg_trip_target_species') }}
    group by trip_id
)

select
    {{ dwc_select_columns('s', populated_columns) }}
from (
    select
        'survey:' || t.trip_id as survey_id,
        'trip:' || t.trip_id as event_id,
        t.weather_name as reported_weather,
        t.duration_hours as event_duration_value,
        case when t.duration_hours is not null then 'hours' end as event_duration_unit,
        'not reported' as taxon_completeness_reported,
        case when t.all_species then 'all species' else ts.targeted_species end as verbatim_target_scope,
        t.protocol_name as protocol_names,
        true as is_abundance_reported,
        t.angler_hash as sampling_performed_by_id,
        t.rod_count is not null and t.duration_hours is not null as is_sampling_effort_reported,
        t.rod_count * t.duration_hours as sampling_effort_value,
        case when t.rod_count is not null and t.duration_hours is not null then 'rod-hours' end
            as sampling_effort_unit
    from trip as t
    left join target_scope as ts on ts.trip_id = t.trip_id
) as s
