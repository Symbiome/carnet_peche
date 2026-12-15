# Déploiement — serveurs de recette et de production

Déploie l'ensemble de la stack Carnet-Pêche (Postgres+PostGIS,
backend Quarkus, front pêcheur, front admin, Maildev en recette) via
Ansible. Le back-office Django n'est pas déployé ici.

Deux environnements, même code, même `docker-compose.yml`, mêmes templates :
seules les variables Ansible changent (`ansible/inventories/<env>/`).

| | Recette | Production |
|---|---|---|
| Branche déployée | `develop` | `main` |
| Inventaire | `-i inventories/recette` | `-i inventories/production` |
| Mot de passe du vault | `ansible/.vault_pass_recette` (`--vault-id recette@…`) | `ansible/.vault_pass_prod` (`--vault-id prod@…`) |
| Domaines | `*-recette.carnet-peche.fr` | `www.carnet-peche.fr` (app pêcheur, `carnet-peche.fr` y redirige) ; `admin.carnet-peche.fr` ; `api-peche`, `dashboard-peche` `.carnet-peche.fr` |
| Mention dans l'app (`VITE__ENV_NAME`) | `recette` | aucune |
| Mails | Maildev (profil compose `recette`), aucun mail réel | vrai SMTP, mot de passe dans le vault |
| Secrets (DB, JWT, admin, pgBackRest) | propres à la recette | propres à la production |
| Mode bêta-testeurs (`beta_testers_mode`, #192) | inactif : inscription libre toujours ouverte | actif : inscription fermée par défaut, réglable par l'admin général, import CSV des comptes |
| Admins généraux par défaut | `maxime.oules@pechermc.fr`, `fabien.chiri@pechermc.fr` | les mêmes, avec d'autres mots de passe |

Le serveur cible a déjà Docker + le plugin `docker compose` installés. Le
reverse proxy et le mapping domaine -> port sont gérés par **Adventiel** :
ce playbook ne touche à aucun proxy, il build les images et démarre la stack
sur les ports que vous aurez alignés avec leur mapping (voir §2).

## Prérequis

- Être connecté en SSH sur le serveur cible (ce playbook tourne **en local**
  sur ce serveur, pas depuis votre laptop — pas de saut SSH à configurer).
- `ansible-core` installé sur le serveur (`sudo apt install ansible-core` ou
  `pipx install ansible-core`).
- Ce dépôt cloné sur le serveur.

- Installer pip & ansible sur le serveur sans droit sudo.
bash```
curl -o get-pip.py https://bootstrap.pypa.io/get-pip.py
python3 -m venv ~/.venvs/ansible
bash .venvs/ansible/bin/python3 get-pip.py
bash .venvs/ansible/bin/pip install ansible-core
echo 'export PATH="$HOME/.venvs/ansible/bin:$PATH"' >> ~/.bashrc && source ~/.bashrc
```

## 1. Récupérer le mot de passe du vault

Les secrets (mots de passe DB, clé JWT, mot de passe admin, phrase
pgBackRest, SMTP en production) sont dans
`ansible/inventories/<env>/group_vars/all/vault.yml`, chiffré avec
`ansible-vault` — sûr à committer tel quel. Chaque environnement a **son
propre mot de passe de vault** : avoir accès à la recette ne donne pas accès
aux secrets de production. Ces mots de passe ne sont jamais commités
(gitignorés) : récupérez celui de l'environnement dans le gestionnaire de
mots de passe de l'équipe (KeePass) et déposez-le sur le serveur
(permissions `600`) :

```bash
# serveur de recette
chmod 600 ansible/.vault_pass_recette
# serveur de production
chmod 600 ansible/.vault_pass_prod
```

Migration du serveur de recette (avant #282, un seul mot de passe
`ansible/.vault_pass`) : le renommer, son contenu ne change pas.

```bash
mv ansible/.vault_pass ansible/.vault_pass_recette
```

Le vault doit aussi contenir `vault_pgbackrest_cipher_pass`, la phrase de
chiffrement des sauvegardes : sans elle, le playbook s'arrête dès sa première
étape (voir §6 pour la créer).

## 2. Vérifier domaines, ports et mail

Éditer `ansible/inventories/<env>/group_vars/all/vars.yml` : `app_domain`,
`api_domain`, `admin_domain` et les 3 ports (`backend_port`, `mobile_port`,
`admin_port`) doivent correspondre **exactement** au mapping domaine -> port
configuré par Adventiel sur leur reverse proxy. À confirmer avec eux avant
le premier déploiement.

En production, renseigner aussi le SMTP (`smtp_host`, `smtp_port`,
`smtp_username`, `smtp_from`, `feedback_mail_to` dans `vars.yml`,
`vault_smtp_password` dans `vault.yml`). Tant qu'une valeur vaut `A_DEFINIR`,
le playbook s'arrête avant toute action en la nommant.

Pour changer un secret (rotation de mot de passe, etc.) :

```bash
cd ansible
ansible-vault edit --vault-id recette@.vault_pass_recette inventories/recette/group_vars/all/vault.yml
ansible-vault edit --vault-id prod@.vault_pass_prod inventories/production/group_vars/all/vault.yml
```

Ne jamais copier un secret d'un environnement à l'autre : un secret JWT
commun rendrait un jeton de recette valable en production.

### Administrateurs généraux par défaut

Au démarrage, le backend crée les comptes listés dans `default_national_admins`
(`vars.yml`) s'ils n'existent pas encore, avec les mots de passe de
`vault_default_national_admin_passwords` (`vault.yml`), générés aléatoirement
et différents d'un environnement à l'autre. Un compte existant n'est jamais
modifié : son titulaire peut changer son mot de passe depuis « Changer mon
mot de passe » du back-office. Le playbook s'arrête si un compte listé n'a pas
de mot de passe dans le vault.

Pour transmettre son mot de passe initial à un administrateur (canal sûr,
jamais par mail en clair) :

```bash
cd ansible
ansible-vault view --vault-id prod@.vault_pass_prod inventories/production/group_vars/all/vault.yml
```

### Mode bêta-testeurs (#192)

Actif en production seulement (`beta_testers_mode: true`). L'administrateur
général y trouve, dans « Utilisateurs > Inscriptions et import de comptes » :

- le réglage de l'inscription libre, **fermée par défaut** : l'app pêcheur
  masque alors « Créer un compte » et l'API refuse toute inscription ;
- le bouton « Ajouter un pêcheur », qui crée un seul compte pêcheur
  bêta-testeur depuis un formulaire (e-mail, prénom, nom, mot de passe) ;
- l'import CSV des comptes des bêta-testeurs
  (`email;prenom;nom;profil;perimetre;mot_de_passe`). Le fichier contient des
  mots de passe en clair : ne jamais le verser dans le dépôt, le supprimer après
  l'import.

En recette, l'inscription libre reste ouverte et ces réglages sont inaccessibles.

### Superset

Servi sur `dashboard_domain` / `dashboard_port` (`vars.yml`). Image construite
depuis `docker/superset` (image officielle épinglée + pilote PostgreSQL +
`superset_config.py`). Ses métadonnées (tableaux de bord, utilisateurs) vivent
dans la base `superset` de `docker_postgres`, créée par le playbook, donc
sauvegardées par pgBackRest. À chaque déploiement, `superset-init` applique les
migrations Superset avant de démarrer `superset`.

Le vault doit contenir, avant le premier déploiement (valeurs aléatoires,
distinctes par environnement) :

```bash
cd ansible
ansible-vault edit --vault-id recette@.vault_pass_recette inventories/recette/group_vars/all/vault.yml
# ajouter :
#   vault_superset_secret_key: "<50 caractères aléatoires>"
#   vault_superset_db_password: "<32 caractères alphanumériques>"
#   vault_superset_admin_password: "<mot de passe initial du compte superset_admin_username>"
#   vault_dwh_etl_password: "<32 caractères alphanumériques>"
#   vault_dwh_reader_password: "<32 caractères alphanumériques>"
#   vault_dwh_angler_hash_salt: "<64 caractères aléatoires>"
```

Les trois dernières servent au data warehouse Darwin Core (rôles `dwh_etl`
pour dbt et `dwh_reader` pour Superset, sel de pseudonymisation des
pêcheurs) : voir `docs/architecture-dwh.md`. Ne jamais changer
`vault_dwh_angler_hash_salt` après le premier déploiement : les identifiants
pseudonymisés des pêcheurs changeraient dans tout le data warehouse.

Le compte admin n'est créé qu'au premier déploiement : changer ensuite son mot
de passe dans Superset, le vault ne l'écrase pas. Ne jamais changer
`vault_superset_secret_key` après le premier déploiement : les mots de passe
des connexions aux bases enregistrées dans Superset deviendraient illisibles.

## 3. Mettre à jour le code

Le playbook déploie le code présent sur le serveur, il ne fait ni checkout ni
pull (il modifierait le dépôt d'où il s'exécute). Avant chaque déploiement,
extraire et mettre à jour la branche de l'environnement :

```bash
git checkout develop && git pull   # serveur de recette
git checkout main && git pull      # serveur de production
```

Si une autre branche est extraite, le playbook s'arrête dès sa deuxième
étape, avant toute action (ex. `develop` sur le serveur de production).

## 4. Lancer le déploiement

```bash
cd ansible
# serveur de recette
ansible-playbook -i inventories/recette --vault-id recette@.vault_pass_recette playbooks/deploy.yml
# serveur de production
ansible-playbook -i inventories/production --vault-id prod@.vault_pass_prod playbooks/deploy.yml
```

`ansible.cfg` ne définit ni inventaire ni mot de passe de vault par défaut :
sans `-i`, aucun hôte ne correspond et rien n'est déployé.

Le playbook :
1. vérifie l'inventaire, la branche extraite et l'absence de valeur
   `A_DEFINIR`, et s'arrête sinon ;
2. génère `.env` à partir de `inventories/<env>/group_vars/all/vars.yml` +
   `vault.yml` (jamais édité à la main, régénéré à chaque run), dont
   `COMPOSE_PROFILES` (`recette` démarre Maildev, vide en production) ;
3. régénère les overrides Vite (`carnet-peche-mobile/.env.demo.local`,
   `carnet-peche-admin/.env.demo.local`) avec l'URL d'API publique et la mention
   d'environnement. Vite inscrit ces valeurs dans le JavaScript compilé :
   chaque serveur compile sa propre version, une image de recette ne peut pas
   être promue telle quelle en production ;
4. build le backend + les 2 fronts (`mvn clean package`, dans un conteneur
   `maven:3.9-eclipse-temurin-25` — pas besoin de Java/Node sur le serveur) ;
5. build les images Docker (`docker compose build`), dont celle de
   `docker_postgres` (PostGIS + pgBackRest, `docker/postgres/Dockerfile`) ;
6. démarre la stack et attend qu'elle soit prête (`docker compose up -d --wait`) ;
7. attend que le backend ait appliqué les migrations Flyway puis, si la table
   `species` est vide (premier déploiement), charge le référentiel d'espèces
   par défaut (`scripts/species_taxon_seed.sql`). Sur une base qui a déjà des
   espèces, l'étape est sautée ; pour y rejouer le référentiel à la main :
   `docker compose exec -T -u postgres docker_postgres psql -d fishola -v ON_ERROR_STOP=1 < scripts/species_taxon_seed.sql` ;
8. crée la stanza pgBackRest au premier déploiement, puis vérifie le dépôt et
   l'archivage des WAL (`pgbackrest check`) ;
9. installe les deux tâches cron de sauvegarde dans la crontab de
   l'utilisateur (voir §6).

Rejouable sans risque. Pour forcer un rebuild complet (sans cache Docker ni
Maven) :

```bash
ansible-playbook -i inventories/recette --vault-id recette@.vault_pass_recette \
  playbooks/deploy.yml --extra-vars "force_rebuild=true"
```

Les services écoutent sur `127.0.0.1:<port>` uniquement. Si le reverse proxy
d'Adventiel tourne sur une **autre** machine que ce serveur (et non en local
dessus), changer le binding `127.0.0.1:` en `0.0.0.0:` dans
`docker-compose.yml` pour les services concernés, et restreindre l'accès à ces
ports par pare-feu à l'IP de leur proxy.

## 5. Vérifier

```bash
./health_check.sh --local   # vérifie via 127.0.0.1:<port>, sans dépendre du proxy
./health_check.sh           # vérifie via les vrais domaines (une fois le proxy Adventiel actif)
```

Dans les deux modes, le script vérifie aussi les sauvegardes : dernière
sauvegarde de moins de 26 h et archivage des WAL sans échec (voir §6).
Maildev n'est vérifié qu'en recette (`--local`).

## 6. Sauvegardes (pgBackRest)

### Principe

- Les WAL sont archivés **en continu** dans le dépôt pgBackRest : la base peut
  être restaurée à n'importe quel instant couvert par les sauvegardes.
- Sauvegarde **complète le dimanche à 3 h**, **différentielle du lundi au
  samedi à 3 h** (heure du serveur), lancées par la crontab de l'utilisateur
  qui déploie (`crontab -l`, entrées `#Ansible: fishola - sauvegarde
  pgBackRest …`). Journal : `~/fishola-pgbackrest.log`.
- Dépôt chiffré (AES-256) dans le volume Docker `fishola_pgbackrest`, sur le
  même serveur que la base (voir « À arbitrer »).
- Rétention (`docker/postgres/pgbackrest.conf`) : complètes conservées
  180 jours, 26 différentielles (environ un mois).
- pgBackRest est installé dans `docker_postgres` (version épinglée dans
  `docker/postgres/Dockerfile`) : toutes les commandes passent par
  `docker compose exec -T -u postgres docker_postgres …`. `-u postgres` est
  obligatoire (`exec` tourne en root par défaut).

### Phrase de chiffrement (avant le premier déploiement)

```bash
openssl rand -base64 48
cd ansible
ansible-vault edit --vault-id recette@.vault_pass_recette inventories/recette/group_vars/all/vault.yml
# ajouter : vault_pgbackrest_cipher_pass: "<phrase générée>"
```

La production a déjà sa propre phrase, générée avec ses autres secrets (#282).

Enregistrer aussi cette phrase dans le KeePass de l'équipe, **hors du
serveur** : sans elle, les sauvegardes sont illisibles, y compris pour
restaurer après la perte du serveur. Ne pas la changer sur un dépôt existant :
les sauvegardes déjà faites restent chiffrées avec l'ancienne.

### Premier déploiement

- `docker_postgres` est recréé (nouvelle image, `archive_mode` qui ne s'active qu'au
  redémarrage) : courte coupure de la base et du backend, à planifier en
  production.
- Le playbook crée la stanza `fishola`, remet à zéro les compteurs
  d'archivage (les tentatives d'avant la stanza ont échoué) puis lance
  `pgbackrest check`.
- Aucune sauvegarde n'existe avant la première nuit : `health_check.sh`
  signale `ÉCHEC Sauvegarde` jusque-là. Pour en faire une tout de suite :

```bash
docker compose exec -T -u postgres docker_postgres pgbackrest --stanza=fishola --type=full backup
```

### Consulter

```bash
docker compose exec -T -u postgres docker_postgres pgbackrest --stanza=fishola info
tail -n 50 ~/fishola-pgbackrest.log
```

### Restaurer

La base doit être **arrêtée**. La restauration se lance dans un conteneur
ponctuel de la même image (mêmes volumes, même phrase de chiffrement) :

```bash
docker compose stop fishola-backend docker_postgres

# a) Dernier état connu (dernière sauvegarde + tous les WAL archivés)
docker compose run --rm --no-deps -u postgres --entrypoint pgbackrest docker_postgres \
  --stanza=fishola --delta restore

# b) ou état à un instant donné (ex. juste avant une suppression accidentelle)
docker compose run --rm --no-deps -u postgres --entrypoint pgbackrest docker_postgres \
  --stanza=fishola --delta --type=time --target="2026-10-16 14:00:00+02" \
  --target-action=promote restore

docker compose up -d --wait
docker compose exec -T -u postgres docker_postgres pgbackrest --stanza=fishola check
```

Au redémarrage, PostgreSQL rejoue les WAL jusqu'à la cible puis repart sur
une nouvelle timeline ; l'archivage et les sauvegardes suivantes continuent
normalement. `--delta` ne réécrit que les fichiers qui diffèrent.
L'avertissement `unknown group 'root' in backup manifest` est sans
conséquence.

Procédure validée sur une copie locale de la stack (restauration à un instant
donné annulant un `DROP TABLE`) ; **à rejouer sur la recette** avant la mise
en production.

### En cas d'échec

- Diagnostic : `docker compose logs --tail 100 docker_postgres` (erreurs
  d'`archive-push`), `pgbackrest --stanza=fishola check`, journal cron.
- **Un archivage bloqué accumule les WAL dans `pg_wal` jusqu'à remplir le
  disque et arrêter la base** : à traiter sans attendre (disque plein, droits
  sur le volume, phrase de chiffrement absente du `.env`…).
- `failed_count` ne redescend pas tout seul : une fois la cause corrigée et
  `pgbackrest check` revenu au vert, le remettre à zéro :

```bash
docker compose exec -T -u postgres docker_postgres psql -c "SELECT pg_stat_reset_shared('archiver')"
```

### À arbitrer avec Adventiel (Lot 2)

- **Copie hors serveur** : le dépôt est sur la même machine que la base, il
  ne protège donc pas d'une perte du serveur ou du disque. Options : stockage
  S3 en second dépôt (`repo2-type=s3` dans `pgbackrest.conf`), ou serveur
  pgBackRest distant (conteneur `woblerr/pgbackrest` en mode TLS).
- Rétention définitive.
- Canal d'alerte : `health_check.sh` n'est lancé par aucune tâche planifiée,
  à brancher sur leur supervision.
- Fenêtre de redémarrage de `docker_postgres` en production.

## 7. Superset : passer un tableau de bord de la recette à la production

Un tableau de bord se conçoit sur la recette
(`https://dashboard-peche-recette.carnet-peche.fr`), puis s'exporte et
s'importe en production (`https://dashboard-peche.carnet-peche.fr`). La même
procédure marche dans l'autre sens. Se connecter avec un compte Admin des deux
côtés : l'import peut créer ou modifier la connexion à la base.

L'export est un ZIP de fichiers YAML : tableau de bord, graphiques, jeux de
données (datasets) et connexion « Carnet de pêche DWH ». Il ne contient
**aucune donnée** et le mot de passe de la connexion y est masqué
(`XXXXXXXXXX`). Chaque objet est identifié par son UUID, conservé d'un
environnement à l'autre.

Un import de tableau de bord crée les graphiques et datasets absents mais **ne
modifie jamais ceux qui existent déjà**, même avec écrasement : il ne remplace
que le tableau de bord lui-même (disposition, filtres). D'où deux cas.

### Exporter (recette)

- **Premier transfert** (le tableau de bord n'existe pas en production) : menu
  **Dashboards**, colonne **Actions** de la ligne, icône **Export**. Un seul ZIP
  suffit.
- **Mise à jour** d'un tableau de bord déjà importé : exporter aussi ses
  datasets (menu **Datasets**) et ses graphiques (menu **Charts**) : **Bulk
  select**, cocher les éléments du tableau de bord, puis **Export**. On obtient
  trois ZIP.

### Importer (production)

1. Importer chaque ZIP dans le menu dont il vient, **dans cet ordre** :
   datasets (**Datasets** > **Import datasets**), graphiques (**Charts** >
   **Import charts**), puis tableau de bord (**Dashboards** > **Import
   dashboards**). Superset vérifie le type de chaque ZIP : celui des graphiques
   est refusé par le menu Dashboards, et inversement.
2. La connexion « Carnet de pêche DWH » porte le même UUID dans les deux
   environnements : `superset-init` le fixe à chaque déploiement
   (`docker/superset/pin_dwh_database_uuid.py`). L'import la reconnaît donc et
   garde son mot de passe. Si Superset demande quand même le mot de passe de
   `databases/Carnet_de_peche_DWH.yaml`, l'un des deux serveurs n'a pas été
   redéployé depuis l'ajout de ce script : redéployer (§4) plutôt que saisir le
   mot de passe, qui donnerait à la connexion l'UUID de l'export.
3. Pour un objet qui existe déjà (même UUID), Superset demande confirmation
   (taper `OVERWRITE`) : il est remplacé par la version de la recette. **Toute
   modification faite directement en production est perdue** : toujours
   modifier sur la recette, puis réimporter.
4. Ouvrir le tableau de bord en production et vérifier que les graphiques
   s'affichent (les tables du schéma `dwh` sont les mêmes dans les deux
   environnements, seules les données diffèrent).

### Ce que l'export ne transporte pas

À configurer à la main dans chaque environnement :

- les utilisateurs, rôles et filtres de lignes par fédération (RLS sur
  `county`, voir `docs/architecture-dwh.md`) ;
- les propriétaires : le compte qui importe est ajouté aux propriétaires du
  tableau de bord.

### Tableau de bord CPUE

Le tableau de bord « CPUE — captures par unité d'effort » (filtres Année,
Espèce, Département ; camembert de l'effort par espèce ciblée dont un clic
filtre tout le tableau de bord sur l'espèce ; carte de la CPUE par
département) est généré depuis le dépôt
(`docker/superset/dashboards/cpue/`) :

```bash
python3 docker/superset/dashboards/cpue/build_bundle.py /tmp/cpue   # PyYAML requis
```

Le script écrit `cpue_datasets.zip`, `cpue_charts.zip` et `cpue_dashboard.zip`.
Pour une première installation sur la recette, importer `cpue_dashboard.zip`
seul ; pour appliquer une version modifiée du script à un tableau de bord déjà
importé, importer les trois dans l'ordre du point 1 ci-dessus. Ensuite, le
passage en production suit la procédure de cette section.

Le calcul de la CPUE est décrit en tête de `cpue_sortie_espece.sql` : une
ligne par sortie et par espèce, pour qu'un filtre sur une espèce garde les
heures de toutes les sorties, y compris celles où elle n'a pas été prise.

### Tableau de bord CPUE par département

Le tableau de bord « CPUE par département » montre un seul département à la
fois (filtre Département obligatoire, puis Année et Espèce) : CPUE par mois,
par année, par espèce, et pour les 20 milieux les plus pêchés du département
(graphique et tableau). Ces 20 milieux sont ceux qui cumulent le plus d'heures
de pêche dans le département, toutes années et espèces confondues : la liste
ne bouge pas avec les filtres. Le nombre de milieux se règle avec
`TOP_WATER_BODIES` dans le script.

Une carte (deck.gl Polygon, fond OpenStreetMap) montre ces 20 milieux colorés
selon leur CPUE, par classes fixes (`CPUE_MAP_CLASSES` dans le script), et se
centre sur le département choisi. Elle lit son propre jeu de données
(`cpue_departement_carte_milieu`), qui joint la table `dwh.water_body_shape`
construite par dbt : **lancer `dbt build` avant d'importer** le tableau de bord
dans un environnement où cette table n'existe pas encore.

```bash
python3 docker/superset/dashboards/cpue_departement/build_bundle.py /tmp/cpue_departement
```

Le script écrit `cpue_departement_datasets.zip`, `cpue_departement_charts.zip`
et `cpue_departement_dashboard.zip`, à importer comme ceux du tableau de bord
CPUE. Le jeu de données est décrit en tête de
`cpue_departement_sortie_espece.sql`. Les deux scripts partagent
`docker/superset/dashboards/superset_bundle.py`.

## Variables d'environnement

Toute la configuration vit dans `ansible/inventories/<env>/group_vars/all/vars.yml`
(non secret) et `vault.yml` (secret, chiffré) — plus de `.env` à
copier/éditer à la main. Les propriétés backend au-delà de celles
déjà couvertes par `docker-compose.yml` (liste complète dans
`doc/MEP-initiale.md`) restent surchargeables via variable d'environnement
Quarkus standard (`fishola.xxx-yyy` → `FISHOLA_XXX_YYY`), à ajouter dans le
service `fishola-backend` de `docker-compose.yml` et dans
`ansible/templates/dotenv.j2` si besoin.

## Limites actuelles

- Dagster (visé par l'architecture cible, cf. `CLAUDE.md` §2.2) n'est pas
  encore implémenté : le data warehouse Darwin Core est reconstruit chaque
  nuit par cron (`docs/architecture-dwh.md`).
- Sauvegardes (§6) : pas encore de copie hors serveur ni d'alerte
  automatique en cas d'échec, à arbitrer avec Adventiel.


## Chargement des entités hydo:

docker compose exec -T -u postgres docker_postgres psql -d fishola -c "SELECT count(*) FROM water_entity;"

PG_CONTAINER=carnet_peche-docker_postgres-1 PGPASSWORD="$POSTGRES_PASSWORD"   ./scripts/import_hydro_france.sh ./data 01 02 03 04 05 06 07 08 09 10 11 12 13 14 15 16 17 18 19 2A 2B 21 22 23 24 25 26 27 28 29 30 31 32 33 34 35 36 37 38 39 40 41 42 43 44 45 46 47 48 49 50 51 52 53 54 55 56 57 58 59 60 61 62 63 64 65 66 67 68 69D 69M 70 71 72 73 74 75 76 77 78 79 80 81 82 83 84 85 86 87 88 89 90 91 92 93 94 95 971 972 973 974 975 976 977 978
