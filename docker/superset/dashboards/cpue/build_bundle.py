"""Build the Superset import bundles of the CPUE dashboard.

Writes ``cpue_datasets.zip``, ``cpue_charts.zip`` and ``cpue_dashboard.zip``
(see ``superset_bundle`` for which one to import).

Usage: ``python3 build_bundle.py [output_dir]``
"""

import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from superset_bundle import (  # noqa: E402
    CPUE_FORMAT,
    CPUE_METRIC,
    FISHING_HOURS_METRIC,
    INDIVIDUALS_METRIC,
    TRIPS_METRIC,
    DashboardBundle,
    sql_filter,
)

SQL_PATH = Path(__file__).with_name("cpue_sortie_espece.sql")

INTRO_MARKDOWN = """\
## CPUE : captures par unité d'effort

**CPUE = poissons capturés / heures de pêche**, calculée sur les sorties \
dont la durée de pêche effective (pauses déduites) est connue et comprise \
entre 0 et 24 h. Les sorties sans capture comptent : elles font baisser la CPUE.

Avec un filtre **Espèce**, la CPUE rapporte les poissons de cette espèce \
aux heures de **toutes** les sorties, y compris celles où elle n'a pas été \
prise. Une ligne de capture sans quantité compte pour un poisson.

Le camembert répartit l'effort entre les **espèces ciblées** par les \
pêcheurs (une sortie ciblant deux espèces compte pour moitié à chacune ; \
sorties sans espèce ciblée exclues). **Cliquer sur une espèce** du camembert \
filtre tous les graphiques sur cette espèce.
"""

BUNDLE = DashboardBundle(
    slug="cpue",
    title="CPUE — captures par unité d'effort",
    intro_markdown=INTRO_MARKDOWN,
    dashboard_uuid="e2219d84-f813-4bb7-b0ee-ba237e652193",
    dataset_uuid="dda55317-e434-419a-a517-4709cfc5d4cb",
    dataset_name="cpue_sortie_espece",
    dataset_description=(
        "Une ligne par sortie (durée 0-24 h) et par espèce capturée dans le "
        "data warehouse, 0 poisson si l'espèce n'a pas été prise."
    ),
    columns=[
        ("trip_event_id", "TEXT", False, "Sortie"),
        ("year", "SMALLINT", False, "Année"),
        ("month", "DATE", True, "Mois"),
        ("department", "TEXT", False, "Département"),
        ("department_code", "TEXT", False, "Code ISO du département"),
        ("species", "TEXT", False, "Espèce"),
        ("fishing_hours", "NUMERIC", False, "Heures de pêche effectives (h)"),
        ("individuals", "BIGINT", False, "Poissons capturés"),
        ("target_fishing_hours", "NUMERIC", False, "Heures de pêche ciblant l'espèce"),
    ],
    metrics=[
        CPUE_METRIC,
        TRIPS_METRIC,
        FISHING_HOURS_METRIC,
        INDIVIDUALS_METRIC,
        (
            "target_fishing_hours",
            "SUM(target_fishing_hours)",
            "Heures de pêche ciblant l'espèce",
            ",.1f",
        ),
    ],
    chart_uuids={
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
    return BUNDLE.chart(
        "effort_by_target_species",
        "Effort de pêche par espèce ciblée",
        "pie",
        {
            "groupby": ["species"],
            "metric": "target_fishing_hours",
            "adhoc_filters": [
                sql_filter("filter_target_hours_positive", "target_fishing_hours > 0")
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
    return BUNDLE.chart(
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
    """Return every chart of the dashboard, keyed by chart key.

    Returns
    -------
    dict
        Chart YAML contents.
    """
    return {
        **BUNDLE.kpi_charts(),
        "cpue_by_month": BUNDLE.cpue_by_month_chart(),
        "cpue_by_species": BUNDLE.cpue_by_category_chart(
            "cpue_by_species", "CPUE par espèce", "species", ".3f"
        ),
        "cpue_by_department": BUNDLE.cpue_by_category_chart(
            "cpue_by_department", "CPUE par département", "department", CPUE_FORMAT
        ),
        "department_table": BUNDLE.summary_table_chart(
            "department_table", "Détail par département", ["department"], "cpue"
        ),
        "effort_by_target_species": effort_by_target_species_chart(),
        "cpue_map": cpue_map_chart(),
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


def native_filters():
    """Return the filter bar: year, species and department.

    Returns
    -------
    list of dict
        Native filter configurations.
    """
    return [
        BUNDLE.native_filter("NATIVE_FILTER-annee", "Année", "year", False),
        BUNDLE.native_filter("NATIVE_FILTER-espece", "Espèce", "species", True),
        BUNDLE.native_filter(
            "NATIVE_FILTER-departement", "Département", "department", True
        ),
    ]


if __name__ == "__main__":
    BUNDLE.build_bundles(
        Path(sys.argv[1]) if len(sys.argv) > 1 else Path.cwd(),
        SQL_PATH.read_text(encoding="utf-8"),
        charts(),
        layout_rows(),
        native_filters(),
    )
