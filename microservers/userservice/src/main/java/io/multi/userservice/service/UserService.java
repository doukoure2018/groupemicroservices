package io.multi.userservice.service;

import io.multi.userservice.model.Credential;
import io.multi.userservice.model.Device;
import io.multi.userservice.model.Role;
import io.multi.userservice.model.User;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

public interface UserService {
    User getUserByEmail(String email);
    User getUserByUuid(String userUuid);
    User updateUser(String userUuid, String firstName, String lastName, String email, String phone, String bio, String address);
    void createUser(String firstName, String lastName, String email, String username, String password, String phone);
    void createAccountUser(String firstName, String lastName, String email, String username, String password, String roleName);
    /**
     * Création admin d'un compte backoffice : rôle whitelisté, actif immédiatement.
     * SUPER_ADMIN ou ADMIN ; un compte ADMIN ou ADMIN_BACKOFFICE seulement par un SUPER_ADMIN.
     */
    User createBackofficeUser(String acteurUuid, String firstName, String lastName, String email, String phone, String password, String roleName);

    void verifyAccount(String token);
    User verifyPasswordToken(String token);
    User enableMfa(String userUuid);
    User disableMfa(String userUuid);
    User uploadPhoto(String userUuid, MultipartFile file);
    User toggleAccountExpired(String userUuid);
    User toggleAccountLocked(String userUuid);
    User toggleAccountEnabled(String userUuid);
    User toggleCredentialsExpired(String userUuid);
    void updatePassword(String userUuid, String currentPassword, String newPassword, String confirmNewPassword);
    /**
     * Change le rôle d'un compte au nom d'un administrateur. Seule porte vers
     * update_user_role : les règles d'accès sont ici, pas seulement sur la route.
     *
     * @param acteurUuid compte connecté qui demande le changement (sujet du jeton)
     */
    User changerRole(String acteurUuid, String cibleUuid, String nouveauRole);

    /**
     * Un administrateur modifie le compte d'un autre (nom, e-mail, téléphone).
     * SUPER_ADMIN ou ADMIN, et un compte privilégié seulement par un SUPER_ADMIN.
     */
    User modifierCompteParAdmin(String acteurUuid, String cibleUuid, String firstName, String lastName,
                                String email, String phone, String bio, String address);

    /** Un administrateur bloque ou débloque le compte d'un autre, jamais le sien. */
    User basculerActivationParAdmin(String acteurUuid, String cibleUuid);
    void resetPassword(String email);
    void doResetPassword(String userUuid, String token, String password, String confirmPassword);
    /**
     * Liste des comptes pour la page Utilisateurs : tout pour un SUPER_ADMIN,
     * sans les comptes privilégiés pour un ADMIN, refusée aux autres.
     */
    List<User> listerComptes(String acteurUuid);
    List<User> getUsersByRole(String roleName);

    List<Role> getRoles();
    User getAssignee(String ticketUuid);
    Credential getCredential(String userUuid);
    List<Device> getDevices(String userUuid);

    User getUserId(Long userId);

}
