"""Give the data warehouse connection the same UUID on every server.

``superset set-database-uri`` creates the "Carnet de pêche DWH" connection
with a random UUID, different on the recette and production servers. A
dashboard export references its connection by UUID: pinning it lets a
dashboard exported from the recette match the production connection on
import, without asking for its password (see DEPLOYMENT.md §7).

Run by superset-init (docker-compose.yml) right after
``superset set-database-uri``.
"""

from uuid import UUID

from superset.app import create_app

DWH_DATABASE_NAME = "Carnet de pêche DWH"
DWH_DATABASE_UUID = UUID("af0b6e1f-aef5-4856-a71e-9cd790a079d7")


def pin_dwh_database_uuid():
    """Set ``DWH_DATABASE_UUID`` on the data warehouse connection.

    Changing the UUID of the connection is harmless for the datasets and
    charts already built on it: they reference it by its numeric id.

    Raises
    ------
    sqlalchemy.exc.NoResultFound
        If no connection named ``DWH_DATABASE_NAME`` exists.
    """
    with create_app().app_context():
        from superset import db
        from superset.models.core import Database

        database = (
            db.session.query(Database)
            .filter_by(database_name=DWH_DATABASE_NAME)
            .one()
        )
        if database.uuid != DWH_DATABASE_UUID:
            database.uuid = DWH_DATABASE_UUID
            db.session.commit()
        print(f"Connexion « {DWH_DATABASE_NAME} » : UUID {database.uuid}")


if __name__ == "__main__":
    pin_dwh_database_uuid()
