package io.multi.userservice.service.impl;

import io.multi.userservice.model.PasswordToken;
import io.multi.userservice.model.User;
import io.multi.userservice.repository.UserRepository;
import io.multi.userservice.service.OrangeSmsService;
import org.apache.kafka.common.errors.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Le changement de mot de passe par lien refait toutes les vérifications du lien. */
class ReinitialisationMotDePasseTest {

    private final UserRepository repository = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = mock(BCryptPasswordEncoder.class);
    private final UserServiceImpl service = new UserServiceImpl(repository, encoder,
            mock(ApplicationEventPublisher.class), mock(OrangeSmsService.class));

    @BeforeEach
    void preparer() {
        when(repository.getUserByUuid("u-1")).thenReturn(User.builder().userId(1L).userUuid("u-1").build());
        when(encoder.encode("nouveau")).thenReturn("haché");
    }

    private void jeton(long userId, boolean expire) {
        PasswordToken t = new PasswordToken();
        t.setUserId(userId);
        t.setToken("jeton");
        t.setExpired(expire);
        when(repository.getPasswordToken("jeton")).thenReturn(t);
    }

    @Test
    void unJetonExpireNeChangePlusLeMotDePasse() {
        jeton(1L, true);

        ApiException refus = assertThrows(ApiException.class,
                () -> service.doResetPassword("u-1", "jeton", "nouveau", "nouveau"));

        assertTrue(refus.getMessage().contains("expired"));
        verify(repository, never()).updatePassword(anyString(), anyString());
        verify(repository).deletePasswordToken("jeton");
    }

    @Test
    void unJetonValideChangeLeMotDePasse() {
        jeton(1L, false);

        service.doResetPassword("u-1", "jeton", "nouveau", "nouveau");

        verify(repository).updatePassword("u-1", "haché");
    }

    @Test
    void leJetonDUnAutreCompteEstRefuse() {
        jeton(2L, false);

        assertThrows(ApiException.class, () -> service.doResetPassword("u-1", "jeton", "nouveau", "nouveau"));
        verify(repository, never()).updatePassword(anyString(), anyString());
    }

    @Test
    void unJetonInconnuEstRefuse() {
        when(repository.getPasswordToken("jeton")).thenReturn(null);

        assertThrows(ApiException.class, () -> service.doResetPassword("u-1", "jeton", "nouveau", "nouveau"));
        verify(repository, never()).updatePassword(anyString(), anyString());
    }
}
