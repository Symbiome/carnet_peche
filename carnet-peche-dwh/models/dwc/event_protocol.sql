-- Links each fishing trip event to the protocol of its collection method.
select
    {{ dwc_select_columns('ep', ['event_id', 'protocol_id']) }}
from (
    select
        'trip:' || trip_id as event_id,
        'carnet-peche:' || collection_method as protocol_id
    from {{ ref('stg_trip') }}
    where collection_method is not null
) as ep
