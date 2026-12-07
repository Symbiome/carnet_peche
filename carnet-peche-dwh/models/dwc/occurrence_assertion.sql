-- Catch measurements as DwC-DP OccurrenceAssertions, one row per measured
-- value: total length and weight (operator corrections applied), length
-- measured on the photo, release, lot size bounds, size class, tag.
{%- set populated_columns = [
    'occurrence_id', 'assertion_id', 'assertion_type', 'assertion_value',
    'assertion_value_numeric', 'assertion_unit', 'assertion_unit_iri'
] %}
{%- set millimetre_iri = 'http://vocab.nerc.ac.uk/collection/P06/current/UXMM/' %}
{%- set gram_iri = 'http://vocab.nerc.ac.uk/collection/P06/current/UGRM/' %}

select
    {{ dwc_select_columns('a', populated_columns) }}
from (
    select
        c.catch_id::text as occurrence_id,
        c.catch_id || ':' || m.assertion_key as assertion_id,
        m.assertion_type,
        coalesce(m.value_text, m.value_numeric::text) as assertion_value,
        m.value_numeric as assertion_value_numeric,
        m.unit as assertion_unit,
        m.unit_iri as assertion_unit_iri
    from {{ ref('stg_catch') }} as c
    cross join lateral (
        values
            ('total_length', 'total length', null, c.total_length_mm::numeric, 'mm', '{{ millimetre_iri }}'),
            ('photo_total_length', 'total length measured on photo', null, c.automatic_total_length_mm::numeric,
                'mm', '{{ millimetre_iri }}'),
            ('weight', 'weight', null, c.weight_g::numeric, 'g', '{{ gram_iri }}'),
            ('released', 'released', (not c.kept)::text, null, null, null),
            ('lot_min_total_length', 'lot minimum total length', null, c.lot_min_total_length_mm::numeric,
                'mm', '{{ millimetre_iri }}'),
            ('lot_max_total_length', 'lot maximum total length', null, c.lot_max_total_length_mm::numeric,
                'mm', '{{ millimetre_iri }}'),
            ('size_class', 'size class', c.size_class, null, null, null),
            ('tagged', 'tagged', c.is_tagged::text, null, null, null)
    ) as m (assertion_key, assertion_type, value_text, value_numeric, unit, unit_iri)
    where m.value_text is not null or m.value_numeric is not null
) as a
