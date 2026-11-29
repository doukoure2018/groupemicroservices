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

    // ---------- Bloquer ou débloquer un autre compte ----------

    private void blocageRefuse(String acteur, String cible) {
        assertThrows(AccessDeniedException.class, () -> service.basculerActivationParAdmin(acteur, cible));
        verify(repository, never()).toggleAccountEnabled(anyString());
    }

    @Test
    void unVoyageurNeBloquePersonne() {
        blocageRefuse("voyageur", "super");
        blocageRefuse("voyageur", "voyageur-2");
        blocageRefuse("manager", "voyageur");
    }

    @Test
    void personneNeBasculeSonPropreCompte() {
        blocageRefuse("admin", "admin");
        blocageRefuse("super", "super");
    }

    @Test
    void unAdminBloqueUnCompteOrdinaireMaisPasUnComptePrivilegie() {
        when(repository.toggleAccountEnabled("voyageur")).thenReturn(User.builder().userUuid("voyageur").enabled(false).build());

        service.basculerActivationParAdmin("admin", "voyageur");
        verify(repository).toggleAccountEnabled("voyageur");

        assertThrows(AccessDeniedException.class, () -> service.basculerActivationParAdmin("admin", "super"));
        assertThrows(AccessDeniedException.class, () -> service.basculerActivationParAdmin("admin", "backoffice"));
        verify(repository, never()).toggleAccountEnabled("super");
        verify(repository, never()).toggleAccountEnabled("backoffice");
    }

    @Test
    void unSuperAdminBloqueUnAdmin() {
        when(repository.toggleAccountEnabled("admin")).thenReturn(User.builder().userUuid("admin").enabled(false).build());

        service.basculerActivationParAdmin("super", "admin");

        verify(repository).toggleAccountEnabled("admin");
    }

    // ---------- Créer un compte d'administration ----------

    private void creer(String acteur, String role) {
        service.createBackofficeUser(acteur, "Prénom", "Nom", "cree@exemple.gn", null, "motdepasse", role);
    }

    private void creationRefusee(String acteur, String role) {
        assertThrows(AccessDeniedException.class, () -> creer(acteur, role));
        verify(repository, never()).createAccountUser(any(), any(), any(), any(), any(), any());
    }

    @Test
    void unManagerNeCreePlusDeCompteAdmin() {
        creationRefusee("manager", "ADMIN");
        creationRefusee("manager", "CONTROLEUR");
        creationRefusee("voyageur", "MANAGER");
    }

    @Test
    void unAdminCreeUnControleurMaisPasUnAdmin() {
        when(repository.getUserByEmail("cree@exemple.gn")).thenReturn(User.builder().userId(99L).userUuid("cree").build());
        compte("cree", "CONTROLEUR");

        creer("admin", "CONTROLEUR");
        verify(repository).createAccountUser("Prénom", "Nom", "cree@exemple.gn", null, null, "CONTROLEUR");

        assertThrows(AccessDeniedException.class, () -> creer("admin", "ADMIN"));
        assertThrows(AccessDeniedException.class, () -> creer("admin", "ADMIN_BACKOFFICE"));
        verify(repository, never()).createAccountUser(any(), any(), any(), any(), any(), eq("ADMIN"));
    }

    @Test
    void unSuperAdminCreeUnAdmin() {
        when(repository.getUserByEmail("cree@exemple.gn")).thenReturn(User.builder().userId(99L).userUuid("cree").build());
        compte("cree", "ADMIN");

        creer("super", "ADMIN");

        verify(repository).createAccountUser(any(), any(), any(), any(), any(), eq("ADMIN"));
    }

    // ---------- Lister les comptes ----------

    @Test
    void laListeDesComptesSelonLAuteur() {
        when(repository.getUsers()).thenReturn(java.util.List.of(
                User.builder().userUuid("super").role("SUPER_ADMIN").build(),
                User.builder().userUuid("backoffice").role("ADMIN_BACKOFFICE").build(),
                User.builder().userUuid("multi").role("ADMIN_BACKOFFICE,MANAGER").build(),
                User.builder().userUuid("manager").role("MANAGER").build(),
                User.builder().userUuid("voyageur").role("USER").build()));

        assertEquals(5, service.listerComptes("super").size());
        assertEquals(java.util.List.of("manager", "voyageur"),
                service.listerComptes("admin").stream().map(User::getUserUuid).toList());
        assertThrows(AccessDeniedException.class, () -> service.listerComptes("backoffice"));
        assertThrows(AccessDeniedException.class, () -> service.listerComptes("manager"));
        assertThrows(AccessDeniedException.class, () -> service.listerComptes("voyageur"));
    }

    private static <T> T eq(T valeur) {
        return org.mockito.ArgumentMatchers.eq(valeur);
    }
}
