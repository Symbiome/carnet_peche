-- Catches of publishable trips, with operator corrections applied (edited
-- species, length and weight win over the angler's entry, as in the export
-- views). Catches flagged exclude_from_exports are left out.
select
    c.id as catch_id,
    c.trip_id,
    c.catch_timestamp,
    c.latitude,
    c.longitude,
    c.quantity,
    c.kept,
    c.size_class,
    c.trout_origin::text as trout_origin,
    c.is_tagged,
    c.certainty::text as certainty,
    c.validated_at,
    nullif(case when c.edited_size > 0 then c.edited_size else c.size * 10 end, 0) as total_length_mm,
    nullif(c.automatic_measure * 10, 0) as automatic_total_length_mm,
    nullif(case when c.edited_weight > 0 then c.edited_weight else c.weight end, 0) as weight_g,
    nullif(c.lot_min_size_cm * 10, 0) as lot_min_total_length_mm,
    nullif(c.lot_max_size_cm * 10, 0) as lot_max_total_length_mm,
    s.name as species_vernacular_name,
    s.scientific_name as species_scientific_name,
    s.code_espece as species_code,
    s.code_taxon_sandre as species_sandre_code,
    s.code_taxref as species_taxref_code
from {{ source('carnet_peche', 'catch') }} as c
inner join {{ ref('stg_trip') }} as t on t.trip_id = c.trip_id
left join {{ source('carnet_peche', 'species') }} as s
    on s.id = coalesce(c.edited_species_id, c.species_id)
where c.exclude_from_exports is not true
