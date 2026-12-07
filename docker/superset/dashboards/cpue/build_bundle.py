"""Build the Superset import bundles of the CPUE dashboard.

Writes three ZIP files holding the same objects, one per Superset import
menu: ``cpue_datasets.zip`` (Datasets), ``cpue_charts.zip`` (Charts) and
``cpue_dashboard.zip`` (Dashboards). A first import only needs the dashboard
bundle; updating an existing dashboard needs the three, in that order,
because a dashboard import never modifies existing charts or datasets
(DEPLOYMENT.md §7).

Usage: ``python3 build_bundle.py [output_dir]``
"""

import sys
from datetime import datetime, timezone
from pathlib import Path
from zipfile import ZipFile

import yaml

SQL_PATH = Path(__file__).with_name("cpue_sortie_espece.sql")
BUNDLE_ROOT = "cpue_dashboard"
BUNDLE_TYPES = {"datasets": "SqlaTable", "charts": "Slice", "dashboard": "Dashboard"}

DATABASE_UUID = "af0b6e1f-aef5-4856-a71e-9cd790a079d7"
DATASET_UUID = "dda55317-e434-419a-a517-4709cfc5d4cb"
DASHBOARD_UUID = "e2219d84-f813-4bb7-b0ee-ba237e652193"
CHART_UUIDS = {
    "kpi_cpue": "ae8df6a8-710f-4964-89eb-8c1ab0253790",
    "kpi_trips": "dccdf690-5cc9-4400-8130-d32b2dca0327",
    "kpi_hours": "561a21f7-87f4-47d4-ba1c-5ab5edd88ff8",
    "kpi_individuals": "81d0706f-e974-4d44-978a-c9880b0135b0",
    "cpue_by_month": "1f3b650c-7f4d-4ee4-a436-cd884a1b6456",
    "cpue_by_species": "92cb2eff-1ea3-4cb4-a732-3b0ca99cbc0b",
    "cpue_by_department": "486e7eac-b65f-4339-8ec4-a420c60c07f0",
    "department_table": "d7e4bd18-02bc-46c0-8e08-668bbdf3c528",
    "effort_by_target_species": "e2a99f45-6909-45cf-8132-f77036a9bfe9",
    "cpue_map": "ba08224f-9815-41f0-a534-6b0e8e0a3f1f",
}
DATASET_NAME = "cpue_sortie_espece"
DASHBOARD_TITLE = "CPUE — captures par unité d'effort"
CPUE_FORMAT = ".2f"

DATASET_COLUMNS = [
    ("trip_event_id", "TEXT", False, "Sortie"),
    ("year", "SMALLINT", False, "Année"),
    ("month", "DATE", True, "Mois"),
    ("department", "TEXT", False, "Département"),
    ("department_code", "TEXT", False, "Code ISO du département"),
    ("species", "TEXT", False, "Espèce"),
    ("fishing_hours", "NUMERIC", False, "Durée de la sortie (h)"),
    ("individuals", "BIGINT", False, "Poissons capturés"),
    ("target_fishing_hours", "NUMERIC", False, "Heures de pêche ciblant l'espèce"),
]

DATASET_METRICS = [
    (
        "cpue",
        "SUM(individuals) * COUNT(DISTINCT species) / NULLIF(SUM(fishing_hours), 0)",
        "CPUE (poissons / heure)",
        CPUE_FORMAT,
    ),
    ("trips", "COUNT(DISTINCT trip_event_id)", "Sorties", ",d"),
    (
        "fishing_hours",
        "SUM(fishing_hours) / NULLIF(COUNT(DISTINCT species), 0)",
        "Heures de pêche",
        ",.0f",
    ),
    ("individuals", "SUM(individuals)", "Poissons capturés", ",d"),
    (
        "target_fishing_hours",
        "SUM(target_fishing_hours)",
        "Heures de pêche ciblant l'espèce",
        ",.1f",
    ),
]

INTRO_MARKDOWN = """\
## CPUE : captures par unité d'effort

**CPUE = poissons capturés / heures de pêche**, calculée sur les sorties \
dont la durée est connue et comprise entre 0 et 24 h. Les sorties sans \
capture comptent : elles font baisser la CPUE.

Avec un filtre **Espèce**, la CPUE rapporte les poissons de cette espèce \
aux heures de **toutes** les sorties, y compris celles où elle n'a pas été \
prise. Une ligne de capture sans quantité compte pour un poisson.

Le camembert répartit l'effort entre les **espèces ciblées** par les \
pêcheurs (une sortie ciblant deux espèces compte pour moitié à chacune ; \
sorties sans espèce ciblée exclues). **Cliquer sur une espèce** du camembert \
filtre tous les graphiques sur cette espèce.
"""


def database_config():
    """Return the connection config, matched on import by its fixed UUID.

    Returns
    -------
    dict
        Database YAML content; the existing connection is kept unchanged.
    """
    return {
        "database_name": "Carnet de pêche DWH",
        "sqlalchemy_uri": (
            "postgresql+psycopg2://dwh_reader:XXXXXXXXXX@docker_postgres:5432/fishola"
        ),
        "cache_timeout": None,
        "expose_in_sqllab": True,
        "allow_run_async": False,
        "allow_ctas": False,
        "allow_cvas": False,
        "allow_dml": False,
        "allow_csv_upload": False,
        "extra": {"metadata_params": {}, "engine_params": {}},
        "impersonate_user": False,
        "uuid": DATABASE_UUID,
        "version": "1.0.0",
    }


def dataset_columns():
    """Return the column definitions of the CPUE dataset.

    Returns
    -------
    list of dict
        One entry per column of the virtual dataset.
    """
    return [
        {
            "column_name": name,
            "verbose_name": label,
            "is_dttm": is_temporal,
            "is_active": True,
            "type": sql_type,
            "groupby": True,
            "filterable": True,
            "expression": None,
            "description": None,
            "python_date_format": None,
            "advanced_data_type": None,
            "extra": None,
        }
        for name, sql_type, is_temporal, label in DATASET_COLUMNS
    ]


def dataset_metrics():
    """Return the saved metrics of the CPUE dataset.

    Returns
    -------
    list of dict
        One entry per metric, referenced by name in the charts.
    """
    return [
        {
            "metric_name": name,
            "verbose_name": label,
            "metric_type": None,
            "expression": expression,
            "description": None,
            "d3format": number_format,
            "currency": None,
            "extra": None,
            "warning_text": None,
        }
        for name, expression, label, number_format in DATASET_METRICS
    ]


def dataset_config(sql):
    """Return the virtual dataset, one row per usable trip and species.

    Parameters
    ----------
    sql : str
        Query of the virtual dataset.

    Returns
    -------
    dict
        Dataset YAML content.
    """
    return {
        "table_name": DATASET_NAME,
        "main_dttm_col": "month",
        "description": (
            "Une ligne par sortie (durée 0-24 h) et par espèce capturée dans le "
            "data warehouse, 0 poisson si l'espèce n'a pas été prise."
        ),
        "default_endpoint": None,
        "offset": 0,
        "cache_timeout": None,
        "catalog": None,
        "schema": "dwh",
        "sql": sql,
        "params": None,
        "template_params": None,
        "filter_select_enabled": True,
        "fetch_values_predicate": None,
        "extra": None,
        "normalize_columns": False,
        "always_filter_main_dttm": False,
        "folders": None,
        "uuid": DATASET_UUID,
        "metrics": dataset_metrics(),
        "columns": dataset_columns(),
        "version": "1.0.0",
        "database_uuid": DATABASE_UUID,
    }


def chart_config(key, name, viz_type, params):
    """Wrap chart parameters into a chart YAML content.

    Parameters
    ----------
    key : str
        Key of the chart in ``CHART_UUIDS``.
    name : str
        Chart title.
    viz_type : str
        Superset visualisation type.
    params : dict
        Visualisation-specific form data.

    Returns
    -------
    dict
        Chart YAML content.
    """
    base_params = {
        "datasource": f"{DATASET_NAME}__table",
        "viz_type": viz_type,
        "adhoc_filters": [],
        "extra_form_data": {},
        "dashboards": [],
    }
    return {
        "slice_name": name,
        "description": None,
        "certified_by": None,
        "certification_details": None,
        "viz_type": viz_type,
        "params": {**base_params, **params},
        "query_context": None,
        "cache_timeout": None,
        "uuid": CHART_UUIDS[key],
        "version": "1.0.0",
        "dataset_uuid": DATASET_UUID,
    }


def kpi_chart(key, name, metric, subtitle):
    """Return a big number chart showing one saved metric.

    Parameters
    ----------
    key : str
        Key of the chart in ``CHART_UUIDS``.
    name : str
        Chart title.
    metric : str
        Saved metric name.
    subtitle : str
        Text shown under the number.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        key,
        name,
        "big_number_total",
        {
            "metric": metric,
            "subtitle": subtitle,
            "header_font_size": 0.4,
            "subtitle_font_size": 0.15,
            "y_axis_format": "SMART_NUMBER" if metric != "cpue" else CPUE_FORMAT,
        },
    )


def cpue_by_month_chart():
    """Return the monthly CPUE line chart.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        "cpue_by_month",
        "CPUE par mois",
        "echarts_timeseries_line",
        {
            "x_axis": "month",
            "time_grain_sqla": "P1M",
            "metrics": ["cpue"],
            "groupby": [],
            "row_limit": 10000,
            "show_legend": False,
            "markerEnabled": True,
            "markerSize": 6,
            "rich_tooltip": True,
            "x_axis_time_format": "%b %Y",
            "tooltipTimeFormat": "%B %Y",
            "y_axis_format": CPUE_FORMAT,
            "y_axis_title": "Poissons / heure",
            "y_axis_title_margin": 40,
            "y_axis_title_position": "Left",
            "truncateYAxis": False,
        },
    )


def cpue_by_category_chart(key, name, column, number_format):
    """Return a bar chart of the CPUE per category, sorted by CPUE.

    Parameters
    ----------
    key : str
        Key of the chart in ``CHART_UUIDS``.
    name : str
        Chart title.
    column : str
        Category column shown on the axis.
    number_format : str
        D3 format of the CPUE values.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        key,
        name,
        "echarts_timeseries_bar",
        {
            "x_axis": column,
            "metrics": ["cpue"],
            "groupby": [],
            "row_limit": 10000,
            "orientation": "horizontal",
            "x_axis_sort": "cpue",
            "x_axis_sort_asc": True,
            "show_legend": False,
            "show_value": True,
            "rich_tooltip": True,
            "y_axis_format": number_format,
            "y_axis_title": "Poissons / heure",
            "y_axis_title_margin": 30,
            "y_axis_title_position": "Left",
            "truncateYAxis": False,
        },
    )


def department_table_chart():
    """Return the per-department summary table.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        "department_table",
        "Détail par département",
        "table",
        {
            "query_mode": "aggregate",
            "groupby": ["department"],
            "metrics": ["trips", "fishing_hours", "individuals", "cpue"],
            "timeseries_limit_metric": "cpue",
            "order_desc": True,
            "row_limit": 1000,
            "server_page_length": 0,
            "include_search": False,
            "show_cell_bars": True,
            "color_pn": False,
        },
    )


def effort_by_target_species_chart():
    """Return the pie of fishing hours per targeted species.

    Clicking a slice cross-filters the dashboard on that species.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        "effort_by_target_species",
        "Effort de pêche par espèce ciblée",
        "pie",
        {
            "groupby": ["species"],
            "metric": "target_fishing_hours",
            "adhoc_filters": [
                {
                    "expressionType": "SQL",
                    "clause": "WHERE",
                    "sqlExpression": "target_fishing_hours > 0",
                    "filterOptionName": "filter_target_hours_positive",
                }
            ],
            "row_limit": 100,
            "sort_by_metric": True,
            "color_scheme": "supersetColors",
            "show_labels": True,
            "show_labels_threshold": 3,
            "label_type": "percent",
            "labels_outside": False,
            "label_line": False,
            "number_format": ",.1f",
            "show_legend": True,
            "legendOrientation": "right",
            "legendType": "scroll",
            "donut": True,
            "innerRadius": 35,
            "outerRadius": 70,
            "show_total": False,
        },
    )


def cpue_map_chart():
    """Return the map of France coloured by CPUE per department.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return chart_config(
        "cpue_map",
        "Carte de la CPUE par département",
        "country_map",
        {
            "select_country": "france",
            "entity": "department_code",
            "metric": "cpue",
            "row_limit": 500,
            "number_format": CPUE_FORMAT,
            "linear_color_scheme": "schemeBlues",
        },
    )


def charts():
    """Return every chart of the dashboard, keyed by ``CHART_UUIDS`` key.

    Returns
    -------
    dict
        Chart YAML contents.
    """
    return {
        "kpi_cpue": kpi_chart("kpi_cpue", "CPUE", "cpue", "poissons / heure"),
        "kpi_trips": kpi_chart("kpi_trips", "Sorties", "trips", "sorties"),
        "kpi_hours": kpi_chart(
            "kpi_hours", "Heures de pêche", "fishing_hours", "heures de pêche"
        ),
        "kpi_individuals": kpi_chart(
            "kpi_individuals", "Poissons capturés", "individuals", "poissons"
        ),
        "cpue_by_month": cpue_by_month_chart(),
        "cpue_by_species": cpue_by_category_chart(
            "cpue_by_species", "CPUE par espèce", "species", ".3f"
        ),
        "cpue_by_department": cpue_by_category_chart(
            "cpue_by_department",
            "CPUE par département",
            "department",
            CPUE_FORMAT,
        ),
        "department_table": department_table_chart(),
        "effort_by_target_species": effort_by_target_species_chart(),
        "cpue_map": cpue_map_chart(),
    }


def native_filter(filter_id, name, column, sort_ascending):
    """Return a dashboard select filter on one dataset column.

    Parameters
    ----------
    filter_id : str
        Stable identifier of the filter.
    name : str
        Label shown in the filter bar.
    column : str
        Dataset column filtered.
    sort_ascending : bool
        Order of the proposed values.

    Returns
    -------
    dict
        Native filter configuration.
    """
    return {
        "id": filter_id,
        "name": name,
        "type": "NATIVE_FILTER",
        "filterType": "filter_select",
        "targets": [{"datasetUuid": DATASET_UUID, "column": {"name": column}}],
        "controlValues": {
            "enableEmptyFilter": False,
            "defaultToFirstItem": False,
            "multiSelect": True,
            "searchAllOptions": False,
            "inverseSelection": False,
            "sortAscending": sort_ascending,
        },
        "defaultDataMask": {"extraFormData": {}, "filterState": {}, "ownState": {}},
        "cascadeParentIds": [],
        "scope": {"rootPath": ["ROOT_ID"], "excluded": []},
        "description": "",
    }


def layout_rows():
    """Return the dashboard rows, each a list of (component id, width, height).

    Returns
    -------
    list of list of tuple
        Rows from top to bottom; widths add up to 12 per row.
    """
    return [
        [("MARKDOWN-intro", 12, 32)],
        [
            ("CHART-kpi_cpue", 3, 25),
            ("CHART-kpi_trips", 3, 25),
            ("CHART-kpi_hours", 3, 25),
            ("CHART-kpi_individuals", 3, 25),
        ],
        [("CHART-cpue_by_month", 6, 70), ("CHART-effort_by_target_species", 6, 70)],
        [("CHART-cpue_by_species", 6, 70), ("CHART-cpue_by_department", 6, 70)],
        [("CHART-cpue_map", 6, 80), ("CHART-department_table", 6, 80)],
    ]


def component_meta(component_id, width, height, chart_ids, chart_contents):
    """Return the ``meta`` of a chart or markdown component.

    Parameters
    ----------
    component_id : str
        ``CHART-<key>`` or ``MARKDOWN-<name>``.
    width, height : int
        Grid size of the component.
    chart_ids : dict
        Placeholder chart id per chart key (remapped on import by UUID).
    chart_contents : dict
        Chart YAML contents per chart key.

    Returns
    -------
    dict
        Component meta.
    """
    if component_id.startswith("MARKDOWN-"):
        return {"code": INTRO_MARKDOWN, "width": width, "height": height}
    key = component_id.removeprefix("CHART-")
    return {
        "chartId": chart_ids[key],
        "uuid": CHART_UUIDS[key],
        "sliceName": chart_contents[key]["slice_name"],
        "width": width,
        "height": height,
    }


def dashboard_position(chart_contents):
    """Return the grid layout of the dashboard.

    Parameters
    ----------
    chart_contents : dict
        Chart YAML contents per chart key.

    Returns
    -------
    dict
        Superset ``position`` structure.
    """
    chart_ids = {key: index for index, key in enumerate(CHART_UUIDS, start=1)}
    position = {
        "DASHBOARD_VERSION_KEY": "v2",
        "ROOT_ID": {"id": "ROOT_ID", "type": "ROOT", "children": ["GRID_ID"]},
        "GRID_ID": {
            "id": "GRID_ID",
            "type": "GRID",
            "children": [],
            "parents": ["ROOT_ID"],
        },
        "HEADER_ID": {
            "id": "HEADER_ID",
            "type": "HEADER",
            "meta": {"text": DASHBOARD_TITLE},
        },
    }
    for row_index, row in enumerate(layout_rows()):
        row_id = f"ROW-{row_index}"
        position["GRID_ID"]["children"].append(row_id)
        position[row_id] = {
            "id": row_id,
            "type": "ROW",
            "children": [component for component, _, _ in row],
            "parents": ["ROOT_ID", "GRID_ID"],
            "meta": {"background": "BACKGROUND_TRANSPARENT"},
        }
        for component_id, width, height in row:
            position[component_id] = {
                "id": component_id,
                "type": component_id.split("-")[0],
                "children": [],
                "parents": ["ROOT_ID", "GRID_ID", row_id],
                "meta": component_meta(
                    component_id, width, height, chart_ids, chart_contents
                ),
            }
    return position


def dashboard_config(chart_contents):
    """Return the dashboard YAML content with its three filters.

    Parameters
    ----------
    chart_contents : dict
        Chart YAML contents per chart key.

    Returns
    -------
    dict
        Dashboard YAML content.
    """
    return {
        "dashboard_title": DASHBOARD_TITLE,
        "description": None,
        "css": "",
        "slug": "cpue",
        "certified_by": "",
        "certification_details": "",
        "published": True,
        "uuid": DASHBOARD_UUID,
        "position": dashboard_position(chart_contents),
        "metadata": {
            "color_scheme": "",
            "refresh_frequency": 0,
            "expanded_slices": {},
            "label_colors": {},
            "timed_refresh_immune_slices": [],
            "cross_filters_enabled": True,
            "global_chart_configuration": {
                "scope": {"rootPath": ["ROOT_ID"], "excluded": []},
                "chartsInScope": [],
            },
            "native_filter_configuration": [
                native_filter("NATIVE_FILTER-annee", "Année", "year", False),
                native_filter("NATIVE_FILTER-espece", "Espèce", "species", True),
                native_filter(
                    "NATIVE_FILTER-departement", "Département", "department", True
                ),
            ],
        },
        "version": "1.0.0",
    }


def bundle_files(sql):
    """Return every object of the bundle, keyed by its path in the archive.

    Parameters
    ----------
    sql : str
        Query of the virtual dataset.

    Returns
    -------
    dict
        YAML contents keyed by path relative to the bundle root.
    """
    chart_contents = charts()
    files = {
        "databases/Carnet_de_peche_DWH.yaml": database_config(),
        f"datasets/Carnet_de_peche_DWH/{DATASET_NAME}.yaml": dataset_config(sql),
        "dashboards/cpue.yaml": dashboard_config(chart_contents),
    }
    for key, content in chart_contents.items():
        files[f"charts/{key}.yaml"] = content
    return files


def write_bundle(path, bundle_type, files):
    """Write one import ZIP, typed for the Superset menu that imports it.

    Parameters
    ----------
    path : pathlib.Path
        Destination ZIP file.
    bundle_type : str
        ``Dashboard``, ``Slice`` or ``SqlaTable``, checked by Superset.
    files : dict
        YAML contents keyed by path relative to the bundle root.
    """
    metadata = {
        "version": "1.0.0",
        "type": bundle_type,
        "timestamp": datetime.now(timezone.utc).isoformat(),
    }
    with ZipFile(path, "w") as archive:
        for name, content in {"metadata.yaml": metadata, **files}.items():
            archive.writestr(
                f"{BUNDLE_ROOT}/{name}",
                yaml.safe_dump(content, allow_unicode=True, sort_keys=False),
            )


def build_bundles(output_dir):
    """Write the three import ZIPs of the CPUE dashboard.

    Parameters
    ----------
    output_dir : pathlib.Path
        Folder receiving ``cpue_datasets.zip``, ``cpue_charts.zip`` and
        ``cpue_dashboard.zip``.
    """
    files = bundle_files(SQL_PATH.read_text(encoding="utf-8"))
    output_dir.mkdir(parents=True, exist_ok=True)
    for suffix, bundle_type in BUNDLE_TYPES.items():
        zip_path = output_dir / f"cpue_{suffix}.zip"
        write_bundle(zip_path, bundle_type, files)
        print(zip_path)


if __name__ == "__main__":
    build_bundles(Path(sys.argv[1]) if len(sys.argv) > 1 else Path.cwd())
