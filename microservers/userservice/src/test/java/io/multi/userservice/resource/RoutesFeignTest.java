package io.multi.userservice.resource;

import io.multi.userservice.model.User;
import io.multi.userservice.security.ResourceServerConfig;
import io.multi.userservice.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Les routes du client Feign : l'appel sans jeton des autres services passe,
 * le jeton d'un utilisateur ordinaire est refusé.
 */
@WebMvcTest(UserResource.class)
@Import(ResourceServerConfig.class)
@TestPropertySource(properties = "jwks.uri=http://localhost:0/jwks")
class RoutesFeignTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserService userService;

    private static final List<String> ROUTES = List.of("/user/getUser/12", "/user/getUser/uuid/abc", "/user/by-role/CONTROLEUR");

    private static RequestPostProcessor compte(String... autorites) {
        return jwt().authorities(List.of(autorites).stream().map(SimpleGrantedAuthority::new)
                .toArray(SimpleGrantedAuthority[]::new));
    }

    @BeforeEach
    void preparer() {
        User u = User.builder().userId(12L).userUuid("abc").email("a@exemple.gn").build();
        when(userService.getUserId(anyLong())).thenReturn(u);
        when(userService.getUserByUuid(anyString())).thenReturn(u);
        when(userService.getUsersByRole(anyString())).thenReturn(List.of(u));
    }

    @Test
    void lAppelSansJetonDuClientFeignPasseToujours() throws Exception {
        // C'est l'appel de billetterieservice et d'immobilierservice : il ne doit pas casser.
        for (String route : ROUTES) {
            mvc.perform(get(route)).andExpect(status().isOk());
        }
    }

    @Test
    void unCompteUserEstRefuse() throws Exception {
        for (String route : ROUTES) {
            mvc.perform(get(route).with(compte("USER", "user:read", "user:update"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void unTransporteurOuUnBackofficeSontRefuses() throws Exception {
        for (String route : ROUTES) {
            mvc.perform(get(route).with(compte("MANAGER", "user:create"))).andExpect(status().isForbidden());
            mvc.perform(get(route).with(compte("ADMIN_BACKOFFICE"))).andExpect(status().isForbidden());
        }
    }

    @Test
    void unAdministrateurPasse() throws Exception {
        for (String route : ROUTES) {
            mvc.perform(get(route).with(compte("ADMIN"))).andExpect(status().isOk());
        }
    }
}
