"""Build the Superset import bundles of the per-department CPUE dashboard.

Writes ``cpue_departement_datasets.zip``, ``cpue_departement_charts.zip`` and
``cpue_departement_dashboard.zip`` (see ``superset_bundle`` for which one to
import).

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
    VirtualDataset,
    sql_filter,
)

SQL_PATH = Path(__file__).with_name("cpue_departement_sortie_espece.sql")
SQL = SQL_PATH.read_text(encoding="utf-8")
TOP_WATER_BODIES = 20
CPUE_MAP_CLASSES = [
    (0, 0.25, (254, 217, 118)),
    (0.25, 0.5, (254, 178, 76)),
    (0.5, 1, (253, 141, 60)),
    (1, 2, (240, 59, 32)),
    (2, 1000, (189, 0, 38)),
]
ROUNDED_CPUE_METRIC = (
    "cpue_rounded",
    f"ROUND(CAST({CPUE_METRIC[1]} AS NUMERIC), 2)",
    "CPUE (poissons / heure)",
    CPUE_FORMAT,
)

COLUMNS = [
    ("trip_event_id", "TEXT", False, "Sortie"),
    ("year", "SMALLINT", False, "Année"),
    ("month", "DATE", True, "Mois"),
    ("department", "TEXT", False, "Département"),
    ("location_id", "TEXT", False, "Identifiant BD TOPO du milieu"),
    ("water_body", "TEXT", False, "Milieu"),
    ("water_body_type", "TEXT", False, "Type de milieu"),
    (
        "water_body_effort_rank",
        "BIGINT",
        False,
        "Rang du milieu (heures de pêche dans le département)",
    ),
    ("species", "TEXT", False, "Espèce"),
    ("fishing_hours", "NUMERIC", False, "Heures de pêche effectives (h)"),
    ("individuals", "BIGINT", False, "Poissons capturés"),
]

MAP_DATASET = VirtualDataset(
    name="cpue_departement_carte_milieu",
    uuid="b3ace29d-4684-4c3b-ba7a-e4c6e5c92767",
    description=(
        "Lignes de cpue_departement_sortie_espece répétées pour chaque partie "
        "du contour de leur milieu (dwh.water_body_shape) : à n'utiliser que "
        "groupé par contour, pour la carte."
    ),
    columns=[
        *COLUMNS,
        ("part", "INTEGER", False, "Partie du contour"),
        ("polygon", "TEXT", False, "Contour GeoJSON"),
    ],
    sql=f"""\
-- Jeu de données Superset « cpue_departement_carte_milieu » : les lignes de
-- cpue_departement_sortie_espece (requête reprise ci-dessous) des sorties dont
-- le milieu a un contour, une fois par partie de ce contour. Les métriques
-- ne sont justes que groupées par contour (carte deck.gl Polygon).
select sortie.*, contour.part, contour.polygon
from (
{SQL}
) as sortie
inner join dwh.water_body_shape as contour
    on contour.department = sortie.department
    and contour.location_id = sortie.location_id
""",
)

INTRO_MARKDOWN = f"""\
## CPUE d'un département

Choisir le **département** dans la barre de filtres (un seul à la fois). \
**CPUE = poissons capturés / heures de pêche**, sur les sorties dont la durée \
de pêche effective (pauses déduites) est connue et comprise entre 0 et 24 h ; les sorties sans capture comptent.

Les **{TOP_WATER_BODIES} milieux les plus pêchés** du département sont ceux qui \
cumulent le plus d'heures de pêche, toutes années et toutes espèces \
confondues : la liste ne change pas avec les filtres Année et Espèce, seules \
leurs CPUE changent. Sur la carte, les cours d'eau sont élargis en ruban pour \
être visibles et limités au département (à 1 km près).
"""

BUNDLE = DashboardBundle(
    slug="cpue_departement",
    title="CPUE par département",
    intro_markdown=INTRO_MARKDOWN,
    dashboard_uuid="b4495d39-08cd-4d89-b948-cd889f738f8a",
    dataset_uuid="6d609fda-7b6c-4148-b935-29d4b777a930",
    dataset_name="cpue_departement_sortie_espece",
    dataset_description=(
        "Une ligne par sortie (durée 0-24 h) et par espèce capturée dans le "
        "data warehouse, avec le milieu et son rang d'effort de pêche dans "
        "le département."
    ),
    columns=COLUMNS,
    metrics=[
        CPUE_METRIC,
        TRIPS_METRIC,
        FISHING_HOURS_METRIC,
        INDIVIDUALS_METRIC,
        ROUNDED_CPUE_METRIC,
    ],
    chart_uuids={
        "kpi_cpue": "c23f2138-bdac-439c-854f-86a56178e51c",
        "kpi_trips": "58501e9e-49ea-48d4-b90b-2dadad0e49c7",
        "kpi_hours": "745d4887-abca-4ad3-b9d7-0d4b845abee6",
        "kpi_individuals": "2811ad78-dde1-477a-84f1-040aa8107587",
        "cpue_by_month": "9e9526bf-ece6-45f3-8656-6622bbe13747",
        "cpue_by_year": "96fc9329-2d80-42ac-b954-a232a9086169",
        "cpue_by_species": "a22b5c02-8734-414c-a200-7a04c73510a2",
        "cpue_by_water_body": "ad4fdccd-3fc8-4c72-95e2-ec137c5459cf",
        "water_body_table": "a8aec13f-41e7-403e-8d6f-229915223384",
        "water_body_map": "b3cd8ec4-1de7-470f-8ef3-1f9db4fe927f",
    },
    extra_datasets=[MAP_DATASET],
)


def top_water_bodies_filter():
    """Return the chart filter keeping the most fished water bodies.

    Returns
    -------
    dict
        Ad hoc SQL filter on ``water_body_effort_rank``.
    """
    return sql_filter(
        "filter_top_water_bodies",
        f"water_body_effort_rank <= {TOP_WATER_BODIES}",
    )


def cpue_by_year_chart():
    """Return the yearly CPUE bar chart, years in chronological order.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return BUNDLE.cpue_by_category_chart(
        "cpue_by_year",
        "CPUE par année",
        "year",
        CPUE_FORMAT,
        orientation="vertical",
        x_axis_sort="year",
        x_axis_sort_asc=True,
        xAxisForceCategorical=True,
        x_axis_title="Année",
        y_axis_title_margin=40,
    )


def cpue_map_breakpoints():
    """Return the fixed CPUE classes colouring the map, in fish per hour.

    Fixed bounds keep colours comparable from one department to the other,
    and are not stretched by a short trip with an extreme CPUE.

    Returns
    -------
    list of dict
        Superset colour breakpoints, bounds included.
    """
    return [
        {
            "id": index,
            "minValue": low,
            "maxValue": high,
            "color": {"r": red, "g": green, "b": blue, "a": 1},
        }
        for index, (low, high, (red, green, blue)) in enumerate(CPUE_MAP_CLASSES)
    ]


def water_body_map_chart():
    """Return the map of the most fished water bodies coloured by CPUE.

    The map zooms on the water bodies of the selected department; the year
    and species filters change their colour, not the list.

    Returns
    -------
    dict
        Chart YAML content.
    """
    return BUNDLE.chart(
        "water_body_map",
        f"Carte de la CPUE des {TOP_WATER_BODIES} milieux les plus pêchés",
        "deck_polygon",
        {
            "line_column": "polygon",
            "line_type": "json",
            "metric": "cpue_rounded",
            "adhoc_filters": [top_water_bodies_filter()],
            "row_limit": 10000,
            "filter_nulls": False,
            "mapbox_style": "https://tile.openstreetmap.org/{z}/{x}/{y}.png",
            "viewport": {"longitude": 5.0, "latitude": 45.5, "zoom": 6},
            "autozoom": True,
            "color_scheme_type": "color_breakpoints",
            "color_breakpoints": cpue_map_breakpoints(),
            "default_breakpoint_color": {"r": 189, "g": 0, "b": 38, "a": 1},
            "filled": True,
            "stroked": True,
            "extruded": False,
            "line_width": 1,
            "line_width_unit": "pixels",
            "stroke_color_picker": {"r": 80, "g": 80, "b": 80, "a": 1},
            "opacity": 85,
            "legend_position": "tr",
            "legend_format": CPUE_FORMAT,
            "tooltip_contents": [
                {
                    "item_type": "column",
                    "column_name": "water_body",
                    "verbose_name": "Milieu",
                },
                {
                    "item_type": "metric",
                    "metric_name": "cpue_rounded",
                    "verbose_name": "CPUE (poissons / heure)",
                },
            ],
            "tooltip_template": "",
        },
        dataset=MAP_DATASET,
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
        "cpue_by_year": cpue_by_year_chart(),
        "cpue_by_species": BUNDLE.cpue_by_category_chart(
            "cpue_by_species", "CPUE par espèce", "species", ".3f"
        ),
        "cpue_by_water_body": BUNDLE.cpue_by_category_chart(
            "cpue_by_water_body",
            f"CPUE des {TOP_WATER_BODIES} milieux les plus pêchés",
            "water_body",
            CPUE_FORMAT,
            adhoc_filters=[top_water_bodies_filter()],
        ),
        "water_body_table": BUNDLE.summary_table_chart(
            "water_body_table",
            f"Détail des {TOP_WATER_BODIES} milieux les plus pêchés",
            ["water_body", "water_body_type"],
            "fishing_hours",
            adhoc_filters=[top_water_bodies_filter()],
        ),
        "water_body_map": water_body_map_chart(),
    }


def layout_rows():
    """Return the dashboard rows, each a list of (component id, width, height).

    Returns
    -------
    list of list of tuple
        Rows from top to bottom; widths add up to 12 per row.
    """
    return [
        [("MARKDOWN-intro", 12, 30)],
        [
            ("CHART-kpi_cpue", 3, 25),
            ("CHART-kpi_trips", 3, 25),
            ("CHART-kpi_hours", 3, 25),
            ("CHART-kpi_individuals", 3, 25),
        ],
        [("CHART-cpue_by_month", 6, 70), ("CHART-cpue_by_year", 6, 70)],
        [("CHART-cpue_by_species", 6, 90), ("CHART-cpue_by_water_body", 6, 90)],
        [("CHART-water_body_map", 12, 120)],
        [("CHART-water_body_table", 12, 80)],
    ]


def native_filters():
    """Return the filter bar: one mandatory department, years, species.

    Returns
    -------
    list of dict
        Native filter configurations.
    """
    return [
        BUNDLE.native_filter(
            "NATIVE_FILTER-departement",
            "Département",
            "department",
            True,
            required=True,
        ),
        BUNDLE.native_filter("NATIVE_FILTER-annee", "Année", "year", False),
        BUNDLE.native_filter("NATIVE_FILTER-espece", "Espèce", "species", True),
    ]


if __name__ == "__main__":
    BUNDLE.build_bundles(
        Path(sys.argv[1]) if len(sys.argv) > 1 else Path.cwd(),
        SQL,
        charts(),
        layout_rows(),
        native_filters(),
    )
