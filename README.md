# NetPulse

**Supervision réseau et applicative en Java 21**

NetPulse est un laboratoire local d'observabilité : il surveille des services TCP, HTTP et HTTPS, détecte les incidents persistants et présente les mesures dans une interface web. Le projet relie développement Java, réseaux, administration système et stockage SQL.

![Java 21](https://img.shields.io/badge/Java-21-orange) ![SQLite](https://img.shields.io/badge/Storage-SQLite-blue) ![Tests locaux](https://img.shields.io/badge/Tests_locaux-59%2F59-brightgreen)

[![Java CI](https://github.com/moda-seck/netpulse/actions/workflows/ci.yml/badge.svg)](https://github.com/moda-seck/netpulse/actions)
![Docker](https://img.shields.io/badge/Docker-validated-blue)
[![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

![Vue d'ensemble de NetPulse sur macOS](docs/screenshots/overview.jpg)

[Version v1.0.0](https://github.com/moda-seck/netpulse/releases/tag/v1.0.0) · [Guide de validation et développement](docs/atelier.md)

## Fonctionnalités

- Sondes TCP et HTTP(S) concurrentes, avec mesure de durée et gestion des erreurs.
- Ajout, remplacement et suppression de services pendant l'exécution.
- Compteur d'échecs consécutifs ; incident ouvert au troisième échec, clôturé au premier succès.
- Stockage SQLite via JDBC, migration transactionnelle de l'ancien CSV et reconstruction de l'historique.
- Tableau de bord web : états, incidents, statistiques, moyenne et P95, filtres et graphique.
- Exports CSV et JSON des 10 000 dernières mesures persistées, tous services confondus.

## Démarrage rapide

Prérequis : JDK 21, Bash, Maven, connexion à Maven Central lors du premier téléchargement. Python 3 est facultatif (démonstration).

```bash
java -version
mvn -version
bash scripts/test.sh
bash scripts/run.sh
```

Ouvrir http://127.0.0.1:8080. Arrêter avec Ctrl+C. Sur macOS, Maven peut être installé avec `brew install maven`.

## Démonstration reproductible

1. Démarrer NetPulse. `dashboard` et `dashboard-http` doivent passer à `UP`.
2. Dans un deuxième terminal, exécuter `bash scripts/demo-service.sh` : le port 9090 devient accessible.
3. Arrêter le serveur de démonstration (Ctrl+C). Après trois sondes consécutives en échec, un incident s'ouvre.
4. Relancer le serveur : la première sonde réussie clôture l'incident et remet le compteur à zéro.
5. Redémarrer NetPulse pour vérifier la conservation de la configuration et de l'historique.

![Incidents et rétablissements](docs/screenshots/incidents.jpg)

![Analyses de performance](docs/screenshots/analytics.jpg)

## Architecture

```mermaid
flowchart TD
  C[Config / TargetRegistry] --> M[Monitor]
  M --> P[Pool de threads]
  P --> T[TcpProbe / Socket]
  P --> H[HttpProbe / HttpClient]
  T --> R[Result]
  H --> R
  R --> S[History / SqliteHistoryStore]
  R --> I[IncidentTracker]
  S --> DB[(SQLite)]
  S --> A[Dashboard / API HTTP]
  I --> A
  A --> W[Interface HTML CSS JavaScript]
  W -->|Gestion des cibles| A
  A --> C
```

| Composant | Responsabilité |
|---|---|
| `Main`, `Config` | Démarrage et paramètres |
| `Target`, `TargetRegistry` | Validation et gestion dynamique des services |
| `Monitor`, `TcpProbe`, `HttpProbe` | Ordonnancement et exécution des sondes |
| `Result`, `History`, `SqliteHistoryStore` | Mesures, mémoire bornée et persistance |
| `IncidentTracker` | Cycle de vie des incidents |
| `Dashboard`, `Json` | Serveur HTTP, API et encodage JSON |

## Configuration

Exemple de `netpulse.properties` :

```properties
server.port=8080
check.interval.seconds=5
check.timeout.ms=1500
check.workers=4
history.limit=2000
target.dashboard=127.0.0.1,8080
target.dashboard-http=127.0.0.1,8080,http,/
target.demo-service=127.0.0.1,9090
```

Pour TCP, utiliser `hôte,port` ; pour HTTP(S), utiliser `hôte,port,http,/health` ou `hôte,port,https,/health`. Les changements réalisés via l'interface sont sauvegardés dans `data/targets.properties`, qui devient prioritaire pour la liste des cibles. Un remplacement utilise un nouvel identifiant afin de ne pas mélanger les mesures historiques. Les identifiants retirés ne sont pas réutilisables.

## API HTTP locale

| Méthode | Route | Fonction |
|---|---|---|
| GET | `/` | Interface web |
| GET | `/api/status` | État des services |
| GET | `/api/history` | Historique récent |
| GET | `/api/incidents` | Incidents ouverts et résolus |
| GET | `/api/export.csv` | Export CSV |
| GET | `/api/export.json` | Export JSON |
| POST | `/api/targets` | Ajouter une cible |
| PUT | `/api/targets` | Remplacer une cible (`oldId`) |
| DELETE | `/api/targets` | Retirer une cible (`id`) |

Les mutations nécessitent un corps `application/x-www-form-urlencoded` et l'en-tête `X-NetPulse-Action: 1`. Des contrôles d'origine sont appliqués ; ils ne remplacent pas une authentification.

```bash
curl http://127.0.0.1:8080/api/status
curl http://127.0.0.1:8080/api/incidents
curl -f http://127.0.0.1:8080/api/export.csv -o netpulse-probes.csv
```

## Données et qualité

Les mesures sont enregistrées dans `data/history.sqlite`. L'ancien fichier `data/history.csv` est conservé intact ; son import est transactionnel, avec un marqueur empêchant les doublons. Une ligne invalide interrompt la migration. Ne pas supprimer la base pour revenir au CSV : les nouvelles mesures n'y sont plus écrites. Le second argument du programme reste le chemin du CSV historique ; la base SQLite est créée à côté.

```bash
sqlite3 data/history.sqlite 'PRAGMA integrity_check;'
sqlite3 -header -column data/history.sqlite 'SELECT target_id, status, http_status, latency_ms FROM probes ORDER BY seq DESC LIMIT 10;'
```

**Validation locale (macOS, Java 21, 30 novembre 2026) : 50 tests Java/API et 9 tests SQLite réussis.** Les tests couvrent notamment les connexions TCP, réponses HTTP 200/503, timeouts, mutations, incidents, migration et exports. Le pipeline GitHub Actions a exécuté avec succès les 59 tests sur Ubuntu avec Java 21. Voir le [rapport CI](https://github.com/moda-seck/netpulse/actions/runs/46434511974) et les [résultats de tests](docs/test-results.txt).

## Docker (optionnel)

```bash
docker build -t netpulse .
docker run --rm --network host netpulse
```

Le serveur écoute sur la boucle locale : ces commandes sont destinées au réseau hôte Linux. Sous macOS, préférer le démarrage natif sauf si le réseau hôte de Docker Desktop est disponible et activé. Validation Docker réussie sur macOS : construction multi-stage, exécution non-root (UID 10001), réponse HTTP 200 et création de la base SQLite.

## Limites et prochaines étapes

- Usage local uniquement, sans authentification. Ne pas exposer l'interface sur Internet ; superviser seulement les services autorisés.
- TCP vérifie la connexion ; HTTP(S) vérifie un statut 2xx sans suivre les redirections ni valider le contenu métier. HTTPS utilise le magasin de confiance du JDK ; le test HTTPS de bout en bout reste à réaliser.
- La durée mesure la connexion TCP ou la réception des en-têtes HTTP(S), pas une latence ICMP. Le timeout socket ne borne pas nécessairement la résolution DNS.
- Les taux de réussite sont calculés sur la fenêtre en mémoire, et non sur un SLA temporel. Les exports sont plafonnés à 10 000 mesures et ne suivent pas les filtres du tableau.
- L'historique SQLite grandit sur disque : une politique de rétention reste à définir. Les alertes sont locales, sans envoi d'e-mail ni webhook.

## Démarche d'apprentissage

Projet de portfolio développé dans le cadre d'un apprentissage de Java, avec assistance IA pour la conception et le code. Les validations locales, la simulation de panne, l'intégration progressive des correctifs et les requêtes SQL ont été réalisées sur macOS. Les captures présentent les mesures de ce laboratoire, pas celles d'une infrastructure de production.
