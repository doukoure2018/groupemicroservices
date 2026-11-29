# Dettes de sécurité

Points relevés et volontairement laissés pour plus tard. Chacun dit où se trouve
le défaut, ce qu'il permet, et la piste de correction.

Relevé du 29 novembre 2026.

## 1. Changement d'e-mail sans vérification

- **Où :** `PATCH /user/update` (userservice), modification de son propre profil.
- **Défaut :** le compte connecté remplace son e-mail sans confirmer la nouvelle
  adresse.
- **Risque :** un jeton volé suffit pour détourner le compte : l'attaquant met
  son adresse, puis s'approprie le mot de passe par « mot de passe oublié ».
- **Piste :** n'appliquer le nouvel e-mail qu'après un lien de confirmation envoyé
  à cette adresse, et prévenir l'ancienne.

## 2. `/forgot-password` révèle les comptes existants

- **Où :** `POST /forgot-password` (authorizationserver, `LoginController`).
- **Défaut :** la réponse dit « Aucun compte trouvé avec cette adresse email ».
- **Risque :** on vérifie à la chaîne quelles adresses ont un compte.
- **Piste :** répondre le même message dans tous les cas (« si un compte existe,
  un e-mail vient d'être envoyé »).

## 3. Aucune limite de tentatives sur le serveur d'autorisation

- **Où :** `POST /api/auth/token`, `/api/auth/register`, `/api/auth/verify-mobile`,
  `/api/auth/google`, `/api/auth/refresh`, `POST /forgot-password`, `POST /register`.
- **Défaut :** aucun frein par appelant. Seul existe le verrouillage d'un compte
  après plusieurs échecs de connexion.
- **Risque :** essais de mots de passe répartis sur de nombreux comptes, envois
  massifs d'e-mails de réinitialisation ou d'inscription.
- **Piste :** limite par adresse IP réelle (voir le point 4 pour la lire de façon
  sûre), au niveau de nginx ou d'un filtre commun.

## 4. Limite contournable de la consultation sans compte

- **Où :** `GET /billetterie/commandes/consultation` (billetterieservice,
  `CommandeResource.appelant` et `LimiteurTentatives`).
- **Défaut :** 10 essais par adresse sur 10 minutes, mais :
  - l'adresse est lue dans la première valeur de `X-Forwarded-For`, que l'appelant
    fabrique à volonté pour repartir de zéro à chaque essai ;
  - au-delà de 10 000 adresses suivies, tous les compteurs sont remis à zéro, ce
    qu'un attaquant peut provoquer exprès.
- **Risque :** deviner des couples numéro de commande et contact.
- **Piste :** prendre l'adresse posée par nginx (dernière valeur ajoutée par le
  proxy de confiance, ou `X-Real-IP` fixé par nginx), et évincer les plus anciens
  compteurs au lieu de tout effacer.

## 5. `/vehicules/immatriculation/{plaque}`

- **Où :** `GET /billetterie/vehicules/immatriculation/{immatriculation}`
  (billetterieservice, `VehiculeResource`).
- **Défaut :** ouverte à tout compte connecté.
- **Risque :** même avec les coordonnées masquées, la réponse confirme qu'une
  plaque roule sur la plateforme et donne son modèle, son type et son statut.
- **Piste :** réserver la route au propriétaire du véhicule et aux administrateurs,
  comme les autres listes de gestion.

## 6. Pas de jeton de service à service pour Feign

- **Où :** client `UserClient` (module `clients`), utilisé par billetterieservice et
  immobilierservice ; routes `/user/getUser/**` et `/user/by-role/**` de userservice.
- **Défaut :** Feign appelle userservice sans aucun jeton. Ces routes acceptent donc
  l'appel anonyme. Depuis le 29 novembre 2026, la passerelle les refuse et
  userservice rejette tout jeton d'utilisateur non administrateur, mais l'appel
  sans jeton reste ouvert.
- **Risque :** tout processus qui atteint le réseau Docker ou le port local du
  serveur (`127.0.0.1:18091` en test, `127.0.0.1:8091` en production) lit le compte
  de n'importe quel utilisateur.
- **Piste :** un client OAuth2 `client_credentials` déclaré dans authorizationserver,
  un `RequestInterceptor` Feign qui y obtient un jeton de service, et des routes
  internes réservées à ce jeton.
