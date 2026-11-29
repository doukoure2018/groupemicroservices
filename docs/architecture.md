# Architecture et technologies

État relevé dans le code le 29 novembre 2026.

L'application est une plateforme à deux domaines métier, le transport (billetterie)
et l'immobilier, en Guinée. Elle se compose d'un serveur Java en microservices,
d'un site React et d'une application mobile Expo.

## Vue d'ensemble

```
            Site web (React)        Application mobile (Expo)
                    \                    /
                     \    HTTPS (nginx)  /
                      ▼                 ▼
                  Passerelle (gateway, port 9000)
                    │  vérifie le jeton JWT
   ┌────────────┬───┴────────┬──────────────┬─────────────────┐
   ▼            ▼            ▼              ▼                 ▼
authorization  userservice  billetterie   immobilier      notification
server (8090)  (8095)       service (8097) service (8098)  server (8096)
   │            │            │              │                 ▲
   └────────────┴──── PostgreSQL 16 ────────┘                 │
                             │                                │
                             └──────── Kafka (événements) ────┘
```

## Serveur (`microservers/`)

**Socle :** Java 21, Spring Boot 3.4.1, Spring Cloud 2024.0.0, Maven multi-modules, Lombok.

| Module | Port | Rôle |
|---|---|---|
| `gateway` | 9000 | Point d'entrée unique, routage et contrôle des jetons (Spring Cloud Gateway MVC) |
| `authorizationserver` | 8090 | Connexion OAuth2 (Spring Authorization Server), jetons JWT, connexion Google |
| `userservice` | 8095 | Comptes, rôles, profils |
| `billetterieservice` | 8097 | Offres, commandes, billets, sièges, tarification, paiements, rappels planifiés, notifications push |
| `immobilierservice` | 8098 | Agences, biens, photos, visites, demandes, favoris, signalements, conformité |
| `notificationserver` | 8096 | E-mails déclenchés par Kafka. Hors du build Maven commun, il se lance à part. |
| `discoveryserver` | 5003 (8761 en production) | Registre Eureka. Il tourne en production et les services s'y inscrivent, mais il ne sert pas au routage. |
| `clients` | – | Client Feign partagé vers `userservice` |
| `database-migrations` | – | Migrations Flyway (`V1` à `V45`) |

Les ports ci-dessus sont ceux du développement local. En production, la passerelle
joint les services par leur nom de conteneur, sur des ports internes en partie
différents (par exemple 8091 à 8093).

### Accès aux données

SQL écrit à la main avec `JdbcClient`, rangé dans des classes `query/`
(`authorizationserver` utilise aussi `JdbcTemplate` dans un fichier). Aucune
entité JPA n'existe, même si le starter JPA est déclaré dans les POM : le dossier
`domain/` contient de simples objets. Une partie de la logique vit en base :
déclencheurs (compteur de places des offres) et procédures stockées.

### Échanges entre services

- **Synchrones :** OpenFeign, par adresse directe et non par Eureka.
- **Asynchrones :** Kafka, sur le sujet `NOTIFICATION_TOPIC`.
- **Sécurité :** chaque service valide les jetons JWT auprès de la clé publique
  (JWKS) du serveur d'autorisation.

### Services extérieurs

- **Paiement :** Chap Chap Pay (en service sur test) et CinetPay (en attente de ses clés).
- **Notifications push :** Firebase Cloud Messaging (`firebase-admin`).
- **Photos :** OVH Object Storage, compatible S3, via le SDK AWS. MinIO sert en local.
- **E-mail :** Gmail SMTP. La dépendance SendGrid est présente mais n'est pas utilisée.
- **Cartes et adresses :** Google Places et OpenStreetMap, appelés par des points relais.

## Interfaces (`sira-frontend/`, monorepo npm workspaces)

### Code partagé (`packages/`)

Ce code ne doit jamais être dupliqué entre le web et le mobile.

- `@sira/core` : modèles, statuts, formatage des dates et des montants ;
- `@sira/api-client` : appels typés vers la passerelle ;
- `@sira/auth` : connexion OAuth2 PKCE et gestion de session.

### Site (`apps/web`)

- React 19.3, TypeScript 5.7, Vite 6 ;
- PrimeReact 10 (ne pas passer en 11, incompatible) et PrimeIcons ;
- TanStack Query 5, react-router-dom 7, `qrcode.react` pour les billets ;
- trois espaces : parcours public, espace client, back-office derrière `RequireRole`.

### Mobile (`apps/mobile`)

- Expo SDK 58, React Native 0.88, Expo Router ;
- modules Expo : SecureStore pour les jetons, Camera pour le scanner de billets,
  Notifications, Web Browser pour le paiement, Image Picker, Linking pour les
  liens profonds ;
- connexion Google native et QR codes en SVG ;
- construction et signature par EAS, paquet `com.synergiaguinee.app` ;
- React doit rester en une seule version dans tout le monorepo (19.3.0).

### Ancien mobile (`mobile_app/`)

Flutter (Dart 3.8), avec Dio, Provider, go_router, Firebase Messaging,
`mobile_scanner` et Google Sign-In. Conservé jusqu'à ce qu'Expo couvre le même
périmètre.

### Tests

- Suite Playwright de bout en bout sur le site (12 fichiers de test, dans `sira-frontend/e2e`).
- Aucun test unitaire côté web, mobile ou paquets.
- 3 classes de test Java seulement.

## Infrastructure et livraison

- **Base :** PostgreSQL 16 avec PostGIS (image `postgis/postgis:16-3.4`), port 5433 dans le conteneur, 5435 sur le poste (applications locales et profil Flyway `local`).
- **Messagerie :** Kafka 7.4 avec Zookeeper.
- **Conteneurs :** images construites par Jib, publiées sur Docker Hub
  (`doukoure93/billetterie-*`, `sira-web`) et orchestrées par `docker-compose.yml`.
  pgAdmin est fourni pour l'administration.
- **Intégration continue :** trois workflows GitHub Actions.
  - `backend-ci` construit et teste ;
  - `backend-cd` déploie le serveur et les vhosts nginx ;
  - `frontend-react-cd` déploie le site.
  La production ne se déploie que sur déclenchement manuel.
- **Hébergement :** VPS OVH, avec une pile de test et une pile de production sur la
  même machine, derrière nginx (`nginx/`).
- **Domaine :** bascule de `sira-guinee.com` vers `synergia-guinee.com` préparée
  (voir `bascule-domaine-synergia.md`).

## Arborescence du dépôt

```
groupemicroservices/
├── microservers/            serveur Java (modules Maven ci-dessus)
│   ├── migrate-local.sh     migrations sur la base locale
│   └── migrate-prod.sh      migrations sur la production
├── sira-frontend/
│   ├── apps/web/            site React
│   ├── apps/mobile/         application Expo
│   ├── packages/            code partagé @sira/*
│   └── e2e/                 tests Playwright
├── mobile_app/              ancienne application Flutter
├── nginx/                   vhosts de test et de production
├── docs/                    documentation (déploiement, dettes, publication…)
└── docker-compose.yml
```
