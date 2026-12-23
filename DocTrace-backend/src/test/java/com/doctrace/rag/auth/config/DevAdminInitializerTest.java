package com.doctrace.rag.auth.config;

import com.doctrace.rag.auth.service.PasswordHasher;
import com.doctrace.rag.common.enums.SystemRole;
import com.doctrace.rag.common.enums.UserStatus;
import com.doctrace.rag.user.mapper.UserMapper;
import com.doctrace.rag.user.model.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class DevAdminInitializerTest {
    private final UserMapper users = mock(UserMapper.class);
    private final PasswordHasher hasher = new AuthConfiguration().defaultPasswordHasher();

    private DevAdminInitializer initializer(String password, String file) {
        return new DevAdminInitializer(users, hasher, "ops_1", "ops_1@doctrace.invalid",
                "系统管理员", password, file, "ops_1");
    }

    @Test
    void readsOneTimeFileAndStoresOnlyHash(@TempDir Path dir) throws IOException {
        String password = "test-only$123#";
        Path file = Files.writeString(dir.resolve("password"), password);
        initializer("", file.toString()).run(null);
        var captured = ArgumentCaptor.forClass(User.class);
        verify(users).insert(captured.capture());
        User account = captured.getValue();
        assertThat(account.getUsername()).isEqualTo("ops_1");
        assertThat(account.getUserCode()).isEqualTo("ops_1");
        assertThat(account.getSystemRole()).isEqualTo(SystemRole.ADMIN);
        assertThat(account.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(hasher.matches(password, account.getPasswordHash())).isTrue();
    }

    @Test
    void skipsWhenFileHasBeenRemovedOrNoPasswordIsConfigured(@TempDir Path dir) throws IOException {
        initializer("ignored-test-123", dir.resolve("missing").toString()).run(null);
        initializer("", "").run(null);
        verifyNoInteractions(users);
    }

    @Test
    void skipsIfAnyAdministratorExists() throws IOException {
        when(users.exists(any())).thenReturn(true);
        initializer("test-only-123", "").run(null);
        verify(users).exists(any());
        verifyNoMoreInteractions(users);
    }

    @Test
    void neverPromotesOrReplacesAnExistingIdentity() throws IOException {
        when(users.exists(any())).thenReturn(false, true);
        initializer("test-only-123", "").run(null);
        verify(users, times(2)).exists(any());
        verifyNoMoreInteractions(users);
    }
}
