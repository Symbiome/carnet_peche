-- Fishing trips publishable in the data warehouse, with the angler identifier
-- already pseudonymised. Same exclusions as the OpenAdom export view
-- (catchs_openadom_export): anglers who opted out of exports, and angler
-- entries younger than the embargo. Trips hidden at the angler's request
-- (deletion) are excluded too.
with trip_with_position as (
    select
        t.*,
        case
            when t.begin_latitude is not null and t.begin_longitude is not null then 'trip_start_gps'
            when t.snapped_latitude is not null and t.snapped_longitude is not null then 'trip_snapped_gps'
            when w.latitude is not null and w.longitude is not null then 'water_body_reference_point'
        end as position_source
    from {{ source('carnet_peche', 'trip') }} as t
    left join {{ source('carnet_peche', 'water_entity') }} as w on w.id = t.water_entity_id
)

select
    t.id as trip_id,
    {{ pseudonymise('coalesce(t.owner_id, t.surveyed_angler_id)') }} as angler_hash,
    t.collection_method::text as collection_method,
    t.session_code,
    t.begin_timestamp,
    t.end_timestamp,
    t.pause_minutes,
    t.rod_count,
    t.all_species,
    t.expected_species_id,
    weather.name as weather_name,
    t.position_source,
    case t.position_source
        when 'trip_start_gps' then t.begin_latitude
        when 'trip_snapped_gps' then t.snapped_latitude
        when 'water_body_reference_point' then w.latitude
    end as latitude,
    case t.position_source
        when 'trip_start_gps' then t.begin_longitude
        when 'trip_snapped_gps' then t.snapped_longitude
        when 'water_body_reference_point' then w.longitude
    end as longitude,
    t.water_entity_id,
    coalesce(w.bdtopo_cleabs, w.water_entity_code) as water_body_reference_id,
    w.name as water_body_name,
    w.kind::text as water_body_kind,
    w.nature as water_body_nature,
    w.altitude_moyenne as water_body_altitude,
    d.code as department_code,
    d.name as department_name
from trip_with_position as t
left join {{ source('carnet_peche', 'water_entity') }} as w on w.id = t.water_entity_id
left join {{ source('carnet_peche', 'weather') }} as weather on weather.id = t.weather_id
left join {{ source('carnet_peche', 'departement') }} as d
    on d.code = coalesce(t.department, w.department)
left join {{ source('carnet_peche', 'fishola_user') }} as u on u.id = t.owner_id
where not t.hidden
    and (t.owner_id is null or u.exclude_from_exports = false)
    and (
        t.collection_method is distinct from 'saisie_pecheur'
        or t.created_on < (now() - interval '{{ var("angler_entry_embargo") }}') at time zone 'Europe/Paris'
    )
