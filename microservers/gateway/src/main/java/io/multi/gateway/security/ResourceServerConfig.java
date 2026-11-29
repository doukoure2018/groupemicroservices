package io.multi.gateway.security;


import io.multi.gateway.handler.GatewayAccessDeniedHandler;
import io.multi.gateway.handler.GatewayAuthenticationEntryPoint;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RegexRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

import static com.google.common.net.HttpHeaders.X_REQUESTED_WITH;
import static org.springframework.http.HttpHeaders.*;
import static org.springframework.http.HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS;
import static org.springframework.http.HttpMethod.*;
import static org.springframework.http.HttpMethod.OPTIONS;

@Slf4j
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class ResourceServerConfig {
    /**
     * Forme d'un UUID. Sert à n'ouvrir au public que les fiches désignées par un
     * identifiant, jamais un chemin nommé comme mes-proprietes ou moderation.
     */
    private static final String MOTIF_UUID =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    @Value("${jwks.uri}")
    private String jwtSetUri;

    @Bean
    @Order(1)
    public SecurityFilterChain authorizationProxyChain(HttpSecurity http) throws Exception {
        http.securityMatcher("/authorization/**")
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.disable())
                .authorizeHttpRequests(authorize -> authorize.anyRequest().permitAll());
        return http.build();
    }

    @Bean
    @Order(2)
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .authorizeHttpRequests( authorize -> authorize
                        // #28 : /error en permitAll pour que les forwards internes
                        // (downstream 5xx, ConnectException sur service down, etc.) sortent
                        // avec le vrai statut HTTP et le bon corps d'erreur — pas un 401
                        // trompeur "You are not logged in" qui masque la cause réelle.
                        .requestMatchers("/error").permitAll()
                        // Routes internes de userservice : servies au seul client Feign,
                        // qui appelle userservice directement sur le réseau Docker sans
                        // passer par ici. Depuis l'extérieur, personne ne doit les
                        // atteindre, même connecté : elles rendaient le compte de
                        // n'importe quel utilisateur, et /credential son mot de passe haché.
                        .requestMatchers("/user/getUser/**", "/user/by-role/**", "/user/credential/**", "/user/user/**").denyAll()
                        .requestMatchers("/actuator/health","/actuator/info","/user/register/**", "/user/verify/account/**","/user/verify/password/**", "/user/resetpassword/**", "/user/image/**").permitAll()
                        // FUITE RGPD #24 corrigée : "user/getUser/**" RETIRÉ du permitAll public.
                        // Quiconque sans JWT lisait email/phone/firstName/lastName d'un user par ID
                        // via api.guidipress-io.com/user/getUser/<id>. Désormais 401 sans JWT.
                        // Userservice direct (via Feign Eureka interne) reste permitAll côté
                        // userservice/ResourceServerConfig — Feign continue à marcher sans M2M token.
                        // Défense en profondeur : compose hardening loopback ferme aussi userservice
                        // direct depuis internet (commit 9901dec).
                        // --- Phase 13a : immo public alignment ---
                        // DOIT rester strictement aligné avec immobilierservice ResourceServerConfig.
                        // Toute divergence = 401 sur du public (bug SEO/découverte) OU fuite (public où ça ne devrait pas l'être).
                        .requestMatchers("/immo/health").permitAll()
                        // Retour du prestataire de paiement : machine tierce, sans jeton.
                        // DOIT rester aligné avec billetterieservice ResourceServerConfig.
                        .requestMatchers(HttpMethod.POST, "/billetterie/paiements/notification").permitAll()
                        // Devis d'une réservation : public, comme la recherche.
                        // DOIT rester aligné avec billetterieservice ResourceServerConfig.
                        .requestMatchers(HttpMethod.POST, "/billetterie/commandes/devis").permitAll()
                        // Retrouver sa réservation avec son numéro et son contact, sans compte.
                        // L'accès est bridé par appelant (LimiteurTentatives).
                        .requestMatchers(HttpMethod.GET, "/billetterie/commandes/consultation").permitAll()
                        // Listes et référentiels : aucun identifiant, rien de nominatif.
                        .requestMatchers(HttpMethod.GET,
                                "/immo/agences",
                                "/immo/proprietes/recherche",
                                "/immo/types-bien",
                                "/immo/commodites"
                        ).permitAll()
                        // Fiches qui se lisent sans compte. Expression régulière et non
                        // joker : seul un UUID passe. Les jokers "/immo/agences/*",
                        // "/immo/proprietes/*" et "/immo/profils/*" rendaient publics
                        // mes-agences, mes-proprietes, moderation, admin et me — et
                        // rendront public tout chemin nommé ajouté demain.
                        // Les profils ne sont plus publics : ils portent le téléphone du
                        // vendeur et le lien de ses pièces KYC, et "/immo/profils/user/{id}"
                        // se parcourait par identifiant croissant, sans aucun jeton.
                        // DOIT rester aligné entre la gateway et immobilierservice.
                        .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                                "^/immo/(agences/" + MOTIF_UUID + "(/agents)?"
                                        + "|proprietes/" + MOTIF_UUID + "(/photos)?"
                                        + "|photos/" + MOTIF_UUID + ")$")).permitAll()
                        // --- Recherche billetterie publique (home web, avant login) ---
                        // DOIT rester strictement aligné avec billetterieservice ResourceServerConfig.
                        // Volontairement SANS joker /billetterie/offres/* : il rendrait publics
                        // mes-offres, stats, etc. (endpoints nominatifs → NPE/fuite sans JWT).
                        .requestMatchers(HttpMethod.GET,
                                "/billetterie/villes/active",
                                "/billetterie/villes/desservies",
                                "/billetterie/offres/recherche",
                                // Modes de règlement actifs : le tunnel de réservation se
                                // parcourt sans compte, il doit pouvoir les proposer.
                                "/billetterie/modes-reglement/actifs"
                        ).permitAll()
                        // Fiche d'un voyage trouvé par la recherche publique : se lit sans
                        // compte (mobile sans session). Expression régulière et non joker,
                        // pour que seul un UUID passe — mes-offres, stats… restent protégés.
                        .requestMatchers(RegexRequestMatcher.regexMatcher(HttpMethod.GET,
                                "^/billetterie/offres/" + MOTIF_UUID + "(/sieges)?$")).permitAll()
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .accessDeniedHandler(new GatewayAccessDeniedHandler())
                        .authenticationEntryPoint(new GatewayAuthenticationEntryPoint())
                        .jwt(jwt -> jwt.jwkSetUri(jwtSetUri)
                                .jwtAuthenticationConverter(new JwtConverter())));

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource()
    {
        var corsConfiguration = new CorsConfiguration();
        corsConfiguration.setAllowCredentials(true);
        corsConfiguration.setAllowedOrigins(List.of(
                "http://localhost:3000",
                "http://localhost:4200",
                "http://localhost:4202",
                "https://synergia-guinee.com",
                "https://www.synergia-guinee.com",
                "https://test.synergia-guinee.com",
                "https://api.synergia-guinee.com",
                "https://api-test.synergia-guinee.com"
        ));
        corsConfiguration.setAllowedHeaders(Arrays.asList(ORIGIN, ACCESS_CONTROL_ALLOW_ORIGIN, CONTENT_TYPE, ACCEPT, AUTHORIZATION, X_REQUESTED_WITH, ACCESS_CONTROL_REQUEST_METHOD, ACCESS_CONTROL_REQUEST_HEADERS, ACCESS_CONTROL_ALLOW_CREDENTIALS));
        corsConfiguration.setExposedHeaders(Arrays.asList(ORIGIN, ACCESS_CONTROL_ALLOW_ORIGIN, CONTENT_TYPE, ACCEPT, AUTHORIZATION, X_REQUESTED_WITH, ACCESS_CONTROL_REQUEST_METHOD, ACCESS_CONTROL_REQUEST_HEADERS, ACCESS_CONTROL_ALLOW_CREDENTIALS));
        corsConfiguration.setAllowedMethods(Arrays.asList(GET.name(), POST.name(), PUT.name(), PATCH.name(), DELETE.name(), OPTIONS.name()));
        corsConfiguration.setMaxAge(3600L);
        var source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", corsConfiguration);
        return source;
    }
}
