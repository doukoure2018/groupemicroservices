package io.multi.userservice.resource;

import io.multi.userservice.model.User;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** La route du changement de rôle, à travers la vraie configuration de sécurité. */
@WebMvcTest(UserResource.class)
@Import(ResourceServerConfig.class)
@TestPropertySource(properties = "jwks.uri=http://localhost:0/jwks")
class RoleRouteTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private UserService userService;

    private static RequestPostProcessor compte(String uuid, String role) {
        return jwt().jwt(j -> j.subject(uuid)).authorities(new SimpleGrantedAuthority(role));
    }

    private static final String CORPS = "{\"role\":\"SUPER_ADMIN\"}";

    @Test
    void unCompteUserEstRefuseAvantLeService() throws Exception {
        mvc.perform(patch("/user/voyageur/role").with(compte("voyageur", "USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(CORPS))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/user/autre/role").with(compte("manager", "MANAGER"))
                        .contentType(MediaType.APPLICATION_JSON).content(CORPS))
                .andExpect(status().isForbidden());

        verify(userService, never()).changerRole(anyString(), anyString(), anyString());
    }

    @Test
    void lAncienneRouteDAutoPromotionNExistePlus() throws Exception {
        mvc.perform(patch("/user/updateRole").with(compte("voyageur", "USER"))
                        .contentType(MediaType.APPLICATION_JSON).content(CORPS))
                .andExpect(result -> {
                    int code = result.getResponse().getStatus();
                    if (code < 400) throw new AssertionError("/user/updateRole répond encore " + code);
                });

        verify(userService, never()).changerRole(anyString(), anyString(), anyString());
    }

    @Test
    void unAdminPasseLaRouteEtLeServiceRecoitLActeurDuJeton() throws Exception {
        when(userService.changerRole("admin", "voyageur", "MANAGER")).thenReturn(User.builder().role("MANAGER").build());

        mvc.perform(patch("/user/voyageur/role").with(compte("admin", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"MANAGER\"}"))
                .andExpect(status().isOk());

        verify(userService).changerRole("admin", "voyageur", "MANAGER");
    }

    @Test
    void unRefusDuServiceSortEn403() throws Exception {
        when(userService.changerRole("admin", "admin", "SUPER_ADMIN"))
                .thenThrow(new org.springframework.security.access.AccessDeniedException("Vous ne pouvez pas modifier votre propre rôle"));

        mvc.perform(patch("/user/admin/role").with(compte("admin", "ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(CORPS))
                .andExpect(status().isForbidden());
    }
}
