package io.multi.userservice.service.impl;

import io.multi.userservice.model.Role;
import io.multi.userservice.model.User;
import io.multi.userservice.repository.UserRepository;
import io.multi.userservice.service.OrangeSmsService;
import org.apache.kafka.common.errors.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Règles du changement de rôle, vérifiées dans le service et non seulement sur la route. */
class ChangementRoleTest {

    private final UserRepository repository = mock(UserRepository.class);
    private final UserServiceImpl service = new UserServiceImpl(repository, mock(BCryptPasswordEncoder.class),
            mock(ApplicationEventPublisher.class), mock(OrangeSmsService.class));

    private void compte(String uuid, String role) {
        when(repository.getUserByUuid(uuid)).thenReturn(User.builder().userUuid(uuid).email(uuid + "@exemple.gn").role(role).build());
    }

    @BeforeEach
    void preparer() {
        compte("super", "SUPER_ADMIN");
        compte("admin", "ADMIN");
        compte("admin-2", "ADMIN");
        compte("backoffice", "ADMIN_BACKOFFICE");
        compte("manager", "MANAGER");
        compte("voyageur", "USER");
        compte("voyageur-2", "USER");
        compte("multi", "ADMIN_BACKOFFICE,MANAGER");
        when(repository.getRoles()).thenReturn(List.of("USER", "MANAGER", "CONTROLEUR", "ADMIN",
                "ADMIN_BACKOFFICE", "SUPER_ADMIN").stream().map(n -> Role.builder().name(n).build()).toList());
        when(repository.updateRole(anyString(), anyString())).thenAnswer(i ->
                User.builder().userUuid(i.getArgument(0)).role(i.getArgument(1)).build());
    }

    private void refuse(String acteur, String cible, String role) {
        assertThrows(AccessDeniedException.class, () -> service.changerRole(acteur, cible, role));
        verify(repository, never()).updateRole(anyString(), anyString());
    }

    @Test
    void unCompteUserNePeutPasSeDonnerUnRole() {
        refuse("voyageur", "voyageur", "SUPER_ADMIN");
    }

    @Test
    void unCompteUserNePeutPasDonnerUnRoleAUnAutre() {
        refuse("voyageur", "voyageur-2", "MANAGER");
    }

    @Test
    void unManagerOuUnBackofficeNeChangentAucunRole() {
        refuse("manager", "voyageur", "CONTROLEUR");
        refuse("backoffice", "voyageur", "CONTROLEUR");
    }

    @Test
    void personneNeModifieSonPropreRole() {
        refuse("admin", "admin", "MANAGER");
        refuse("super", "super", "ADMIN");
    }

    @Test
    void unAdminDonneUnRoleOrdinaire() {
        User resultat = service.changerRole("admin", "voyageur", "MANAGER");

        assertEquals("MANAGER", resultat.getRole());
        verify(repository).updateRole("voyageur", "MANAGER");
    }

    @Test
    void unAdminNeDonnePasUnRolePrivilegie() {
        refuse("admin", "voyageur", "ADMIN");
        refuse("admin", "voyageur", "ADMIN_BACKOFFICE");
        refuse("admin", "voyageur", "SUPER_ADMIN");
    }

    @Test
    void unAdminNeRetirePasUnRolePrivilegie() {
        refuse("admin", "admin-2", "USER");
        refuse("admin", "backoffice", "MANAGER");
        refuse("admin", "super", "USER");
        // Un seul des rôles cumulés suffit à protéger le compte.
        refuse("admin", "multi", "USER");
    }

    @Test
    void unSuperAdminDonneEtRetireLesRolesPrivilegies() {
        service.changerRole("super", "voyageur", "ADMIN");
        service.changerRole("super", "backoffice", "USER");

        verify(repository).updateRole("voyageur", "ADMIN");
        verify(repository).updateRole("backoffice", "USER");
    }

    @Test
    void unRoleInconnuEstRefuse() {
        assertThrows(ApiException.class, () -> service.changerRole("super", "voyageur", "ROI"));
        verify(repository, never()).updateRole(anyString(), anyString());
    }

    @Test
    void leRoleEstNormalise() {
        service.changerRole("admin", "voyageur", " manager ");

        verify(repository).updateRole("voyageur", "MANAGER");
    }
}
