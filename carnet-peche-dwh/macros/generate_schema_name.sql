{% macro generate_schema_name(custom_schema_name, node) -%}
    {#-
        Use the configured schema name as is (`dwh`) instead of dbt's default
        `<target_schema>_<custom_schema>` concatenation.
    -#}
    {{ (custom_schema_name or target.schema) | trim }}
{%- endmacro %}
