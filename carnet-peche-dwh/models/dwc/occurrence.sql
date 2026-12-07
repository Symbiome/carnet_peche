-- One DwC-DP Occurrence per catch line (a single fish or a lot of fish of
-- the same species), attached to its catch event. occurrence_id is the
-- application catch identifier, as id_capture in the OpenAdom export.
{%- set populated_columns = [
    'occurrence_id', 'event_id', 'recorded_by_id', 'organism_quantity', 'organism_quantity_type',
    'degree_of_establishment', 'occurrence_status', 'organism_scope', 'taxon_formula',
    'date_identified', 'identification_verification_status', 'taxon_id', 'scientific_name_id',
    'scientific_name', 'vernacular_name'
] %}

select
    {{ dwc_select_columns('o', populated_columns) }}
from (
    select
        c.catch_id::text as occurrence_id,
        'catch:' || c.catch_id as event_id,
        t.angler_hash as recorded_by_id,
        c.quantity::text as organism_quantity,
        case when c.quantity is not null then 'individuals' end as organism_quantity_type,
        case when c.trout_origin = 'deversement' then 'released' end as degree_of_establishment,
        'present' as occurrence_status,
        'multicellular organism' as organism_scope,
        'A' as taxon_formula,
        to_char(c.validated_at, 'YYYY-MM-DD') as date_identified,
        case when c.validated_at is not null then 'validated' else lower(c.certainty) end
            as identification_verification_status,
        coalesce('sandre:' || c.species_sandre_code, 'carnet-peche:' || c.species_code) as taxon_id,
        'https://inpn.mnhn.fr/espece/cd_nom/' || c.species_taxref_code as scientific_name_id,
        c.species_scientific_name as scientific_name,
        c.species_vernacular_name as vernacular_name
    from {{ ref('stg_catch') }} as c
    inner join {{ ref('stg_trip') }} as t on t.trip_id = c.trip_id
) as o
