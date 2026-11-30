# NetPulse — TCP, HTTP & HTTPS monitoring

NetPulse est un outil de supervision réseau local écrit en Java 21. Il vérifie la disponibilité de services TCP, HTTP et HTTPS configurés, conserve les résultats et les présente dans un tableau de bord web.

## Objectif

Relier programmation Java, réseaux TCP/IP, administration système et observabilité. Le projet est conçu comme un laboratoire pédagogique reproductible, sans framework externe et sans service cloud payant.

## Démarrage (macOS / Linux)

Prérequis : JDK 21 ou supérieur, Bash et Maven (macOS : `brew install maven`). Python 3 est nécessaire uniquement pour le service de démonstration.

```bash
java -version
javac -version
bash scripts/test.sh
bash scripts/run.sh
```

Ouvrir <http://127.0.0.1:8080> dans le navigateur. Arrêter avec Ctrl+C. Si le port 8080 est occupé, modifier `server.port` et les ports de `target.dashboard` et `target.dashboard-http` dans `netpulse.properties` avant de relancer.

## Démonstration : panne et rétablissement

1. Démarrer NetPulse dans un premier terminal. La cible `dashboard` doit passer à `UP` ; `demo-service` doit être en erreur si le port 9090 est libre.
2. Dans un deuxième terminal, lancer `bash scripts/demo-service.sh`. Après quelques secondes, `demo-service` doit passer à `UP`.
3. Arrêter le service avec Ctrl+C. Le tableau doit montrer une panne (`REFUSED` sur la boucle locale).
4. Redémarrer le service et observer le retour à `UP`, l'historique et la proportion des sondes réussies.
5. Arrêter puis relancer NetPulse : l'historique local est relu depuis `data/history.sqlite`.

## Architecture

```mermaid
flowchart TD
  A[Configuration Properties] --> B[Monitor / ordonnanceur]
  B --> C[Pool de threads]
  C --> D[TcpProbe / Socket ou HttpProbe / HttpClient]
  D --> E[History / SQLite]
  E --> F[Dashboard / HTTP JSON]
  F --> G[Interface web]
```

| Classe | Responsabilité |
|---|---|
| `Main` | Initialisation de l'application |
| `Config`, `Target` | Lecture et validation de la configuration |
| `TcpProbe`, `HttpProbe`, `Result` | Sondes TCP et HTTP(S), mesure et résultat |
| `Monitor` | Ordonnancement et parallélisme |
| `History` | Historique, persistance SQLite et synchronisation |
| `Dashboard`, `Json` | API HTTP locale et encodage JSON |

## Configuration

```properties
server.port=8080
check.interval.seconds=5
check.timeout.ms=1500
check.workers=4
history.limit=2000
target.dashboard=127.0.0.1,8080
target.demo-service=127.0.0.1,9090
target.dashboard-http=127.0.0.1,8080,http,/
```

Une entrée `target.<identifiant>=hôte,port` correspond à un service TCP. Pour HTTP(S), utiliser `target.<identifiant>=hôte,port,http,/health` ou `target.<identifiant>=hôte,port,https,/health`. Seuls les statuts 2xx sont considérés UP ; les redirections ne sont pas suivies, les certificats HTTPS sont validés par Java. Les anciens CSV à quatre colonnes restent lisibles ; les nouvelles lignes ajoutent le code HTTP. Configurer uniquement des services possédés ou explicitement autorisés. Ce logiciel n'effectue pas de découverte de réseau ni de scan de plages d'adresses. Modifier la configuration puis redémarrer le programme ; utiliser un nouveau fichier historique si une cible change d'adresse tout en gardant son identifiant.

## API

```bash
curl http://127.0.0.1:8080/api/status
curl http://127.0.0.1:8080/api/history
```

- `/api/status` : configuration des cibles et dernier résultat connu.
- `/api/history` : historique récent, ordonné selon l'enregistrement des résultats.
- `/` : interface web locale.

Les méthodes autres que GET sont refusées. Le serveur écoute exclusivement sur 127.0.0.1. L'API n'est pas conçue pour être exposée à Internet.

## Tests et intégration continue

`bash scripts/test.sh` compile et lance 25 vérifications sans bibliothèque de test supplémentaire : port TCP ouvert/fermé, configuration, validation, mémoire bornée, relecture du CSV, échappement JSON, API et erreurs HTTP. Le workflow `.github/workflows/ci.yml` automatise cette commande lors des pushes et pull requests. Le fichier CI est fourni mais son exécution sur GitHub reste à vérifier après publication.

## Conteneur (optionnel, laboratoire Linux)

```bash
docker build -t netpulse .
docker run --rm --network host netpulse
```

La boucle locale du serveur impose un accès via le réseau hôte sous Linux. Le réseau hôte n'est pas équivalent sur toutes les versions de Docker Desktop ; sur macOS, préférer le lancement natif. L'image est prévue avec un utilisateur non-root. Le Dockerfile n'a pas été testé dans l'environnement de développement initial.

## Limites et perspectives

- Un port ouvert ne prouve pas que l’application est saine. HTTP(S) vérifie le code de réponse, pas le contenu ni la logique métier. La négociation TLS HTTPS utilise la configuration de confiance du JDK ; le test de bout en bout HTTPS reste à réaliser.
- Le temps mesuré est celui d’une tentative de connexion TCP ou de réception des en-têtes HTTP(S), pas une latence ICMP. Le timeout socket ne borne pas nécessairement le temps de résolution DNS.
- Les vérifications sont périodiques avec délai fixe après la fin d'un cycle, pas une mesure continue de SLA.
- L'historique en mémoire est borné ; la base SQLite sur disque grandit. Une politique de rétention reste à prévoir.
- Pas d'authentification, d'alertes distantes ni de déploiement distribué. Le serveur est destiné à une démonstration locale.

## Notes de développement

Le dossier initial est un prototype élaboré avec assistance IA. Avant de le présenter comme projet personnel, exécuter les tests, réaliser la démonstration, comprendre les classes et apporter des améliorations personnelles documentées. Les résultats de CI, contributions et captures doivent refléter le travail réellement effectué.

### Gestion dynamique des cibles

Le tableau de bord permet d'ajouter, de remplacer et de supprimer une cible sans redémarrage. Les modifications sont enregistrées atomiquement dans `data/targets.properties` (ou à côté du CSV choisi au lancement). Ce fichier devient prioritaire pour la liste des cibles ; les autres paramètres restent dans `netpulse.properties`. Une modification nécessite un nouvel identifiant, et les identifiants retirés ne sont pas réutilisables afin de ne pas mélanger des séries historiques. Une sonde déjà lancée peut encore produire une dernière mesure pour une cible supprimée. La prochaine série de sondes utilise la nouvelle liste. L'historique n'est pas effacé.

API locale : `POST /api/targets` (ajout), `PUT /api/targets` (remplacement avec `oldId`), `DELETE /api/targets` (suppression par `id`). Corps `application/x-www-form-urlencoded`, en-tête `X-NetPulse-Action: 1`. Ne pas exposer ce tableau de bord sur Internet : il ne possède pas de système d'authentification. N'ajouter que des services que l'on est autorisé à superviser.

### Incidents locaux

Une cible ouvre un incident à la troisième sonde consécutive en échec. La première sonde `UP` clôture cet incident. Un changement de type d'erreur ne crée pas de doublon. Le tableau de bord et `GET /api/incidents` affichent les incidents ouverts et les 100 derniers incidents rétablis. Au lancement normal, les incidents sont reconstruits depuis la base SQLite complète, indépendamment de la fenêtre d'historique en mémoire. Les cibles retirées ne sont pas considérées comme rétablies et ne sont pas comptées parmi les incidents actifs. Les heures de détection et de rétablissement sont celles des sondes, non les instants exacts de panne. Les alertes restent locales : aucun e-mail ou webhook n'est envoyé.

### Stockage SQLite

Le lancement normal crée `data/history.sqlite` avec le pilote Xerial JDBC. La première ouverture importe l'ancien `data/history.csv` dans une transaction unique ; le CSV reste intact, et un marqueur empêche une deuxième importation. Une ligne invalide interrompt la migration sans import partiel. Les nouvelles sondes sont enregistrées uniquement dans SQLite. Le second argument du programme reste le chemin du CSV historique (par défaut `data/history.csv`) ; la base est créée à côté, avec le suffixe `.sqlite`. La configuration dynamique reste dans `data/targets.properties`. Ne pas supprimer la base pour revenir au CSV : les nouvelles mesures n'y sont plus écrites.

```bash
sqlite3 data/history.sqlite 'SELECT COUNT(*) FROM probes;'
sqlite3 -header -column data/history.sqlite 'SELECT target_id, status, http_status, latency_ms FROM probes ORDER BY seq DESC LIMIT 10;'
```

Le script de tests exécute les 45 tests historiques puis 7 vérifications SQLite (migration, persistance, compteurs, incidents et restauration). La première exécution de Maven nécessite une connexion à Maven Central. Le JAR doit être lancé avec les dépendances dans le classpath ; utiliser `scripts/run.sh`. Les données restent locales, non authentifiées ; ne pas exposer l'interface sur Internet.

### Analyses et export

La navigation latérale donne accès aux services, incidents, analyses et historique. Les statistiques par service (taux de sondes réussies, moyenne et P95 des durées réussies) utilisent la fenêtre en mémoire et ne représentent pas un SLA temporel. Les exports `GET /api/export.csv` et `GET /api/export.json` téléchargent jusqu’aux 10 000 dernières mesures de SQLite, dans leur ordre d’insertion, tous services confondus. Les filtres du tableau d’historique n’affectent pas ces exports. Pour les fixtures CSV, l’export est limité à la fenêtre en mémoire.
