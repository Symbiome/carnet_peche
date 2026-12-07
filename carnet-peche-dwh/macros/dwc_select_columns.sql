{% macro dwc_select_columns(relation_alias, populated_columns) -%}
    {#-
        Select list matching the model's enforced DwC-DP contract.

        Columns listed in `populated_columns` are read from `relation_alias`;
        every other contract column is emitted as a typed NULL, so models only
        spell out the Darwin Core terms they actually fill. A populated column
        missing from the contract is a compilation error (typo guard).
    -#}
    {%- if execute -%}
        {%- for column_name in populated_columns if column_name not in model.columns -%}
            {{ exceptions.raise_compiler_error("Column '" ~ column_name ~ "' is not in the DwC-DP contract of " ~ model.name) }}
        {%- endfor -%}
    {%- endif -%}
    {%- for column_name, column in model.columns.items() %}
        {% if column_name in populated_columns -%}
            {{ relation_alias }}.{{ column_name }}
        {%- else -%}
            null::{{ column.data_type }} as {{ column_name }}
        {%- endif %}{{ "," if not loop.last }}
    {%- endfor %}
{%- endmacro %}
