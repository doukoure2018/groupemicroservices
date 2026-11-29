package io.multi.userservice.service.impl;

import io.multi.userservice.event.Event;
import io.multi.userservice.model.Credential;
import io.multi.userservice.model.Device;
import io.multi.userservice.model.Role;
import io.multi.userservice.model.User;
import io.multi.userservice.repository.UserRepository;
import io.multi.userservice.service.OrangeSmsService;
import io.multi.userservice.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.common.errors.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

import static io.multi.userservice.constant.Constants.PHOTO_DIRECTORY;
import static io.multi.userservice.enumeration.EventType.RESETPASSWORD;
import static io.multi.userservice.enumeration.EventType.USER_CREATED;
import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;
import static java.util.Objects.nonNull;
import static org.apache.commons.lang.WordUtils.capitalizeFully;

@Service
@RequiredArgsConstructor
@Slf4j
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder encoder;
    private final ApplicationEventPublisher publisher;
    private final OrangeSmsService orangeSmsService;

    @Value("${ui.app.url}")
    private String uiAppUrl;

    @Value("${sms.sender.name}")
    private String senderName;

    @Override
    public User getUserByEmail(String email) {
        return userRepository.getUserByEmail(email);
    }

    @Override
    public User getUserByUuid(String userUuid) {
        return userRepository.getUserByUuid(userUuid);
    }

    @Override
    public User updateUser(String userUuid, String firstName, String lastName, String email, String phone, String bio, String address) {
        return userRepository.updateUser(userUuid,firstName,lastName,email,phone,bio,address);
    }

    @Override
    public void createUser(String firstName, String lastName, String email, String username, String password, String phone) {
        var token = userRepository.createUser(firstName, lastName, email, username, encoder.encode(password), phone);
        System.out.println(token);
        publisher.publishEvent(new Event(USER_CREATED, Map.of("token", token, "name", capitalizeFully(firstName), "email", email)));

    }

    @Override
    public void createAccountUser(String firstName, String lastName, String email, String username, String password, String roleName) {
        log.info("Service: Creating standard user account for role: {}", roleName);

        var token = userRepository.createAccountUser(firstName, lastName, email, username,
                encoder.encode(password), roleName);

        System.out.println(token);
        publisher.publishEvent(new Event(USER_CREATED, Map.of(
                "token", token,
                "name", capitalizeFully(firstName),
                "email", email,
                "roleName", roleName
        )));
    }

    @Override
    public void verifyAccount(String token) {
        var accountToken = userRepository.getAccountToken(token);
        if(!nonNull(accountToken)){
            throw new ApiException("Invalid Link. Please try again.");
        }
        if(accountToken.isExpired()){
            userRepository.deleteAccountToken(token);
            throw new ApiException("Link has expired. Please Create your account again");
        }
        userRepository.updateAccountSettings(accountToken.getUserId());
        userRepository.deleteAccountToken(token);
    }

    @Override
    public User verifyPasswordToken(String token) {
        var passwordToken = userRepository.getPasswordToken(token);
        if(!nonNull(passwordToken)){
            throw new ApiException("Invalid Link. Please try again.");
        }
        if(passwordToken.isExpired()){
            userRepository.deletePasswordToken(token);
            throw new ApiException("Link has expired. Please Reset your password again");
        }
        return userRepository.getUserById(passwordToken.getUserId());
    }

    @Override
    public User enableMfa(String userUuid) {
        return userRepository.enableMfa(userUuid);
    }

    @Override
    public User disableMfa(String userUuid) {
        return userRepository.disableMfa(userUuid);
    }

    @Override
    public User uploadPhoto(String userUuid, MultipartFile file) {
        var user = userRepository.getUserByUuid(userUuid);
        var imageUrl=photoFunction.apply(user.getImageUrl(), file);
        userRepository.updateImageUrl(userUuid,imageUrl);
        user.setImageUrl(imageUrl + "?timestamp=" + System.currentTimeMillis());
        return user;
    }

    @Override
    public User toggleAccountExpired(String userUuid) {
        return userRepository.toggleAccountExpired(userUuid);
    }

    @Override
    public User toggleAccountLocked(String userUuid) {
        return userRepository.toggleAccountLocked(userUuid);
    }

    @Override
    public User toggleAccountEnabled(String userUuid) {
        // Corrigé : délègue au repo (SQL toggle_account_enabled) au lieu de renvoyer null.
        return userRepository.toggleAccountEnabled(userUuid);
    }

    @Override
    public User toggleCredentialsExpired(String userUuid) {
        return userRepository.toggleAccountEnabled(userUuid);
    }

    /** Rôles qu'un admin peut assigner en créant/modifiant un compte backoffice. */
    private static final java.util.Set<String> ROLES_BACKOFFICE_AUTORISES = java.util.Set.of(
            "ADMIN_CONFORMITE", "ADMIN_BACKOFFICE", "CONTROLEUR", "MANAGER", "ADMIN");

    @Override
    @org.springframework.transaction.annotation.Transactional
    public User createBackofficeUser(String acteurUuid, String firstName, String lastName, String email,
                                     String phone, String password, String roleName) {
        if (roleName == null || !ROLES_BACKOFFICE_AUTORISES.contains(roleName)) {
            throw new ApiException("Rôle non autorisé pour un compte backoffice : " + roleName);
        }
        // Sans ce contrôle, un MANAGER (permission user:create) créait un compte ADMIN.
        Administrateur acteur = exigerAdministrateur(acteurUuid, "créer un compte");
        if (ROLES_PRIVILEGIES.contains(roleName) && !acteur.superAdmin()) {
            log.warn("Création refusée : {} n'est pas SUPER_ADMIN et voulait créer un compte {}", acteurUuid, roleName);
            throw new AccessDeniedException("Seul un SUPER_ADMIN peut créer un compte ADMIN ou ADMIN_BACKOFFICE");
        }
        // Crée le compte (username auto-généré), l'active immédiatement (pas d'email
        // de vérification : c'est l'admin qui le crée avec un mot de passe temporaire).
        userRepository.createAccountUser(firstName, lastName, email, null,
                encoder.encode(password), roleName);
        User user = userRepository.getUserByEmail(email);
        userRepository.updateAccountSettings(user.getUserId());
        if (phone != null && !phone.isBlank()) {
            userRepository.updateUser(user.getUserUuid(), firstName, lastName, email, phone, null, null);
        }
        log.info("Compte backoffice créé et activé : {} (rôle {}) par {} ({})",
                email, roleName, acteurUuid, acteur.compte().getEmail());
        return userRepository.getUserByUuid(user.getUserUuid());
    }

    @Override
    public void updatePassword(String userUuid, String currentPassword, String newPassword, String confirmNewPassword) {
        if(!Objects.equals(confirmNewPassword,newPassword)){
            throw new ApiException("Password don't match. Please try again");
        }
        if(!encoder.matches(currentPassword, userRepository.getPassword(userUuid))){
            throw new ApiException("Existing password is incorrect. Please try again");
        }
        userRepository.updatePassword(userUuid,encoder.encode(newPassword));
    }

    @Override
    public User changerRole(String acteurUuid, String cibleUuid, String nouveauRole) {
        if (nouveauRole == null || nouveauRole.isBlank()) {
            throw new ApiException("Le rôle est obligatoire");
        }
        String role = nouveauRole.trim().toUpperCase(java.util.Locale.ROOT);

        // Les rôles de l'acteur sont relus en base et non pris dans le jeton :
        // un administrateur rétrogradé ne doit plus pouvoir agir avec un jeton
        // encore valide.
        User acteur = userRepository.getUserByUuid(acteurUuid);
        Set<String> rolesActeur = roles(acteur);
        boolean superAdmin = rolesActeur.contains("SUPER_ADMIN");
        if (!superAdmin && !rolesActeur.contains("ADMIN")) {
            refuserChangementRole(acteurUuid, cibleUuid, role, "l'acteur n'est ni SUPER_ADMIN ni ADMIN");
            throw new AccessDeniedException("Seul un administrateur peut changer un rôle");
        }
        if (acteurUuid.equals(cibleUuid)) {
            refuserChangementRole(acteurUuid, cibleUuid, role, "changement de son propre rôle");
            throw new AccessDeniedException("Vous ne pouvez pas modifier votre propre rôle");
        }

        User cible = userRepository.getUserByUuid(cibleUuid);
        Set<String> anciens = roles(cible);
        boolean toucheUnPrivilege = ROLES_PRIVILEGIES.contains(role) || anciens.stream().anyMatch(ROLES_PRIVILEGIES::contains);
        if (toucheUnPrivilege && !superAdmin) {
            refuserChangementRole(acteurUuid, cibleUuid, role, "rôle privilégié donné ou retiré sans être SUPER_ADMIN");
            throw new AccessDeniedException("Seul un SUPER_ADMIN peut donner ou retirer les rôles ADMIN, ADMIN_BACKOFFICE et SUPER_ADMIN");
        }
        if (userRepository.getRoles().stream().noneMatch(r -> role.equals(r.getName()))) {
            throw new ApiException("Rôle inconnu : " + role);
        }

        User misAJour = userRepository.updateRole(cibleUuid, role);
        log.info("Changement de rôle : {} ({}) a fait passer {} ({}) de [{}] à [{}]",
                acteurUuid, acteur.getEmail(), cibleUuid, cible.getEmail(), String.join(",", anciens), role);
        return misAJour;
    }

    /** Rôles qui ouvrent la gestion de toute la plateforme : seul un SUPER_ADMIN les donne ou les retire. */
    static final Set<String> ROLES_PRIVILEGIES = Set.of("ADMIN", "ADMIN_BACKOFFICE", "SUPER_ADMIN");

    /** Un compte peut porter plusieurs rôles : la lecture les agrège en « A,B ». */
    private static Set<String> roles(User user) {
        if (user == null || user.getRole() == null || user.getRole().isBlank()) return Set.of();
        return java.util.Arrays.stream(user.getRole().split(","))
                .map(String::trim).filter(r -> !r.isEmpty())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private void refuserChangementRole(String acteurUuid, String cibleUuid, String role, String motif) {
        log.warn("Changement de rôle refusé : {} voulait donner [{}] à {} ({})", acteurUuid, role, cibleUuid, motif);
    }

    // ===== Gestes d'un administrateur sur le compte d'un autre =====

    /** L'administrateur qui agit, relu en base comme pour un changement de rôle. */
    private record Administrateur(User compte, boolean superAdmin) {}

    private Administrateur exigerAdministrateur(String acteurUuid, String action) {
        User acteur = userRepository.getUserByUuid(acteurUuid);
        Set<String> rolesActeur = roles(acteur);
        boolean superAdmin = rolesActeur.contains("SUPER_ADMIN");
        if (!superAdmin && !rolesActeur.contains("ADMIN")) {
            log.warn("{} refusé : {} n'est ni SUPER_ADMIN ni ADMIN", action, acteurUuid);
            throw new AccessDeniedException("Seul un administrateur peut " + action);
        }
        return new Administrateur(acteur, superAdmin);
    }

    /** Un compte privilégié ne se gère que par un SUPER_ADMIN. */
    private void exigerDroitSurCompte(Administrateur acteur, User cible, String action) {
        if (!acteur.superAdmin() && roles(cible).stream().anyMatch(ROLES_PRIVILEGIES::contains)) {
            log.warn("{} refusé : {} n'est pas SUPER_ADMIN et {} porte un rôle privilégié",
                    action, acteur.compte().getUserUuid(), cible.getUserUuid());
            throw new AccessDeniedException("Seul un SUPER_ADMIN peut " + action + " un compte ADMIN, ADMIN_BACKOFFICE ou SUPER_ADMIN");
        }
    }

    @Override
    public User modifierCompteParAdmin(String acteurUuid, String cibleUuid, String firstName, String lastName,
                                       String email, String phone, String bio, String address) {
        Administrateur acteur = exigerAdministrateur(acteurUuid, "modifier un compte");
        User cible = userRepository.getUserByUuid(cibleUuid);
        exigerDroitSurCompte(acteur, cible, "modifier");
        User misAJour = userRepository.updateUser(cibleUuid, firstName, lastName, email, phone, bio, address);
        log.info("Compte modifié par un administrateur : {} ({}) a modifié {} (e-mail {} → {})",
                acteurUuid, acteur.compte().getEmail(), cibleUuid, cible.getEmail(), email);
        return misAJour;
    }

    @Override
    public User basculerActivationParAdmin(String acteurUuid, String cibleUuid) {
        Administrateur acteur = exigerAdministrateur(acteurUuid, "bloquer ou débloquer un compte");
        if (acteurUuid.equals(cibleUuid)) {
            log.warn("Blocage refusé : {} voulait basculer son propre compte", acteurUuid);
            throw new AccessDeniedException("Vous ne pouvez pas bloquer ou débloquer votre propre compte");
        }
        User cible = userRepository.getUserByUuid(cibleUuid);
        exigerDroitSurCompte(acteur, cible, "bloquer ou débloquer");
        User misAJour = userRepository.toggleAccountEnabled(cibleUuid);
        log.info("Activation basculée par un administrateur : {} ({}) a {} {} ({})", acteurUuid, acteur.compte().getEmail(),
                misAJour != null && misAJour.isEnabled() ? "débloqué" : "bloqué", cibleUuid, cible.getEmail());
        return misAJour;
    }

    @Override
    public void resetPassword(String email) {
        var user = userRepository.getUserByEmail(email);
        var passwordToken = userRepository.getPasswordToken(user.getUserId());
        if(!nonNull(passwordToken)){
            var newToken = userRepository.createPasswordToken(user.getUserId());
            publisher.publishEvent(new Event(RESETPASSWORD, Map.of("token", newToken,"email",email, "name", Objects.requireNonNull(capitalizeFully(user.getFirstName())))));
        } else if (passwordToken.isExpired()) {
            userRepository.deletePasswordToken(user.getUserId());
            var newToken = userRepository.createPasswordToken(user.getUserId());
            publisher.publishEvent(new Event(RESETPASSWORD, Map.of("token", newToken,"email",email, "name", capitalizeFully(user.getFirstName()))));
        }else {
            publisher.publishEvent(new Event(RESETPASSWORD, Map.of("token", passwordToken.getToken(),"email",email, "name", capitalizeFully(user.getFirstName()))));
        }
    }

    @Override
    public void doResetPassword(String userUuid, String token, String password, String confirmPassword) {
        if(!Objects.equals(confirmPassword, password)) {
            throw new ApiException("Passwords don't match. Please try again.");
        }
        var user = userRepository.getUserByUuid(userUuid);
        var passwordToken = userRepository.getPasswordToken(token);
        if(!nonNull(passwordToken) || !Objects.equals(user.getUserId(), passwordToken.getUserId())) {
            throw new ApiException("Invalid link. Please try again.");
        }
        // L'expiration n'était vérifiée qu'à l'ouverture du lien : un jeton
        // ouvert à temps restait utilisable indéfiniment pour changer le mot de passe.
        if(passwordToken.isExpired()) {
            userRepository.deletePasswordToken(token);
            throw new ApiException("Link has expired. Please Reset your password again");
        }
        userRepository.updatePassword(userUuid, encoder.encode(password));
        userRepository.deletePasswordToken(user.getUserId());
    }

    @Override
    public List<User> listerComptes(String acteurUuid) {
        Administrateur acteur = exigerAdministrateur(acteurUuid, "lister les comptes");
        List<User> comptes = userRepository.getUsers();
        if (acteur.superAdmin()) return comptes;
        // Un ADMIN ne gère pas les comptes privilégiés : il ne les voit pas non plus.
        return comptes.stream().filter(u -> roles(u).stream().noneMatch(ROLES_PRIVILEGIES::contains)).toList();
    }

    @Override
    public List<User> getUsersByRole(String roleName) {
        return userRepository.getUsersByRole(roleName);
    }

    @Override
    public List<Role> getRoles() {
        return userRepository.getRoles();
    }

    @Override
    public User getAssignee(String ticketUuid) {
        return userRepository.getAssignee(ticketUuid);
    }

    @Override
    public Credential getCredential(String userUuid) {
        return userRepository.getCredential(userUuid);
    }

    @Override
    public List<Device> getDevices(String userUuid) {
        return userRepository.getDevices(userUuid);
    }

    @Override
    public User getUserId(Long userId) {
        return userRepository.getUserById(userId);
    }

    private final Function<String, String> fileExtension = filename -> Optional.of(filename).filter(name -> name.contains("."))
            .map(name -> "." + name.substring(filename.lastIndexOf(".") + 1)).orElse(".png");

    private final BiFunction<String, MultipartFile, String> photoFunction = (String imageUrl, MultipartFile image) -> {
        try {
            var filename = imageUrl.split("/")[imageUrl.split("/").length - 1].split("\\.")[0] + fileExtension.apply(image.getOriginalFilename());
            var existingImage = Paths.get(PHOTO_DIRECTORY + imageUrl.split("/")[imageUrl.split("/").length - 1]);
            var fileStorageLocation = Paths.get(PHOTO_DIRECTORY).toAbsolutePath().normalize();
            if(!Files.exists(fileStorageLocation)) { Files.createDirectories(fileStorageLocation); }
            if(Files.exists(existingImage)) { Files.deleteIfExists(existingImage); }
            Files.copy(image.getInputStream(), fileStorageLocation.resolve(filename), REPLACE_EXISTING);
            return ServletUriComponentsBuilder
                    .fromCurrentContextPath()
                    .path("/user/image/" + filename).toUriString();
        } catch (Exception exception) {
            log.error(exception.getMessage());
            throw new ApiException("Unable to save image");
        }
    };
}
