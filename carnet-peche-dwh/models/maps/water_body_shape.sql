-- Outline of every fished water body, for the map of the "CPUE par
-- département" Superset dashboard (deck.gl Polygon chart). Public BD TOPO
-- reference data: no personal data.
--
-- One row per (department, water body, polygon part): the chart draws one
-- simple polygon per row, so multipolygons are split. The department is the
-- trip department, as event.county.
--
-- Lakes are kept whole: department outlines follow the shore of the large
-- lakes (Léman), so clipping would leave slivers. Rivers are clipped to the
-- department widened by map_department_margin_m, so that the Rhône only shows
-- its stretch in the selected department, border stretches included; a river
-- that does not reach the department at all (trip attributed to a river just
-- across the border) is kept whole. Rivers and point water bodies are then
-- widened into a ribbon of map_river_half_width_m metres on each side, so
-- that they can be coloured like lakes.
{{ config(indexes=[{'columns': ['department', 'location_id']}]) }}

with fished_water_body as (
    select distinct
        department_code,
        department_name,
        water_entity_id,
        water_body_reference_id
    from {{ ref('stg_trip') }}
    where water_entity_id is not null and department_code is not null
),

water_body as (
    select
        f.department_code,
        f.department_name,
        f.water_body_reference_id,
        w.geom,
        st_dimension(w.geom) = 2 as is_surface
    from fished_water_body as f
    inner join {{ source('carnet_peche', 'water_entity') }} as w on w.id = f.water_entity_id
    where w.geom is not null
),

widened_department as (
    select
        d.code,
        st_buffer(
            st_simplifypreservetopology(d.geom, 0.0001)::geography,
            {{ var('map_department_margin_m') }}
        )::geometry as geom
    from {{ source('carnet_peche', 'departement') }} as d
    where d.code in (select department_code from water_body where not is_surface)
),

line_in_department as (
    select
        w.department_name,
        w.water_body_reference_id,
        st_intersection(w.geom, d.geom) as clipped_geom,
        w.geom as full_geom
    from water_body as w
    inner join widened_department as d on d.code = w.department_code
    where not w.is_surface
),

surface as (
    select department_name, water_body_reference_id, geom
    from water_body
    where is_surface
    union all
    select
        department_name,
        water_body_reference_id,
        st_buffer(
            (case when st_isempty(clipped_geom) then full_geom else clipped_geom end)::geography,
            {{ var('map_river_half_width_m') }}
        )::geometry
    from line_in_department
),

part as (
    select
        department_name,
        water_body_reference_id,
        st_dump(st_simplifypreservetopology(geom, 0.0001)) as dumped
    from surface
)

select
    department_name as department,
    water_body_reference_id as location_id,
    coalesce((dumped).path[1], 1) as part,
    st_asgeojson((dumped).geom, 5) as polygon
from part
where geometrytype((dumped).geom) = 'POLYGON'
