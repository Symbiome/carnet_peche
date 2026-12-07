-- Species targeted by the angler during a trip, one row per species.
{%- set populated_columns = [
    'survey_target_id', 'survey_id', 'survey_target_type', 'survey_target_value',
    'survey_target_value_iri', 'survey_target_value_source', 'include_or_exclude'
] %}

select
    {{ dwc_select_columns('st', populated_columns) }}
from (
    select
        'survey:' || trip_id || ':taxon:' || species_id as survey_target_id,
        'survey:' || trip_id as survey_id,
        'taxon' as survey_target_type,
        coalesce(species_scientific_name, species_vernacular_name) as survey_target_value,
        'https://inpn.mnhn.fr/espece/cd_nom/' || species_taxref_code as survey_target_value_iri,
        case when species_taxref_code is not null then 'TAXREF' end as survey_target_value_source,
        'include' as include_or_exclude
    from {{ ref('stg_trip_target_species') }}
) as st
