-- Species targeted by each publishable trip: the multi-species list
-- (trip_expected_species) plus the legacy single expected_species_id.
with targeted as (
    select trip_id, species_id
    from {{ source('carnet_peche', 'trip_expected_species') }}
    union
    select trip_id, expected_species_id
    from {{ ref('stg_trip') }}
    where expected_species_id is not null
)

select
    t.trip_id,
    s.id as species_id,
    s.name as species_vernacular_name,
    s.scientific_name as species_scientific_name,
    s.code_taxref as species_taxref_code
from targeted as t
inner join {{ ref('stg_trip') }} as trip on trip.trip_id = t.trip_id
inner join {{ source('carnet_peche', 'species') }} as s on s.id = t.species_id
