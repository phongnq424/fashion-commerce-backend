package com.fashioncommerce.fashioncommercebackend.shop.service;

import com.fashioncommerce.fashioncommercebackend.common.audit.AuditLogRepository;
import com.fashioncommerce.fashioncommercebackend.common.audit.ModerationActionRepository;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.notification.NotificationRepository;
import com.fashioncommerce.fashioncommercebackend.seller.dto.SellerDtos.ApplicationResponse;
import com.fashioncommerce.fashioncommercebackend.seller.repository.SellerRepository;
import com.fashioncommerce.fashioncommercebackend.shop.dto.ShopDtos.*;
import com.fashioncommerce.fashioncommercebackend.shop.repository.ShopRepository;
import com.fashioncommerce.fashioncommercebackend.shop.repository.ShopRepository.MemberRow;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.*;
import java.util.*;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ShopServiceTests {
    private final ShopRepository shops = mock(ShopRepository.class);
    private final SellerRepository sellers = mock(SellerRepository.class);
    private final AuditLogRepository audit = mock(AuditLogRepository.class);
    private final ModerationActionRepository moderation = mock(ModerationActionRepository.class);
    private final NotificationRepository notifications = mock(NotificationRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private ShopService service;

    @BeforeEach void setUp() {
        reset(shops, sellers, audit, moderation, notifications);
        service = new ShopService(shops, sellers, audit, moderation, notifications, clock);
    }

    @Test void transferRequiresRecipientConsent() {
        UUID shopId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID targetMemberId = UUID.randomUUID();
        ShopResponse shop = shop(shopId, ownerId);
        MemberRow target = new MemberRow(targetMemberId, shopId, targetId, ownerId, "ACTIVE", Instant.now(clock), Instant.now(clock));
        OwnershipTransferResponse transfer = new OwnershipTransferResponse(UUID.randomUUID(), shopId, shop.name(),
                ownerId, targetId, true, "PENDING", Instant.now(clock).plus(Duration.ofDays(7)), null, Instant.now(clock));
        when(shops.findForUpdate(shopId)).thenReturn(Optional.of(shop));
        when(shops.memberForUpdate(shopId, targetId)).thenReturn(Optional.of(target));
        when(sellers.isApprovedApplicant(targetId)).thenReturn(true);
        when(shops.ownsShop(targetId)).thenReturn(false);
        when(shops.createOwnershipTransfer(shopId, ownerId, targetId, true)).thenReturn(transfer);

        OwnershipTransferResponse result = service.requestOwnershipTransfer(ownerId, shopId,
                new TransferOwnershipRequest(targetId, true));

        assertThat(result.status()).isEqualTo("PENDING");
        verify(shops, never()).transferOwner(any(), any(), any());
    }

    @Test void moderationQueueFiltersDraftShops() {
        when(shops.findAll("DRAFT", 21, 0)).thenReturn(List.of());

        assertThat(service.moderationQueue("draft", 20, 0).items()).isEmpty();
        verify(shops).findAll("DRAFT", 21, 0);
    }

    @Test void moderationQueueRejectsUnknownStatus() {
        assertThatThrownBy(() -> service.moderationQueue("PENDING", 20, 0))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_STATUS_INVALID"));
        verify(shops, never()).findAll(any(), anyInt(), anyInt());
    }

    @Test void invitationRejectsLegacyShopRoles() {
        UUID shopId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        when(shops.findForUpdate(shopId)).thenReturn(Optional.of(shop(shopId, actorId)));
        when(shops.activeUserByEmail("staff@example.com"))
                .thenReturn(Optional.of(new ShopRepository.UserRow(UUID.randomUUID(), "staff@example.com", "Staff")));

        assertThatThrownBy(() -> service.invite(actorId, shopId,
                new InviteMemberRequest("staff@example.com", List.of("SHOP_MANAGER"))))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_ROLE_INVALID"));
        verify(shops, never()).createInvitation(any(), any(), any());
    }

    @Test void ownershipTransferKeepsPreviousOwnerAsStaff() {
        UUID shopId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID targetId = UUID.randomUUID();
        UUID transferId = UUID.randomUUID();
        UUID ownerRole = UUID.randomUUID();
        UUID staffRole = UUID.randomUUID();
        MemberRow previous = new MemberRow(UUID.randomUUID(), shopId, ownerId, null, "ACTIVE", Instant.now(clock), Instant.now(clock));
        MemberRow target = new MemberRow(UUID.randomUUID(), shopId, targetId, ownerId, "ACTIVE", Instant.now(clock), Instant.now(clock));
        OwnershipTransferResponse transfer = new OwnershipTransferResponse(transferId, shopId, "My Shop",
                ownerId, targetId, true, "PENDING", Instant.now(clock).plus(Duration.ofDays(7)), null, Instant.now(clock));
        ApplicationResponse application = approvedApplication(targetId);
        when(shops.ownershipTransfer(transferId)).thenReturn(Optional.of(transfer));
        when(shops.ownershipTransferForUpdate(transferId)).thenReturn(Optional.of(transfer));
        when(shops.findForUpdate(shopId)).thenReturn(Optional.of(shop(shopId, ownerId)));
        when(shops.memberForUpdate(shopId, targetId)).thenReturn(Optional.of(target));
        when(shops.memberForUpdate(shopId, ownerId)).thenReturn(Optional.of(previous));
        when(sellers.approvedApplicationForUserForUpdate(targetId)).thenReturn(Optional.of(application));
        when(shops.shopRoles()).thenReturn(Map.of("SHOP_OWNER", ownerRole, "SHOP_STAFF", staffRole));
        when(shops.decideOwnershipTransfer(transferId, "ACCEPTED")).thenReturn(true);
        when(shops.find(shopId)).thenReturn(Optional.of(shop(shopId, targetId)));

        service.acceptOwnershipTransfer(targetId, transferId);

        verify(shops).removeRole(target.id(), staffRole);
        verify(shops).addRole(target.id(), ownerRole, targetId);
        verify(shops).addRole(previous.id(), staffRole, targetId);
    }

    @Test void ownerCannotLeaveWithoutTransferringOwnership() {
        UUID shopId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        ShopResponse shop = shop(shopId, ownerId);
        when(shops.findForUpdate(shopId)).thenReturn(Optional.of(shop));
        when(shops.memberForUpdate(shopId, ownerId)).thenReturn(Optional.of(
                new MemberRow(UUID.randomUUID(), shopId, ownerId, ownerId, "ACTIVE", Instant.now(clock), Instant.now(clock))));

        assertThatThrownBy(() -> service.leaveShop(ownerId, shopId))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_OWNER_CANNOT_LEAVE"));
    }

    @Test void publicStorefrontCanBeResolvedBySlugWithoutExposingPrivateShopData() {
        UUID shopId = UUID.randomUUID();
        Instant joinedAt = Instant.now(clock);
        PublicShopResponse response = new PublicShopResponse(shopId, "My Shop", "my-shop", "Description",
                null, null, null, null, joinedAt, 12, 3, 42, 8, 4.5);
        when(shops.findPublic("my-shop")).thenReturn(Optional.of(response));

        assertThat(service.publicShop("  MY-SHOP ")).isSameAs(response);
        verify(shops).findPublic("my-shop");
    }

    @Test void unknownPublicStorefrontUsesStableNotFoundCode() {
        when(shops.findPublic("missing-shop")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.publicShop("missing-shop"))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.getCode()).isEqualTo("SHOP_NOT_FOUND"));
    }

    private ShopResponse shop(UUID shopId, UUID ownerId) {
        Instant now = Instant.now(clock);
        return new ShopResponse(shopId, ownerId, UUID.randomUUID(), "My Shop", "my-shop", null,
                null, null, null, null,
                "shop@example.com", "+84901234567", Map.of("province", "HCM"), "ACTIVE", now, null, now, now);
    }

    @SuppressWarnings("unused")
    private ApplicationResponse approvedApplication(UUID userId) {
        Instant now = Instant.now(clock);
        return new ApplicationResponse(UUID.randomUUID(), userId, "My Shop", "shop@example.com", "+84901234567",
                "Seller", "1234", null, "APPROVED", UUID.randomUUID(), now, null, now, now);
    }
}

