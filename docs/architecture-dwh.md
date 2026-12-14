# Data warehouse Darwin Core

Le data warehouse (DWH) met les captures à disposition des analyses
(Apache Superset) et des échanges de données de biodiversité (GBIF, INPN…)
au format **Darwin Core Data Package (DwC-DP)**, sans exposer les données
personnelles des pêcheurs.

## Principe

Une seule base PostgreSQL (`fishola`), deux schémas :

| Schéma | Contenu | Construit par | Lu par |
|---|---|---|---|
| `public` | Données applicatives : comptes, sorties, captures, référentiels | Migrations Flyway du backend Quarkus | Backend, back-office |
| `dwh` | Tables DwC-DP, pseudonymisées | dbt (`carnet-peche-dwh/`), rôle `dwh_etl` | Superset, rôle `dwh_reader` |

```
public (Flyway)  ──dbt build (dwh_etl)──▶  dwh (DwC-DP)  ──dwh_reader──▶  Superset
   comptes, sorties,        filtrage RGPD,           event, survey,
   captures…                pseudonymisation         occurrence…
```

Le DWH est un **instantané** : il est entièrement reconstruit chaque nuit
(cron, 4 h 30) et à chaque déploiement. Les données saisies dans la journée
apparaissent dans Superset le lendemain.

## Pourquoi dbt

dbt transforme en SQL des données déjà présentes dans la même base : c'est
exactement le cas ici, sans déplacement de données. Il apporte des
transformations versionnées et lisibles, des tests de cohérence à chaque
construction, et une documentation du lignage (`dbt docs`). Il est prévu au
marché avec Dagster, qui orchestrera dbt quand les sources externes (Hub'eau,
Météo-France) arriveront.

dbt est **propriétaire du schéma `dwh`** : il crée les tables lui-même à partir
de contrats (colonnes, types, contraintes), puis les remplit. Il n'y a donc pas
de migration Flyway pour le DWH. Chaque table est reconstruite à côté de
l'ancienne puis échangée avec elle : Superset voit toujours un état cohérent.

## Modèle DwC-DP retenu

Référence complète : `doc/mcd/dwc_dp_schema.sql` (DwC-DP du 2025-09-26). Seules
les 7 tables utiles au Carnet de pêche sont créées, avec **toutes** leurs
colonnes DwC-DP (les colonnes non renseignées restent vides) afin que les tables
restent conformes au standard pour une publication.

| Table `dwh` | Une ligne par | Contenu |
|---|---|---|
| `event` | session, sortie ou capture | Date, lieu, milieu, coordonnées |
| `survey` | sortie | Effort de pêche : durée, cannes × heures, météo, espèces recherchées |
| `survey_target` | sortie × espèce recherchée | Espèce ciblée (TAXREF) |
| `protocol` | origine de la donnée | Application, enquête, enquête souvenir, carnets volontaire et obligatoire |
| `event_protocol` | sortie | Lien sortie → protocole |
| `occurrence` | ligne de capture (poisson ou lot) | Espèce, effectif, pêcheur pseudonymisé, statut d'identification |
| `occurrence_assertion` | mesure d'une capture | Longueur totale, longueur mesurée sur photo, poids, remise à l'eau, bornes de lot, classe de taille, marquage |

### Hiérarchie des événements

```
session:<origine>:<code_session>     event_type = Survey       (enquête ou carnet volontaire)
 └─ trip:<id_sortie>                 event_type = SiteVisit    (+ survey, event_protocol)
     └─ catch:<id_capture>           event_type = Observation
         └─ occurrence <id_capture>
             └─ occurrence_assertion <id_capture>:<mesure>
```

En DwC-DP, une occurrence ne porte pas de localisation : c'est son événement
qui la porte. Chaque capture a donc son propre événement, pour publier sa
position et son heure exactes. Les sorties de l'application n'ont pas de
session : leur `parent_event_id` est vide.

`occurrence_id` est l'identifiant de la capture, comme `id_capture` dans
l'export OpenAdom : les deux jeux de données se recoupent directement.
Les identifiants d'événement sont préfixés (`trip:`, `catch:`, `session:`) pour
lire la hiérarchie sans ambiguïté ; `docs/mapping-darwin-core.md` proposait
l'identifiant de sortie brut pour `eventID`.

### Correspondance principale

| Application (`public`) | DwC-DP (`dwh`) |
|---|---|
| `trip.begin_timestamp`, `end_timestamp` | `event.event_date` (intervalle ISO 8601 en UTC), `year`, `month`, `day`, `start/end_day_of_year` (heure locale) |
| `water_entity.bdtopo_cleabs` (à défaut `water_entity_code`) | `event.location_id` (identifiant de référence du milieu) |
| `water_entity.name`, `kind`, `nature`, `altitude_moyenne` | `event.water_body`, `habitat`, `minimum/maximum_elevation_in_meters` |
| `departement.name` | `event.county` |
| `catch.latitude/longitude`, sinon début de sortie, sinon point de sortie recalé, sinon point de référence du milieu | `event.decimal_latitude/longitude` (EPSG:4326), source dans `georeference_sources` |
| `trip.collection_method` | `protocol`, `event_protocol`, `survey.protocol_names` |
| durée de la sortie moins `trip.pause_minutes` (#381) | `survey.event_duration_value` (heures de pêche effectives) |
| `trip.rod_count` × heures de pêche effectives | `survey.sampling_effort_value` (`rod-hours`) |
| `weather.name` | `survey.reported_weather` |
| `trip_expected_species`, `trip.expected_species_id`, `all_species` | `survey_target`, `survey.verbatim_target_scope` |
| `species.scientific_name`, `name` | `occurrence.scientific_name`, `vernacular_name` |
| `species.code_taxon_sandre` (à défaut `code_espece`) | `occurrence.taxon_id` (`sandre:2151`) |
| `species.code_taxref` | `occurrence.scientific_name_id` (URL INPN) |
| `catch.quantity` | `occurrence.organism_quantity` (`individuals`) |
| `catch.certainty`, `validated_at` | `occurrence.identification_verification_status`, `date_identified` |
| `catch.trout_origin = deversement` | `occurrence.degree_of_establishment = released` |
| tailles, poids, `kept`, bornes de lot, `size_class`, `is_tagged` | `occurrence_assertion` (mm et g, unités NERC P06) |

Les corrections des opérateurs (`edited_species_id`, `edited_size`,
`edited_weight`) priment sur la saisie du pêcheur, comme dans les vues d'export.

### Écarts au DDL de référence

- Les clés étrangères (`REFERENCES`) sont des **tests dbt** `relationships`,
  joués à chaque construction : l'échange de tables par dbt supprimerait en
  cascade de vraies clés étrangères pointant vers une table reconstruite.
- Les types ENUM (`occurrence_status`, `include_or_exclude`,
  `taxon_completeness_reported`) sont du texte avec contrainte `CHECK`.
- Les valeurs par défaut sont posées par les requêtes dbt.
- La contrainte de `end_day_of_year` porte sur elle-même (le DDL de référence
  teste deux fois `start_day_of_year`).
- Index supplémentaires sur `event.location_id`, `occurrence.taxon_id` et
  `occurrence_assertion.assertion_type` pour les filtres Superset.

## Règles RGPD

Appliquées dans les modèles de `models/staging/`, jamais matérialisés : les
identifiants des pêcheurs n'existent que le temps de la requête.

**Exclus du DWH** (mêmes règles que l'export OpenAdom) :

- les sorties des pêcheurs ayant refusé les exports
  (`fishola_user.exclude_from_exports`) ;
- les sorties saisies dans l'application depuis moins de 7 jours
  (embargo, variable dbt `angler_entry_embargo`) ;
- les sorties cachées (`trip.hidden`, suppression demandée par le pêcheur) ;
- les captures exclues des exports (`catch.exclude_from_exports`).

**Jamais copiés** : nom, prénom, email, pseudo, année de naissance, code
postal, textes libres (nom de sortie, description, observations,
appât/leurre), photos, informations des pêcheurs enquêtés, nom de l'opérateur
d'enquête.

**Pseudonymisation** : `occurrence.recorded_by_id` et
`survey.sampling_performed_by_id` valent
`sha256(identifiant du pêcheur || sel)`. Le sel (`DWH_ANGLER_HASH_SALT`,
vault Ansible) ne quitte pas le serveur : sans lui, on ne peut pas retrouver un
compte à partir d'un hash, même en connaissant les identifiants applicatifs. Le
hash reste stable d'une reconstruction à l'autre (analyses par pêcheur
possibles) tant que le sel ne change pas.

**Point d'attention** : les coordonnées sont **exactes** (choix retenu
pour les analyses). Associées à une date et à un identifiant pseudonymisé, elles peuvent
révéler les coins de pêche d'un pêcheur : une donnée pseudonymisée reste une
donnée personnelle au sens du RGPD. Leur diffusion hors de Superset (GBIF,
open data) devra passer par une généralisation (`data_generalizations`) à
valider avec le maître d'ouvrage.

## Droits d'accès

| Rôle | Utilisé par | Droits |
|---|---|---|
| `dwh_etl` | dbt | `SELECT` sur `trip`, `catch`, `species`, `water_entity`, `weather`, `departement`, `trip_expected_species` ; colonnes `id` et `exclude_from_exports` seules de `fishola_user` ; propriétaire du schéma `dwh` |
| `dwh_reader` | Superset (connexion « Carnet de pêche DWH ») | `USAGE` sur `dwh` et `SELECT` sur ses tables (redonné par dbt à chaque construction) ; aucun `SELECT` sur `public` ; transactions en lecture seule, `search_path = dwh`, requêtes limitées à 60 s |
| `superset` | Métadonnées Superset | Base `superset` uniquement, aucun accès aux données |

La restriction est appliquée **par PostgreSQL**, pas par l'interface de
Superset : même une requête SQL Lab sur `public.fishola_user` échoue
(`permission denied`). Le rôle par défaut `PUBLIC` n'a que `USAGE` sur `public`
(noms des tables visibles dans le catalogue, fonctions PostGIS utilisables),
aucun droit de lecture sur ses tables. La connexion Superset est créée sans DML
ni import de fichiers.

Fichiers :

- `ansible/playbooks/deploy.yml` crée les rôles avec les mots de passe du
  vault (`vault_dwh_etl_password`, `vault_dwh_reader_password`) ;
- `carnet-peche-dwh/sql/grants.sql` crée le schéma `dwh` et donne les droits
  (rejoué à chaque déploiement, après Flyway) ;
- `superset-init` (`docker-compose.yml`) enregistre la connexion
  « Carnet de pêche DWH » avec l'URI de `dwh_reader`
  (`docker/superset/superset_config.py`, `build_dwh_database_uri`), puis lui
  donne un UUID fixe, le même en recette et en production
  (`docker/superset/pin_dwh_database_uuid.py`), pour que les tableaux de bord
  exportés de l'une s'importent dans l'autre (`DEPLOYMENT.md` §7).

Les droits par fédération dans Superset (rôle Gamma, filtres de lignes sur
`county`) restent à configurer dans l'interface de Superset.

## Exploitation

### Déploiement

Le playbook, après les migrations Flyway : applique `grants.sql`, construit
l'image `dwh-dbt`, lance `dbt build` (un échec de construction ou de test
fait échouer le déploiement) et installe la tâche cron nocturne
(`crontab -l`, entrée `#Ansible: fishola - data warehouse dbt build`,
journal `~/fishola-dwh.log`).

Secrets à ajouter au vault de chaque environnement : voir `DEPLOYMENT.md` §2,
section Superset.

### Reconstruire à la main

Pas de Dagster pour l'instant : dbt tourne dans le conteneur ponctuel
`dwh-dbt` (profil `etl`, point d'entrée `dbt`). Toute sous-commande dbt se
passe après `dwh-dbt`, depuis la racine du dépôt sur le serveur.

```bash
docker compose run --rm dwh-dbt build                       # tout, avec les tests
docker compose run --rm dwh-dbt build --select occurrence+  # une table et ses dépendantes
docker compose run --rm dwh-dbt run                         # construction sans les tests
docker compose run --rm dwh-dbt test                        # tests seuls
```

Inspecter :

```bash
docker compose run --rm dwh-dbt debug                       # connexion à la base et configuration
docker compose run --rm dwh-dbt ls                          # modèles, sources et tests
docker compose run --rm dwh-dbt compile --select stg_trip   # SQL compilé d'un modèle
```

Surcharger une variable (ex. inclure les saisies pêcheur encore sous embargo) :

```bash
docker compose run --rm dwh-dbt build --vars '{angler_entry_embargo: "0 days"}'
```

Les modèles sont copiés dans l'image : après une modification de
`carnet-peche-dwh/`, reconstruire l'image avant de lancer dbt (le playbook de
déploiement le fait) :

```bash
docker compose build dwh-dbt
```

Construction nocturne : `crontab -l` (4 h 30), journal `~/fishola-dwh.log`.
Les saisies pêcheur (`saisie_pecheur`) des 7 derniers jours n'apparaissent pas
dans le data warehouse (variable `angler_entry_embargo`).

### Prérequis : table `departement`

`event.county` est le nom du département, lu dans `public.departement` par son
code (`coalesce(trip.department, water_entity.department)`). Le playbook ne
charge pas cette table : vide, `county` est NULL partout (et les filtres RLS
par fédération de Superset ne renvoient rien). Au premier déploiement d'un
serveur :

```bash
./scripts/import_departements_parquet.sh ./data   # data/departement.parquet (BD TOPO IGN)
docker compose exec -T -u postgres docker_postgres psql -d fishola -c "SELECT refresh_staff_perimeter();"
docker compose run --rm dwh-dbt build
```

`trip.department` et `catch.department` ne sont estampillés qu'à
l'enregistrement : pour recalculer ceux déjà en base à partir de la position
GPS, rejouer les deux `UPDATE` de
`carnet-peche-backend/src/main/resources/db/migration/V2.0.0__Departmental_partitioning.sql`
(§2, rattrapage).

### En local

Créer les rôles et les droits une fois (base locale exposée sur le port 15432) :

```bash
psql -h localhost -p 15432 -U postgres -d fishola \
  -c "CREATE ROLE dwh_etl LOGIN PASSWORD 'dwh_etl'" \
  -c "CREATE ROLE dwh_reader LOGIN PASSWORD 'dwh_reader'"
psql -h localhost -p 15432 -U postgres -d fishola < carnet-peche-dwh/sql/grants.sql
```

Puis construire :

```bash
cd carnet-peche-dwh
export DBT_PROFILES_DIR=. DWH_DB_HOST=localhost DWH_DB_PORT=15432 \
       DWH_ETL_PASSWORD=dwh_etl DWH_ANGLER_HASH_SALT=local POSTGRES_DB=fishola
uvx --python 3.12 --with dbt-postgres==1.11.0 --from dbt-core==1.11.17 dbt build
```

### Organisation du projet dbt

```
carnet-peche-dwh/
  dbt_project.yml        schéma dwh, droits SELECT pour dwh_reader, variables
  profiles.yml           connexion dwh_etl (variables d'environnement)
  models/staging/        sources public, filtres RGPD, pseudonymisation (éphémères)
  models/dwc/            7 tables DwC-DP + contrats (_dwc__models.yml)
  models/maps/           water_body_shape : contours BD TOPO des milieux pêchés,
                         pour les cartes Superset (hors DwC-DP, sans donnée
                         personnelle)
  macros/                pseudonymise, dates ISO UTC, colonnes du contrat
  sql/grants.sql         schéma dwh et droits des rôles
```

Ajouter un terme Darwin Core à une table : le calculer dans la requête du
modèle et ajouter son nom à la liste `populated_columns` ; les autres colonnes
du contrat sont produites vides par la macro `dwc_select_columns`.

## À valider avec le maître d'ouvrage

- Libellés des protocoles et préfixes des identifiants
  (`docs/mapping-darwin-core.md`).
- Généralisation des coordonnées avant toute diffusion hors de Superset.
- Fréquence de reconstruction (nocturne aujourd'hui) au regard des besoins des
  fédérations.
- Valeurs de `identification_verification_status` (`certain`, `probable`,
  `uncertain`, `validated`).
