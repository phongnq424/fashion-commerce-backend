package com.fashioncommerce.fashioncommercebackend.user.service;

import com.fashioncommerce.fashioncommercebackend.common.asset.CloudinaryMediaStorage;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.user.dto.AccountDtos.AvatarResponse;
import com.fashioncommerce.fashioncommercebackend.user.entity.User;
import com.fashioncommerce.fashioncommercebackend.user.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;

@Service
public class UserAvatarService {
    private static final Logger log = LoggerFactory.getLogger(UserAvatarService.class);
    private final UserRepository users;
    private final CloudinaryMediaStorage storage;
    private final TransactionTemplate transactions;
    private final Clock clock;

    public UserAvatarService(UserRepository users, CloudinaryMediaStorage storage,
                             PlatformTransactionManager manager, Clock clock) {
        this.users = users; this.storage = storage; this.transactions = new TransactionTemplate(manager); this.clock = clock;
    }

    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.update_own', #userId)")
    public AvatarResponse upload(UUID userId, MultipartFile file, boolean onlyIfEmpty) {
        users.findById(userId).filter(User::isActive).orElseThrow(UserAvatarService::unauthorized);
        // Do not hold a database transaction/row lock while Cloudinary receives the image.
        String uploaded = storage.uploadUserAvatar(userId, file);
        Change change;
        try {
            change = Objects.requireNonNull(transactions.execute(status -> {
                User user = users.lockById(userId).filter(User::isActive).orElseThrow(UserAvatarService::unauthorized);
                String previous = user.getAvatarKey();
                if (onlyIfEmpty && previous != null) return new Change(uploaded, previous);
                user.changeAvatar(uploaded, clock.instant());
                users.flush();
                return new Change(previous, uploaded);
            }));
        } catch (RuntimeException ex) {
            cleanup(uploaded);
            throw ex;
        }
        // The database commit succeeded before replacing/deleting any previous asset.
        cleanup(change.obsolete());
        return new AvatarResponse(change.current(), storage.publicUrl(change.current()));
    }

    @PreAuthorize("@platformAuthorization.hasOwnPermission(authentication, 'account.update_own', #userId)")
    public AvatarResponse remove(UUID userId) {
        String previous = transactions.execute(status -> {
            User user = users.lockById(userId).filter(User::isActive).orElseThrow(UserAvatarService::unauthorized);
            String old = user.getAvatarKey();
            user.changeAvatar(null, clock.instant()); users.flush(); return old;
        });
        cleanup(previous);
        return new AvatarResponse(null, null);
    }

    private void cleanup(String key) {
        if (key == null) return;
        try { storage.delete(key); }
        catch (RuntimeException ex) { log.warn("Avatar asset cleanup failed; account state is preserved"); }
    }
    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_UNAUTHORIZED", "Authentication required");
    }
    private record Change(String obsolete, String current) { }
}
