package com.fashioncommerce.fashioncommercebackend.user.repository;

import com.fashioncommerce.fashioncommercebackend.user.entity.UserSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.Optional;
import java.util.List;
import java.util.UUID;

public interface UserSessionRepository extends JpaRepository<UserSession, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSession s where s.refreshTokenHash = :hash")
    Optional<UserSession> lockByHash(@Param("hash") String hash);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update UserSession s set s.revokedAt = :now where s.userId = :userId and s.revokedAt is null")
    int revokeAllByUserId(@Param("userId") UUID userId, @Param("now") java.time.Instant now);

    @Query(value = "select * from user_sessions where user_id=:userId " +
            "order by created_at desc,id desc limit :limit offset :offset", nativeQuery = true)
    List<UserSession> findOwned(@Param("userId") UUID userId, @Param("limit") int limit,
                                @Param("offset") int offset);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from UserSession s where s.id = :id and s.userId = :userId")
    Optional<UserSession> lockOwned(@Param("userId") UUID userId, @Param("id") UUID id);

}
