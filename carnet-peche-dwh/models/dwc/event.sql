-- DwC-DP events, three levels deep:
--   session (survey session or logbook session_ref)  > trip  > catch.
-- A catch is its own event so that its exact position and time are kept:
-- in DwC-DP an occurrence has no location, its event does. A catch without
-- GPS position inherits the trip's; a trip without one falls back to the
-- water body reference point (georeference_sources tells which).
{%- set populated_columns = [
    'event_id', 'parent_event_id', 'event_type', 'dataset_name', 'field_number',
    'event_date', 'year', 'month', 'day', 'start_day_of_year', 'end_day_of_year',
    'habitat', 'location_id', 'water_body', 'country', 'country_code', 'county',
    'minimum_elevation_in_meters', 'maximum_elevation_in_meters',
    'decimal_latitude', 'decimal_longitude', 'geodetic_datum', 'georeference_sources'
] %}

with trip as (
    select
        *,
        'session:' || collection_method || ':' || session_code as session_event_id,
        coalesce(end_timestamp, begin_timestamp) as last_timestamp,
        {{ dwc_utc_datetime('begin_timestamp') }}
            || coalesce('/' || {{ dwc_utc_datetime('end_timestamp') }}, '') as trip_event_date,
        water_body_kind || coalesce(' - ' || water_body_nature, '') as habitat,
        round(water_body_altitude::numeric, 1) as elevation
    from {{ ref('stg_trip') }}
),

session_event as (
    select
        session_event_id as event_id,
        null::text as parent_event_id,
        'Survey' as event_type,
        session_code as field_number,
        to_char(min(begin_timestamp), 'YYYY-MM-DD')
            || coalesce(nullif('/' || to_char(max(last_timestamp), 'YYYY-MM-DD'), '/' || to_char(min(begin_timestamp), 'YYYY-MM-DD')), '')
            as event_date,
        min(begin_timestamp) as first_timestamp,
        max(last_timestamp) as last_timestamp,
        case when count(distinct water_body_reference_id) = 1 then max(water_body_reference_id) end as location_id,
        case when count(distinct water_body_reference_id) = 1 then max(water_body_name) end as water_body,
        case when count(distinct water_body_reference_id) = 1 then max(habitat) end as habitat,
        case when count(distinct department_name) = 1 then max(department_name) end as county,
        case when count(distinct water_body_reference_id) = 1 then max(elevation) end as elevation,
        null::numeric as decimal_latitude,
        null::numeric as decimal_longitude,
        null::text as georeference_sources
    from trip
    where session_code is not null
    group by session_event_id, session_code
),

trip_event as (
    select
        'trip:' || trip_id as event_id,
        session_event_id as parent_event_id,
        'SiteVisit' as event_type,
        null::text as field_number,
        trip_event_date as event_date,
        begin_timestamp as first_timestamp,
        last_timestamp,
        water_body_reference_id as location_id,
        water_body_name as water_body,
        habitat,
        department_name as county,
        elevation,
        latitude::numeric as decimal_latitude,
        longitude::numeric as decimal_longitude,
        position_source as georeference_sources
    from trip
),

catch_event as (
    select
        'catch:' || c.catch_id as event_id,
        'trip:' || t.trip_id as parent_event_id,
        'Observation' as event_type,
        null::text as field_number,
        coalesce({{ dwc_utc_datetime('c.catch_timestamp') }}, t.trip_event_date) as event_date,
        coalesce(c.catch_timestamp, t.begin_timestamp) as first_timestamp,
        coalesce(c.catch_timestamp, t.last_timestamp) as last_timestamp,
        t.water_body_reference_id as location_id,
        t.water_body_name as water_body,
        t.habitat,
        t.department_name as county,
        t.elevation,
        coalesce(c.latitude, t.latitude)::numeric as decimal_latitude,
        coalesce(c.longitude, t.longitude)::numeric as decimal_longitude,
        case when c.latitude is not null then 'catch_gps' else t.position_source end as georeference_sources
    from {{ ref('stg_catch') }} as c
    inner join trip as t on t.trip_id = c.trip_id
),

all_events as (
    select * from session_event
    union all
    select * from trip_event
    union all
    select * from catch_event
)

select
    {{ dwc_select_columns('e', populated_columns) }}
from (
    select
        event_id,
        parent_event_id,
        event_type,
        '{{ var("dataset_name") }}' as dataset_name,
        field_number,
        event_date,
        extract(year from first_timestamp)::smallint as year,
        extract(month from first_timestamp)::smallint as month,
        extract(day from first_timestamp)::smallint as day,
        extract(doy from first_timestamp)::smallint as start_day_of_year,
        extract(doy from last_timestamp)::smallint as end_day_of_year,
        habitat,
        location_id,
        water_body,
        'France' as country,
        'FR'::char(2) as country_code,
        county,
        elevation as minimum_elevation_in_meters,
        elevation as maximum_elevation_in_meters,
        decimal_latitude,
        decimal_longitude,
        case when decimal_latitude is not null then 'EPSG:4326' end as geodetic_datum,
        georeference_sources
    from all_events
) as e
