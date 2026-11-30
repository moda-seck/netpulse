# Guide de validation et de développement

## Prérequis

JDK 21, Maven et Bash. Python 3 est facultatif pour la démonstration locale.

```bash
bash scripts/test.sh
bash scripts/run.sh
```

Le tableau de bord est disponible sur http://127.0.0.1:8080.

## Scénario de validation

Dans un second terminal, lancer `bash scripts/demo-service.sh`. Le service de démonstration écoute sur le port 9090. Arrêter ce serveur, observer trois échecs consécutifs puis vérifier l'ouverture d'un incident. Relancer le serveur et vérifier la clôture de l'incident ainsi que la remise à zéro du compteur.

## Architecture et stockage

- `Monitor` orchestre les sondes concurrentes.
- `TcpProbe` vérifie les connexions TCP ; `HttpProbe` vérifie les réponses HTTP(S).
- `TargetRegistry` gère les cibles et leur configuration persistante.
- `History` et `SqliteHistoryStore` conservent les mesures ; `IncidentTracker` suit les incidents.
- `Dashboard` expose l'API locale et l'interface web.

Les nouvelles mesures sont enregistrées dans SQLite. Le CSV historique est conservé après migration. Les statistiques affichées portent sur la fenêtre en mémoire ; les exports couvrent jusqu'aux 10 000 dernières mesures persistées.

```bash
sqlite3 data/history.sqlite 'PRAGMA integrity_check;'
curl http://127.0.0.1:8080/api/status
curl http://127.0.0.1:8080/api/incidents
```

## Contributions et tests

Le projet est un support d'apprentissage Java développé avec assistance IA. Les validations locales et les manipulations de démonstration sont documentées dans le README. Pour chaque évolution, ajouter des tests ciblés, exécuter la suite complète et vérifier le pipeline CI. Ne pas versionner les données locales, sauvegardes ou identifiants.

## Pistes d'amélioration

- Validation HTTPS de bout en bout.
- Politique de rétention des mesures SQLite.
- Notifications d'incidents.
- Authentification avant toute exposition distante.

Voir le [README](../README.md) pour les limites et la configuration détaillée.
