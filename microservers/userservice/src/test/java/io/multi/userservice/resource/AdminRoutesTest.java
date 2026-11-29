package io.multi.userservice.resource;

import io.multi.userservice.security.ResourceServerConfig;
import io.multi.userservice.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Routes d'administration des comptes, à travers la vraie configuration de
 * sécurité. Le jeton porte le rôle ET ses permissions : un USER présente
 * user:update, un MANAGER user:create. Aucune des deux ne doit plus suffire.
 */
@WebMvcTest(UserResource.class)
@Import(ResourceServerConfig.class)
@TestPropertySource(properties = "jwks.uri=http://localhost:0/jwks")
class AdminRoutesTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserService userService;

    /** Jeton tel que l'émet le serveur d'autorisation : rôle puis permissions. */
    private static RequestPostProcessor compte(String uuid, String... autorites) {
        return jwt().jwt(j -> j.subject(uuid))
                .authorities(List.of(autorites).stream().map(SimpleGrantedAuthority::new)
                        .toArray(SimpleGrantedAuthority[]::new));
    }

    private static final RequestPostProcessor VOYAGEUR = compte("voyageur", "USER", "user:read", "user:update");
    private static final RequestPostProcessor TRANSPORTEUR = compte("manager", "MANAGER", "user:create", "user:read", "user:update");

    private void interdit(MockHttpServletRequestBuilder requete, RequestPostProcessor qui) throws Exception {
        mvc.perform(requete.with(qui).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void modifierUnAutreCompteEstInterditAuxNonAdministrateurs() throws Exception {
        interdit(patch("/user/super/update"), VOYAGEUR);
        interdit(patch("/user/voyageur-2/update"), TRANSPORTEUR);
        verifyNoInteractions(userService);
    }

    @Test
    void creerUnCompteEstInterditAuxNonAdministrateurs() throws Exception {
        String corps = "{\"firstName\":\"A\",\"lastName\":\"B\",\"email\":\"a@exemple.gn\",\"password\":\"motdepasse\",\"roleName\":\"ADMIN\"}";
        for (RequestPostProcessor qui : List.of(VOYAGEUR, TRANSPORTEUR)) {
            mvc.perform(post("/user/admin/create").with(qui).contentType(MediaType.APPLICATION_JSON).content(corps))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(userService);
    }

    @Test
    void laListeDesComptesEstInterditeAuxNonAdministrateurs() throws Exception {
        mvc.perform(get("/user/list").with(VOYAGEUR)).andExpect(status().isForbidden());
        mvc.perform(get("/user/list").with(TRANSPORTEUR)).andExpect(status().isForbidden());
        mvc.perform(get("/user/list").with(compte("backoffice", "ADMIN_BACKOFFICE"))).andExpect(status().isForbidden());
        verifyNoInteractions(userService);
    }

    @Test
    void lesLecturesDuMotDePasseEtParEmailNExistentPlus() throws Exception {
        for (String route : List.of("/user/credential/super", "/user/user/innovatechsolutions119@gmail.com")) {
            mvc.perform(get(route).with(VOYAGEUR))
                    .andExpect(result -> {
                        int code = result.getResponse().getStatus();
                        if (code < 400) throw new AssertionError(route + " répond encore " + code);
                    });
        }
        verifyNoInteractions(userService);
    }

    @Test
    void lesBasculesSurSonPropreCompteNExistentPlus() throws Exception {
        for (String route : List.of("/user/toggleaccountenabled", "/user/toggleaccountlocked", "/user/toggleaccountexpired")) {
            mvc.perform(patch(route).with(VOYAGEUR))
                    .andExpect(result -> {
                        int code = result.getResponse().getStatus();
                        if (code < 400) throw new AssertionError(route + " répond encore " + code);
                    });
        }
        verifyNoInteractions(userService);
    }

    @Test
    void bloquerUnCompteEstInterditAuxNonAdministrateurs() throws Exception {
        interdit(patch("/user/super/toggle-enabled"), VOYAGEUR);
        interdit(patch("/user/voyageur/toggle-enabled"), TRANSPORTEUR);
        verifyNoInteractions(userService);
    }
}
