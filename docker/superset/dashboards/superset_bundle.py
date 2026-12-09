"""Shared builder of Superset import bundles for the CPUE dashboards.

A dashboard script describes its dataset, charts, layout and filters with a
``DashboardBundle``, then calls ``build_bundles``. Three ZIP files holding the
same objects are written, one per Superset import menu:
``<slug>_datasets.zip`` (Datasets), ``<slug>_charts.zip`` (Charts) and
``<slug>_dashboard.zip`` (Dashboards). A first import only needs the dashboard
bundle; updating an existing dashboard needs the three, in that order,
because a dashboard import never modifies existing charts or datasets
(DEPLOYMENT.md §7).
"""

from dataclasses import dataclass, field
from datetime import datetime, timezone
from zipfile import ZipFile

import yaml

BUNDLE_TYPES = {"datasets": "SqlaTable", "charts": "Slice", "dashboard": "Dashboard"}
DATABASE_UUID = "af0b6e1f-aef5-4856-a71e-9cd790a079d7"
CPUE_FORMAT = ".2f"

CPUE_METRIC = (
    "cpue",
    "SUM(individuals) * COUNT(DISTINCT species) / NULLIF(SUM(fishing_hours), 0)",
    "CPUE (poissons / heure)",
    CPUE_FORMAT,
)
TRIPS_METRIC = ("trips", "COUNT(DISTINCT trip_event_id)", "Sorties", ",d")
FISHING_HOURS_METRIC = (
    "fishing_hours",
    "SUM(fishing_hours) / NULLIF(COUNT(DISTINCT species), 0)",
    "Heures de pêche",
    ",.0f",
)
INDIVIDUALS_METRIC = ("individuals", "SUM(individuals)", "Poissons capturés", ",d")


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


def sql_filter(name, expression):
    """Return an ad hoc SQL ``WHERE`` filter of a chart.

    Parameters
    ----------
    name : str
        Stable identifier of the filter.
    expression : str
        SQL condition on the dataset columns.

    Returns
    -------
    dict
        Ad hoc filter configuration.
    """
    return {
        "expressionType": "SQL",
        "clause": "WHERE",
        "sqlExpression": expression,
        "filterOptionName": name,
    }


@dataclass
class VirtualDataset:
    """Virtual dataset of a dashboard; all share the bundle's saved metrics.

    Attributes
    ----------
    name, uuid, description : str
        Name, fixed UUID and description of the virtual dataset.
    columns : list of tuple
        ``(name, sql_type, is_temporal, label)`` per dataset column.
    sql : str
        Query of the virtual dataset.
    """

    name: str
    uuid: str
    description: str
    columns: list
    sql: str


@dataclass
class DashboardBundle:
    """Identity and content of one dashboard and its virtual dataset.

    Attributes
    ----------
    slug : str
        Dashboard URL slug, also prefix of the ZIP files.
    title : str
        Dashboard title.
    intro_markdown : str
        Text of the ``MARKDOWN-intro`` component.
    dashboard_uuid, dataset_uuid : str
        Fixed UUIDs, kept from one environment to the other.
    dataset_name, dataset_description : str
        Name and description of the virtual dataset.
    columns : list of tuple
        ``(name, sql_type, is_temporal, label)`` per dataset column.
    metrics : list of tuple
        ``(name, expression, label, d3_format)`` per saved metric.
    chart_uuids : dict
        Fixed chart UUID per chart key, in layout id order.
    extra_datasets : list of VirtualDataset
        Other virtual datasets used by some charts.
    """

    slug: str
    title: str
    intro_markdown: str
    dashboard_uuid: str
    dataset_uuid: str
    dataset_name: str
    dataset_description: str
    columns: list
    metrics: list
    chart_uuids: dict
    extra_datasets: list = field(default_factory=list)

    @staticmethod
    def dataset_columns(columns):
        """Return the column definitions of a virtual dataset.

        Parameters
        ----------
        columns : list of tuple
            ``(name, sql_type, is_temporal, label)`` per dataset column.

        Returns
        -------
        list of dict
            One entry per column.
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
            for name, sql_type, is_temporal, label in columns
        ]

    def dataset_metrics(self):
        """Return the saved metrics of the virtual dataset.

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
            for name, expression, label, number_format in self.metrics
        ]

    def dataset_config(self, dataset):
        """Return the YAML content of a virtual dataset.

        Parameters
        ----------
        dataset : VirtualDataset
            Name, UUID, description, columns and query of the dataset.

        Returns
        -------
        dict
            Dataset YAML content.
        """
        return {
            "table_name": dataset.name,
            "main_dttm_col": "month",
            "description": dataset.description,
            "default_endpoint": None,
            "offset": 0,
            "cache_timeout": None,
            "catalog": None,
            "schema": "dwh",
            "sql": dataset.sql,
            "params": None,
            "template_params": None,
            "filter_select_enabled": True,
            "fetch_values_predicate": None,
            "extra": None,
            "normalize_columns": False,
            "always_filter_main_dttm": False,
            "folders": None,
            "uuid": dataset.uuid,
            "metrics": self.dataset_metrics(),
            "columns": self.dataset_columns(dataset.columns),
            "version": "1.0.0",
            "database_uuid": DATABASE_UUID,
        }

    def chart(self, key, name, viz_type, params, dataset=None):
        """Wrap chart parameters into a chart YAML content.

        Parameters
        ----------
        key : str
            Key of the chart in ``chart_uuids``.
        name : str
            Chart title.
        viz_type : str
            Superset visualisation type.
        params : dict
            Visualisation-specific form data.
        dataset : VirtualDataset, optional
            Dataset queried by the chart, instead of the main one.

        Returns
        -------
        dict
            Chart YAML content.
        """
        dataset_name = dataset.name if dataset else self.dataset_name
        base_params = {
            "datasource": f"{dataset_name}__table",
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
            "uuid": self.chart_uuids[key],
            "version": "1.0.0",
            "dataset_uuid": dataset.uuid if dataset else self.dataset_uuid,
        }

    def kpi_chart(self, key, name, metric, subtitle):
        """Return a big number chart showing one saved metric.

        Parameters
        ----------
        key : str
            Key of the chart in ``chart_uuids``.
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
        return self.chart(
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

    def kpi_charts(self):
        """Return the four headline numbers: CPUE, trips, hours and fish.

        Returns
        -------
        dict
            Chart YAML contents keyed by ``kpi_*`` chart key.
        """
        return {
            "kpi_cpue": self.kpi_chart("kpi_cpue", "CPUE", "cpue", "poissons / heure"),
            "kpi_trips": self.kpi_chart("kpi_trips", "Sorties", "trips", "sorties"),
            "kpi_hours": self.kpi_chart(
                "kpi_hours", "Heures de pêche", "fishing_hours", "heures de pêche"
            ),
            "kpi_individuals": self.kpi_chart(
                "kpi_individuals", "Poissons capturés", "individuals", "poissons"
            ),
        }

    def cpue_by_month_chart(self):
        """Return the monthly CPUE line chart.

        Returns
        -------
        dict
            Chart YAML content.
        """
        return self.chart(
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

    def cpue_by_category_chart(self, key, name, column, number_format, **extra):
        """Return a horizontal bar chart of the CPUE per category.

        Parameters
        ----------
        key : str
            Key of the chart in ``chart_uuids``.
        name : str
            Chart title.
        column : str
            Category column shown on the axis.
        number_format : str
            D3 format of the CPUE values.
        **extra
            Form data overriding the defaults (sort, orientation, filters).

        Returns
        -------
        dict
            Chart YAML content.
        """
        params = {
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
        }
        return self.chart(key, name, "echarts_timeseries_bar", {**params, **extra})

    def summary_table_chart(self, key, name, groupby, sort_metric, **extra):
        """Return a table of trips, hours, fish and CPUE per category.

        Parameters
        ----------
        key : str
            Key of the chart in ``chart_uuids``.
        name : str
            Chart title.
        groupby : list of str
            Category columns, one table column each.
        sort_metric : str
            Saved metric ordering the rows, largest first.
        **extra
            Form data overriding the defaults (filters).

        Returns
        -------
        dict
            Chart YAML content.
        """
        params = {
            "query_mode": "aggregate",
            "groupby": groupby,
            "metrics": ["trips", "fishing_hours", "individuals", "cpue"],
            "timeseries_limit_metric": sort_metric,
            "order_desc": True,
            "row_limit": 1000,
            "server_page_length": 0,
            "include_search": False,
            "show_cell_bars": True,
            "color_pn": False,
        }
        return self.chart(key, name, "table", {**params, **extra})

    def native_filter(self, filter_id, name, column, sort_ascending, required=False):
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
        required : bool, default False
            Single value, mandatory, first value selected on opening.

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
            "targets": [{"datasetUuid": self.dataset_uuid, "column": {"name": column}}],
            "controlValues": {
                "enableEmptyFilter": required,
                "defaultToFirstItem": required,
                "multiSelect": not required,
                "searchAllOptions": False,
                "inverseSelection": False,
                "sortAscending": sort_ascending,
            },
            "defaultDataMask": {"extraFormData": {}, "filterState": {}, "ownState": {}},
            "cascadeParentIds": [],
            "scope": {"rootPath": ["ROOT_ID"], "excluded": []},
            "description": "",
        }

    def component_meta(self, component_id, width, height, chart_ids, chart_contents):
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
            return {"code": self.intro_markdown, "width": width, "height": height}
        key = component_id.removeprefix("CHART-")
        return {
            "chartId": chart_ids[key],
            "uuid": self.chart_uuids[key],
            "sliceName": chart_contents[key]["slice_name"],
            "width": width,
            "height": height,
        }

    def dashboard_position(self, rows, chart_contents):
        """Return the grid layout of the dashboard.

        Parameters
        ----------
        rows : list of list of tuple
            Rows from top to bottom, each a list of
            ``(component id, width, height)``; widths add up to 12 per row.
        chart_contents : dict
            Chart YAML contents per chart key.

        Returns
        -------
        dict
            Superset ``position`` structure.
        """
        chart_ids = {key: index for index, key in enumerate(self.chart_uuids, start=1)}
        position = {
            "DASHBOARD_VERSION_KEY": "v2",
            "ROOT_ID": {"id": "ROOT_ID", "type": "ROOT", "children": ["GRID_ID"]},
            "GRID_ID": {
                "id": "GRID_ID",
                "type": "GRID",
                "children": [],
                "parents": ["ROOT_ID"],
            },
            "HEADER_ID": {"id": "HEADER_ID", "type": "HEADER", "meta": {"text": self.title}},
        }
        for row_index, row in enumerate(rows):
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
                    "meta": self.component_meta(
                        component_id, width, height, chart_ids, chart_contents
                    ),
                }
        return position

    def dashboard_config(self, rows, chart_contents, native_filters):
        """Return the dashboard YAML content.

        Parameters
        ----------
        rows : list of list of tuple
            Layout rows, see ``dashboard_position``.
        chart_contents : dict
            Chart YAML contents per chart key.
        native_filters : list of dict
            Filter bar configuration, from ``native_filter``.

        Returns
        -------
        dict
            Dashboard YAML content.
        """
        return {
            "dashboard_title": self.title,
            "description": None,
            "css": "",
            "slug": self.slug,
            "certified_by": "",
            "certification_details": "",
            "published": True,
            "uuid": self.dashboard_uuid,
            "position": self.dashboard_position(rows, chart_contents),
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
                "native_filter_configuration": native_filters,
            },
            "version": "1.0.0",
        }

    def bundle_files(self, sql, chart_contents, rows, native_filters):
        """Return every object of the bundle, keyed by its path in the archive.

        Parameters
        ----------
        sql : str
            Query of the virtual dataset.
        chart_contents : dict
            Chart YAML contents per chart key.
        rows : list of list of tuple
            Layout rows, see ``dashboard_position``.
        native_filters : list of dict
            Filter bar configuration.

        Returns
        -------
        dict
            YAML contents keyed by path relative to the bundle root.
        """
        main_dataset = VirtualDataset(
            self.dataset_name,
            self.dataset_uuid,
            self.dataset_description,
            self.columns,
            sql,
        )
        files = {
            "databases/Carnet_de_peche_DWH.yaml": database_config(),
            f"dashboards/{self.slug}.yaml": self.dashboard_config(
                rows, chart_contents, native_filters
            ),
        }
        for dataset in [main_dataset, *self.extra_datasets]:
            files[f"datasets/Carnet_de_peche_DWH/{dataset.name}.yaml"] = (
                self.dataset_config(dataset)
            )
        for key, content in chart_contents.items():
            files[f"charts/{key}.yaml"] = content
        return files

    def write_bundle(self, path, bundle_type, files):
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
                    f"{self.slug}_dashboard/{name}",
                    yaml.safe_dump(content, allow_unicode=True, sort_keys=False),
                )

    def build_bundles(self, output_dir, sql, chart_contents, rows, native_filters):
        """Write the three import ZIPs of the dashboard.

        Parameters
        ----------
        output_dir : pathlib.Path
            Folder receiving ``<slug>_datasets.zip``, ``<slug>_charts.zip``
            and ``<slug>_dashboard.zip``.
        sql : str
            Query of the virtual dataset.
        chart_contents : dict
            Chart YAML contents per chart key.
        rows : list of list of tuple
            Layout rows, see ``dashboard_position``.
        native_filters : list of dict
            Filter bar configuration.
        """
        files = self.bundle_files(sql, chart_contents, rows, native_filters)
        output_dir.mkdir(parents=True, exist_ok=True)
        for suffix, bundle_type in BUNDLE_TYPES.items():
            zip_path = output_dir / f"{self.slug}_{suffix}.zip"
            self.write_bundle(zip_path, bundle_type, files)
            print(zip_path)
