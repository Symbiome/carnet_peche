-- One DwC-DP Protocol per data collection method (public.collection_method).
-- Labels from docs/mapping-darwin-core.md.
with collection_method_protocol (protocol_id, protocol_name, protocol_description) as (
    values
        ('carnet-peche:saisie_pecheur', 'Application pêcheur',
            'Déclaration du pêcheur dans l''application Carnet de pêche'),
        ('carnet-peche:enquete', 'Enquête terrain',
            'Enquête de pêche en action (creel survey)'),
        ('carnet-peche:enquete_souvenir', 'Enquête - sortie souvenir',
            'Enquête de pêche, déclaration d''une sortie passée'),
        ('carnet-peche:carnet_volontaire', 'Carnet volontaire',
            'Carnet de pêche volontaire'),
        ('carnet-peche:carnet_obligatoire', 'Carnet obligatoire',
            'Carnet de pêche obligatoire')
)

select
    {{ dwc_select_columns('p', ['protocol_id', 'protocol_type', 'protocol_name', 'protocol_description']) }}
from (
    select
        protocol_id,
        'samplingProtocol' as protocol_type,
        protocol_name,
        protocol_description
    from collection_method_protocol
) as p
