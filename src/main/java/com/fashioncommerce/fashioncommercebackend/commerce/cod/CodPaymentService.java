package com.fashioncommerce.fashioncommercebackend.commerce.cod;

import com.fashioncommerce.fashioncommercebackend.commerce.cod.CodPaymentDtos.*;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import com.fashioncommerce.fashioncommercebackend.common.response.SliceResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Shop view of COD. Read-only by design: the carrier collects the cash, platform operations record
 * collection evidence and platform finance reconciles it (see {@link CodOperationsService}).
 */
@Service
public class CodPaymentService {
    static final Set<String> STATUSES = Arrays.stream(CodCollectionStatus.values())
            .map(Enum::name).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private final CodPaymentRepository collections;

    public CodPaymentService(CodPaymentRepository collections) {
        this.collections = collections;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.read')")
    public SliceResponse<CodCollectionSummaryResponse> list(UUID shopId, String status, int limit, int offset) {
        validatePage(limit, offset);
        List<CodCollectionSummaryResponse> rows = collections.summaries(shopId, normalizeStatus(status),
                limit + 1, offset);
        boolean hasMore = rows.size() > limit;
        return new SliceResponse<>(hasMore ? rows.subList(0, limit) : rows, limit, offset, hasMore);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("@shopAuthorization.hasPermission(authentication, #shopId, 'shop.cod.read')")
    public CodCollectionResponse collection(UUID shopId, UUID collectionId) {
        return collections.collection(shopId, collectionId).orElseThrow(CodPaymentService::notFound);
    }

    static String normalizeStatus(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(normalized)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "COD_STATUS_INVALID", "Unsupported COD status");
        }
        return normalized;
    }

    static void validatePage(int limit, int offset) {
        if (limit < 1 || limit > 100 || offset < 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "PAGINATION_INVALID",
                    "Limit must be 1-100 and offset must be non-negative");
        }
    }

    static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "COD_COLLECTION_NOT_FOUND", "COD collection not found");
    }
}
