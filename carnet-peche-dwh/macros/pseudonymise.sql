{% macro pseudonymise(identifier_expression) -%}
    {#-
        Salted SHA-256 of an angler identifier, as lowercase hex.

        The salt (DWH_ANGLER_HASH_SALT, Ansible vault) never reaches the
        `dwh` schema: without it, a hash cannot be matched back to an account
        even by someone holding the list of application identifiers.
        Returns NULL when the identifier is NULL.
    -#}
    encode(
        sha256(convert_to(({{ identifier_expression }})::text || '{{ env_var("DWH_ANGLER_HASH_SALT") }}', 'UTF8')),
        'hex'
    )
{%- endmacro %}
