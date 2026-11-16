package com.fashioncommerce.fashioncommercebackend.user.repository;

import com.fashioncommerce.fashioncommercebackend.user.entity.UserCredential;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;

public interface UserCredentialRepository extends JpaRepository<UserCredential, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from UserCredential c where c.userId = :userId")
    Optional<UserCredential> lockByUserId(@Param("userId") UUID userId);
}
