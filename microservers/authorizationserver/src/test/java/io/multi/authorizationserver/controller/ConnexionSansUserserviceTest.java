package io.multi.authorizationserver.controller;

import io.multi.authorizationserver.event.Notification;
import io.multi.authorizationserver.model.User;
import io.multi.authorizationserver.repository.UserRepository;
import io.multi.authorizationserver.service.MobileTokenService;
import io.multi.authorizationserver.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * La connexion par mot de passe et par Google ne passe que par la base, via le
 * dépôt du serveur d'autorisation : la fermeture des routes internes de
 * userservice (getUser, by-role, credential, user/{email}, list) ne peut pas la
 * casser. Ce test le vérifie sur les deux parcours, et sur la structure même du
 * contrôleur.
 */
class ConnexionSansUserserviceTest {

    private final UserService userService = mock(UserService.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final MobileTokenService tokens = mock(MobileTokenService.class);

    @SuppressWarnings("unchecked")
    private final MobileAuthController controleur = new MobileAuthController(userService, userRepository, encoder,
            tokens, (KafkaTemplate<String, Notification>) mock(KafkaTemplate.class));

    /**
     * Valeurs tirées au hasard à chaque exécution : aucune chaîne de mot de
     * passe n'est écrite dans le dépôt, même factice.
     */
    private static final String SAISIE = UUID.randomUUID().toString();
    private static final String EMPREINTE = UUID.randomUUID().toString();

    private static User compte() {
        return User.builder().userId(7L).userUuid("u-7").email("voyageur@exemple.gn").password(EMPREINTE)
                .enabled(true).accountNonLocked(true).accountNonExpired(true).loginAttempts(0).build();
    }

    @Test
    void laConnexionParMotDePasseRendDesJetons() throws Exception {
        User u = compte();
        when(userService.getUserByEmail("voyageur@exemple.gn")).thenReturn(u);
        when(encoder.matches(SAISIE, EMPREINTE)).thenReturn(true);
        when(tokens.generateTokens(u)).thenReturn(Map.of("access_token", "jeton"));

        var reponse = controleur.login(Map.of("email", "voyageur@exemple.gn", "password", SAISIE));

        assertEquals(200, reponse.getStatusCode().value());
        assertEquals(Map.of("access_token", "jeton"), reponse.getBody());
    }

    @Test
    void laConnexionGoogleRendDesJetons() throws Exception {
        User u = compte();
        when(tokens.decodeGoogleIdToken("id-google"))
                .thenReturn(Map.of("sub", "g-1", "email", "voyageur@exemple.gn"));
        when(userRepository.findByGoogleId("g-1")).thenReturn(Optional.of(u));
        when(tokens.generateTokens(u)).thenReturn(Map.of("access_token", "jeton"));

        var reponse = controleur.googleLogin(Map.of("idToken", "id-google"));

        assertEquals(200, reponse.getStatusCode().value());
        assertEquals(Map.of("access_token", "jeton"), reponse.getBody());
    }

    @Test
    void leControleurNeDependDAucunClientDuServiceUtilisateur() {
        // Si quelqu'un ajoutait un appel HTTP à userservice dans la connexion,
        // ce test le signalerait avant qu'une fermeture de route ne la casse.
        for (Field champ : MobileAuthController.class.getDeclaredFields()) {
            String type = champ.getType().getName();
            assertFalse(type.startsWith("io.multi.clients") || type.contains("RestTemplate")
                            || type.contains("RestClient") || type.contains("WebClient"),
                    "Dépendance inattendue de la connexion : " + champ.getName() + " (" + type + ")");
        }
        assertTrue(Arrays.stream(MobileAuthController.class.getDeclaredFields())
                .anyMatch(c -> c.getType() == UserRepository.class));
    }
}
