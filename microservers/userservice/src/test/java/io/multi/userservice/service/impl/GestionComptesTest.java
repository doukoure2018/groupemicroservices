package io.multi.userservice.service.impl;

import io.multi.userservice.model.User;
import io.multi.userservice.repository.UserRepository;
import io.multi.userservice.service.OrangeSmsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Gestes d'un administrateur sur le compte d'un autre, contrôlés dans le service. */
class GestionComptesTest {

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
        when(repository.updateUser(anyString(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(i -> User.builder().userUuid(i.getArgument(0)).email(i.getArgument(3)).build());
    }

    // ---------- Modifier le compte d'un autre ----------

    private void modifier(String acteur, String cible) {
        service.modifierCompteParAdmin(acteur, cible, "Prénom", "Nom", "nouvel@exemple.gn", "620000000", null, null);
    }

    private void modificationRefusee(String acteur, String cible) {
        assertThrows(AccessDeniedException.class, () -> modifier(acteur, cible));
        verify(repository, never()).updateUser(anyString(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unVoyageurNeModifiePasLeCompteDUnAutre() {
        // Le scénario de reprise de compte : changer l'e-mail d'un SUPER_ADMIN.
        modificationRefusee("voyageur", "super");
        modificationRefusee("voyageur", "voyageur-2");
    }

    @Test
    void unManagerOuUnBackofficeNeModifientAucunCompte() {
        modificationRefusee("manager", "voyageur");
        modificationRefusee("backoffice", "voyageur");
    }

    @Test
    void unAdminModifieUnCompteOrdinaire() {
        modifier("admin", "voyageur");

        verify(repository).updateUser("voyageur", "Prénom", "Nom", "nouvel@exemple.gn", "620000000", null, null);
    }

    @Test
    void unAdminNeModifiePasUnComptePrivilegie() {
        modificationRefusee("admin", "admin-2");
        modificationRefusee("admin", "super");
        modificationRefusee("admin", "backoffice");
    }

    @Test
    void unSuperAdminModifieUnComptePrivilegie() {
        modifier("super", "admin");

        verify(repository).updateUser(eq("admin"), any(), any(), any(), any(), any(), any());
    }

    private static <T> T eq(T valeur) {
        return org.mockito.ArgumentMatchers.eq(valeur);
    }
}
