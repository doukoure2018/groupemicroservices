package io.multi.gateway.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Les routes internes de userservice ne passent plus la passerelle, quel que
 * soit le jeton. Un contrôleur factice tient lieu des services en aval : seule
 * la décision de la passerelle est testée ici.
 */
@WebMvcTest(controllers = RoutesInternesUserserviceTest.Aval.class)
@Import({ResourceServerConfig.class, RoutesInternesUserserviceTest.Aval.class})
@TestPropertySource(properties = "jwks.uri=http://localhost:0/jwks")
class RoutesInternesUserserviceTest {

    @RestController
    static class Aval {
        @GetMapping({"/user/getUser/{id}", "/user/getUser/uuid/{uuid}", "/user/by-role/{role}",
                "/user/credential/{uuid}", "/user/user/{email}", "/user/profile"})
        String repondre() {
            return "ok";
        }
    }

    @Autowired
    private MockMvc mvc;

    private static RequestPostProcessor compte(String role) {
        return jwt().authorities(new SimpleGrantedAuthority(role));
    }

    private static final List<String> ROUTES_INTERNES = List.of(
            "/user/getUser/12", "/user/getUser/uuid/abc", "/user/by-role/ADMIN",
            "/user/credential/abc", "/user/user/a@exemple.gn");

    @Test
    void unCompteUserNAtteintAucuneRouteInterne() throws Exception {
        for (String route : ROUTES_INTERNES) {
            mvc.perform(get(route).with(compte("USER"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void memeUnAdministrateurNePassePasParLaPasserelle() throws Exception {
        for (String route : ROUTES_INTERNES) {
            mvc.perform(get(route).with(compte("SUPER_ADMIN"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void lesAutresRoutesDuServiceUtilisateurRestentOuvertesAuxComptesConnectes() throws Exception {
        mvc.perform(get("/user/profile").with(compte("USER"))).andExpect(status().isOk());
    }
}
