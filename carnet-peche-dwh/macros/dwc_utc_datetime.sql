{% macro dwc_utc_datetime(local_timestamp_expression) -%}
    {#-
        ISO 8601 UTC datetime (`2026-07-14T05:30:00Z`) from an application
        timestamp, stored without time zone in Europe/Paris local time.
    -#}
    to_char(
        ({{ local_timestamp_expression }}) AT TIME ZONE 'Europe/Paris' AT TIME ZONE 'UTC',
        'YYYY-MM-DD"T"HH24:MI:SS"Z"'
    )
{%- endmacro %}
