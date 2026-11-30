# Atelier personnel — préparer une démonstration et un entretien

## Étape 1 : exécuter et comprendre

- Installer un JDK 21 et vérifier `java -version`, `javac -version`.
- Lancer les tests et lire chaque méthode de `NetPulseTest`.
- Démarrer NetPulse et le service de démonstration ; constater UP → REFUSED → UP.
- Expliquer pourquoi un Socket TCP ne remplace pas un ping ICMP ni une requête HTTP.

## Étape 2 : personnaliser réellement le projet

1. Ajouter un service local autorisé dans `netpulse.properties` et tester un port disponible puis indisponible.
2. Ajouter un compteur de pannes consécutives dans le modèle Java. Le rendre visible dans `/api/status` et dans le tableau.
3. Écrire au moins un test vérifiant le compteur et sa remise à zéro après retour à UP.
4. Améliorer le README avec des captures prises pendant les tests et expliquer les difficultés rencontrées.
5. Après cela, réaliser une sonde HTTP ou HTTPS avec `java.net.http.HttpClient` pour distinguer une connexion TCP réussie d'un HTTP 500.

## Étape 3 : GitHub

Créer un dépôt public vide `netpulse-java`. Vérifier que le dossier ne contient aucune donnée confidentielle (fichier de configuration réel, historique, tokens). Dans le projet :

```bash
git init -b main
git add .
git commit -m "Initial NetPulse TCP monitoring prototype"
git remote add origin https://github.com/VOTRE_COMPTE/netpulse-java.git
git push -u origin main
```

Utiliser de nouveaux commits pour chaque amélioration personnelle effectivement réalisée. Ne pas fabriquer un historique de développement ou antidater des commits. Vérifier l'onglet Actions et le résultat de la CI avant de communiquer le lien.

## Questions d'entretien

- Pourquoi Java 21 ? Quel est le rôle d'un record ?
- Comment fonctionne le three-way handshake TCP ?
- Comment les exceptions Socket distinguent-elles port fermé et expiration du délai ?
- Pourquoi un pool de threads borné plutôt qu'un thread par cible ?
- Pourquoi synchroniser les opérations de History ?
- Pourquoi écouter sur 127.0.0.1 ? Que faudrait-il avant une exposition distante ?
- Que signifie vraiment le pourcentage de sondes réussies ?
- Comment améliorer le stockage, les alertes et les checks HTTP ?
- Quels changements as-tu personnellement développés ? Comment les as-tu testés ?

## Présentation en 90 secondes

NetPulse surveille des endpoints TCP définis par configuration. Un ordonnanceur lance des sondes Java sur un pool de threads. Chaque sonde tente une connexion TCP, classe le résultat et mesure sa durée. Un historique CSV garde les résultats entre deux exécutions. Une API HTTP locale fournit l'état et l'historique à un tableau de bord. Le projet illustre les sockets, les exceptions, la concurrence et l'observabilité. Le scénario de démonstration arrête et redémarre un service local pour prouver la détection des changements. Expliquer ensuite précisément ses propres contributions et les limites du prototype.
