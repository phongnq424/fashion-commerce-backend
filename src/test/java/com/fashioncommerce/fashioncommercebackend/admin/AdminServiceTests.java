package com.fashioncommerce.fashioncommercebackend.admin;

import com.fashioncommerce.fashioncommercebackend.admin.AdminDtos.*;
import com.fashioncommerce.fashioncommercebackend.admin.AdminRepository.*;
import com.fashioncommerce.fashioncommercebackend.commerce.repository.OrderRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminServiceTests {
    private final AdminRepository admin = mock(AdminRepository.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final ModerationActionRepository moderation = mock(ModerationActionRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final AdminService service = new AdminService(admin, orders, audit, moderation, notifications);

    @Test void protectsLastActiveAdministratorFromSuspension() {
        UUID actor = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        when(admin.lockUser(target)).thenReturn(Optional.of(new UserState(target, "ACTIVE", 3)));
        when(admin.hasRole(target, "PLATFORM_ADMIN")).thenReturn(true);
        when(admin.activeAdminsExcept(target)).thenReturn(0);

        assertThatThrownBy(() -> service.suspend(actor, target,
                new UserStatusRequest("Policy violation", 3)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("LAST_ADMIN_PROTECTED"));
        verify(admin, never()).changeUserStatus(any(), any(), any(), any(), any(), anyLong());
    }

    @Test void systemRolesCannotBeEdited() {
        UUID actor = UUID.randomUUID();
        UUID roleId = UUID.randomUUID();
        when(admin.lockRole(roleId)).thenReturn(Optional.of(
                new RoleState(roleId, "PLATFORM_ADMIN", true, true, 0)));

        assertThatThrownBy(() -> service.updateRole(actor, roleId,
                new UpdateRoleRequest("Changed", null, 0)))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SYSTEM_ROLE_IMMUTABLE"));
    }

    @Test void hidingReviewPersistsModerationAuditAndNotifiesBuyer() {
        UUID actor = UUID.randomUUID();
        UUID reviewId = UUID.randomUUID();
        UUID buyerId = UUID.randomUUID();
        UUID shopId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        Instant now = Instant.parse("2026-11-16T04:00:00Z");
        when(admin.lockReview(reviewId)).thenReturn(Optional.of(
                new ReviewState(reviewId, buyerId, shopId, "PUBLISHED")));
        when(admin.updateReviewStatus(reviewId, "PUBLISHED", "HIDDEN")).thenReturn(true);
        ReviewSummary result = new ReviewSummary(reviewId, buyerId, "Buyer", productId, "Product",
                shopId, "Shop", 1, "Title", "Body", List.of("reviews/evidence.jpg"), null,
                "HIDDEN", "Violation", now, now);
        when(admin.review(reviewId)).thenReturn(Optional.of(result));

        assertThat(service.moderateReview(actor, reviewId, true,
                new ReviewDecisionRequest("Violation"))).isEqualTo(result);
        verify(moderation).reviewDecision(actor, reviewId, "HIDE", "Violation", "PUBLISHED", "HIDDEN");
        verify(audit).record(eq(actor), eq(shopId), eq("REVIEW_HIDE"), eq("REVIEW"), eq(reviewId), anyMap());
        verify(notifications).create(eq(buyerId), eq("REVIEW_HIDE"), anyString(), anyString(), anyMap());
    }
}
