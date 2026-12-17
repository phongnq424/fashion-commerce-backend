package com.fashioncommerce.fashioncommercebackend.user.service;

import com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage;
import com.fashioncommerce.fashioncommercebackend.user.entity.User;
import com.fashioncommerce.fashioncommercebackend.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.mock.web.MockMultipartFile;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserAvatarServiceTests {
    final UserRepository users = mock(UserRepository.class);
    final CloudinaryMediaStorage cloud = mock(CloudinaryMediaStorage.class);
    final PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    final UUID id = UUID.randomUUID();
    final Instant now = Instant.now();
    final User user = new User(id, "person@example.com", null, "Person", now);
    final MockMultipartFile file = new MockMultipartFile("file", "avatar.jpg", "image/jpeg", new byte[]{1});
    final UserAvatarService service = new UserAvatarService(users, cloud, manager, Clock.fixed(now, ZoneOffset.UTC));

    void setup() {
        user.changeAvatar("old", now);
        when(users.findById(id)).thenReturn(Optional.of(user));
        when(users.lockById(id)).thenReturn(Optional.of(user));
        when(cloud.uploadUserAvatar(id, file)).thenReturn("new");
        when(cloud.publicUrl("new")).thenReturn("https://images.example/new.jpg");
    }

    @Test void uploadCommitsAccountBeforeRemovingPreviousImage() {
        setup();
        var result = service.upload(id, file, false);
        assertThat(user.getAvatarKey()).isEqualTo("new");
        assertThat(result.avatarUrl()).isEqualTo("https://images.example/new.jpg");
        var order = inOrder(cloud, users, manager);
        order.verify(cloud).uploadUserAvatar(id, file);
        order.verify(users).lockById(id);
        order.verify(users).flush();
        order.verify(manager).commit(any());
        order.verify(cloud).delete("old");
    }

    @Test void failedDatabaseCommitDeletesOnlyTheNewUpload() {
        setup(); doThrow(new IllegalStateException("commit failed")).when(manager).commit(any());
        assertThatThrownBy(() -> service.upload(id, file, false)).isInstanceOf(IllegalStateException.class);
        verify(cloud).delete("new"); verify(cloud, never()).delete("old");
    }

    @Test void legacyMigrationNeverOverwritesAnExistingServerAvatar() {
        setup();
        assertThat(service.upload(id, file, true).avatarKey()).isEqualTo("old");
        assertThat(user.getAvatarKey()).isEqualTo("old");
        verify(cloud).delete("new"); verify(users, never()).flush();
    }

    @Test void deleteClearsServerProfileAndRemovesOldAssetAfterCommit() {
        setup(); assertThat(service.remove(id).avatarKey()).isNull();
        assertThat(user.getAvatarKey()).isNull();
        var order = inOrder(manager, cloud);
        order.verify(manager).commit(any()); order.verify(cloud).delete("old");
    }

    @Test void missingAccountNeverUploadsAndCloudFailureNeverUpdatesProfile() {
        assertThatThrownBy(() -> service.upload(id, file, false)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(cloud);
        setup(); when(cloud.uploadUserAvatar(id, file)).thenThrow(new IllegalStateException("cloud down"));
        assertThatThrownBy(() -> service.upload(id, file, false)).isInstanceOf(IllegalStateException.class);
        verify(users, never()).lockById(any()); assertThat(user.getAvatarKey()).isEqualTo("old");
    }
}
