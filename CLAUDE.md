# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Project Overview

Plateforme guinéenne à deux domaines métier : transport (billetterie) et immobilier. Serveur Spring Boot en microservices, site React, application mobile en cours de reconstruction en React Native (Expo) dans `sira-frontend/apps/mobile` ; l'ancienne application Flutter (`mobile_app/`) reste en place jusqu'à la parité. Détail complet : `docs/architecture.md`.

## Tech Stack

- **Serveur** : Java 21, Spring Boot 3.4.1, Spring Cloud 2024.0.0, Maven multi-modules, Lombok
- **Accès aux données** : SQL écrit à la main avec `JdbcClient`, dans les classes `query/`. Aucune entité JPA (le starter JPA est déclaré mais inutilisé) ; `domain/` contient de simples objets
- **Base** : PostgreSQL 16 + PostGIS, partagée par tous les services ; port 5433 dans le conteneur, 5435 sur le poste
- **Messagerie** : Kafka (sujet `NOTIFICATION_TOPIC`) ; **e-mail** : Gmail SMTP (la dépendance SendGrid est inutilisée)
- **Auth** : Spring Authorization Server (OAuth2, JWT), validation par JWKS dans chaque service
- **Site** : React 19.3 + TypeScript + Vite, PrimeReact 10, TanStack Query, react-router-dom 7
- **Mobile** : Expo SDK 58 + Expo Router (`EXPO_PUBLIC_ENV=test|prod`, test par défaut)
- **Monorepo** `sira-frontend/` (npm workspaces) : `@sira/core` (modèles, statuts, formatage), `@sira/api-client` (API typée), `@sira/auth` (PKCE, sessions), résolus via leur `dist/`

## Architecture

### Microservices (`microservers/`)

| Service | Port local | Rôle |
|---|---|---|
| gateway | 9000 | Point d'entrée unique |
| authorizationserver | 8090 | OAuth2 / JWT, connexion Google |
| userservice | 8095 | Comptes, rôles, profils |
| billetterieservice | 8097 | Offres, commandes, billets, sièges, paiements, rappels planifiés, push |
| immobilierservice | 8098 | Tout le domaine immobilier (agences, biens, photos, visites, demandes) |
| notificationserver | 8096 | E-mails consommés depuis Kafka |
| discoveryserver | 5003 (8761 en prod) | Registre Eureka |
| clients | – | Client OpenFeign partagé vers userservice |
| database-migrations | – | Migrations Flyway |

- **Routes de la passerelle** : `/authorization/**`, `/user/**`, `/billetterie/**`, `/notification/**`, `/immo/**`.
- **Eureka** : les services s'y inscrivent, mais il ne sert pas au routage en production. La passerelle appelle les services par leur nom de conteneur (`gateway/src/main/resources/application-prod.yml`), et le client Feign passe par `USERSERVICE_URL`. Les ports internes de production diffèrent en partie des ports locaux.
- **notificationserver** n'est pas déclaré dans les modules du POM parent : il se construit à part (voir les commandes).
- **Paquets d'un service** : `io.multi.<service>` avec `domain/`, `dto/`, `query/` (SQL), `repository/`, `service/`, `resource/` (REST), `security/` ou `securite/`.

### Site (`sira-frontend/apps/web/src`)

- `pages/` : pages publiques et client ; `pages/admin/` : back-office derrière `AdminLayout` + `RequireRole` (`ReferentielCrud.tsx` est le CRUD générique) ; `pages/accueil/` : sections éditoriales de l'accueil
- `components/` : interface partagée ; `api.ts` / `auth-context.tsx` : client API et session

## Règles de travail

- Toute évolution de schéma passe par une nouvelle migration Flyway (`V{n}__{description}.sql`), numérotée après la dernière existante (V45 au 29 novembre 2026). On ne modifie jamais une migration déjà appliquée.
- Les statuts et modèles partagés entre web et mobile vivent dans `@sira/core` et ne sont jamais dupliqués.
- Le compteur de places des offres est tenu par des déclencheurs en base (`update_offre_places`, V39) : ne pas le recalculer côté Java sans l'avoir vérifié. Exception existante : le changement de date (`modifierDateCommande`) déplace les places en Java, car le déclencheur ne réagit pas à un changement d'offre.
- Toute correction dans billetterieservice est accompagnée d'un test.
- PrimeReact reste en version 10 (la 11 est incompatible) et React en 19.3.0 dans tout le monorepo : une seconde version de React casse le paquet mobile.

## Commandes utiles

### Serveur (depuis `microservers/`)
```bash
mvn clean install -DskipTests              # Construit le parent et tous ses modules (hors notificationserver)
mvn -pl billetterieservice test            # Tests d'un service
mvn -pl userservice spring-boot:run        # Lance un service
cd notificationserver && mvn clean package # notificationserver, après le install du parent
cd notificationserver && mvn spring-boot:run
cd <service> && mvn -ntp -B verify -DskipTests jib:dockerBuild   # Image Docker locale (comme la CD)
```

### Migrations locales
```bash
./microservers/migrate-local.sh   # Lit DB_USERNAME et DB_PASSWORD dans .env, puis flyway:migrate et flyway:info (profil local, port 5435)
```

### Site (depuis `sira-frontend/`)
```bash
npm install
npx tsc -b packages/core packages/api-client packages/auth   # Reconstruit les paquets partagés
npm run dev:web        # Vite sur le port 5173, relaie l'API vers la passerelle :9000
npm run build          # Construit tous les espaces de travail
npm run typecheck
E2E_BASE_URL=http://localhost:5173 E2E_EMAIL=... E2E_PASSWORD=... npm run test:e2e   # Playwright
```

### Mobile (depuis `sira-frontend/apps/mobile`)
```bash
npm run start:test     # expo start avec EXPO_PUBLIC_ENV=test
npm run typecheck      # tsc --noEmit
npx expo-doctor
npm run export:check   # expo export Android de contrôle
```

### Docker Compose (racine)
```bash
docker compose up postgresdb kafka zookeeper -d          # Infrastructure seule
docker compose --profile migration up flyway-migrations  # Migrations
docker compose up -d                                     # Pile complète
```

## Key Configuration Files

- `.env` / `.env.prod` : variables d'environnement (identifiants de base, OAuth, paiement)
- `docker-compose.yml` : orchestration des conteneurs
- `microservers/pom.xml` : POM parent
- `sira-frontend/apps/web/vite.config.ts` : relais de développement vers la passerelle (préfixe `/authorization` retiré en dev seulement)
- `nginx/` : vhosts déposés par `backend-cd.yml` (web de prod sur 127.0.0.1:4203, de test sur 14203)
- `.github/workflows/` : `backend-ci.yml`, `backend-cd.yml` (production sur déclenchement manuel), `frontend-react-cd.yml`
