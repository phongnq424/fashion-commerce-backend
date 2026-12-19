package com.fashioncommerce.fashioncommercebackend.commerce.shipping;

import com.fashioncommerce.fashioncommercebackend.commerce.dto.CommerceDtos.ShippingPlan;
import com.fashioncommerce.fashioncommercebackend.common.exception.ApiException;
import org.springframework.http.HttpStatus;

import java.util.Arrays;
import java.util.List;

/** One offline tariff for checkout and carrier bookings. All money is VND, dimensions are centimetres. */
public final class ShippingPricing {
    private ShippingPricing() { }

    public static final int PACKAGING_GRAMS = 100;
    public static final int MAX_WEIGHT_GRAMS = 50_000;
    public static final int MAX_SIDE_CM = 200;

    public record Item(int quantity, int weightGrams, Integer lengthMm, Integer widthMm, Integer heightMm) { }

    /**
     * Consolidate a shop's units into one estimated carton: add weight/volume, keep the longest sides,
     * and widen the footprint for bulk orders rather than stacking hundreds of garments into a tower.
     * 30 x 20 x 3 cm is the explicit fallback for old SKUs without package dimensions.
     * Actual packing is still confirmed by the seller; this is not an exact bin-packing guarantee.
     */
    public static ShippingPlan estimate(String carrierCode, List<Item> items) {
        if (items.isEmpty()) throw new IllegalArgumentException("A parcel needs at least one item");
        long weight = PACKAGING_GRAMS;
        long volume = 0;
        int longest = 1, widest = 1, tallest = 1;
        for (Item item : items) {
            if (item.quantity() < 1 || item.weightGrams() < 1) throw new IllegalArgumentException("Invalid package data");
            int[] sides = {cm(item.lengthMm(), 300), cm(item.widthMm(), 200), cm(item.heightMm(), 30)};
            Arrays.sort(sides);
            longest = Math.max(longest, sides[2]);
            widest = Math.max(widest, sides[1]);
            tallest = Math.max(tallest, sides[0]);
            weight = Math.addExact(weight, Math.multiplyExact((long) item.weightGrams(), item.quantity()));
            volume = Math.addExact(volume, Math.multiplyExact(
                    Math.multiplyExact((long) sides[0], sides[1]) * sides[2], item.quantity()));
        }
        int length = longest, width = widest;
        long height = Math.max(tallest, (volume + (long) length * width - 1) / ((long) length * width));
        // Expand the shorter footprint in whole multiples. A larger quantity of the same items cannot
        // accidentally get a smaller billed carton through floating-point rounding or repacking.
        while (height > Math.max(length, width) && Math.min(length, width) * 2 <= MAX_SIDE_CM) {
            if (length <= width) length *= 2;
            else width *= 2;
            height = Math.max(tallest, (volume + (long) length * width - 1) / ((long) length * width));
        }
        if (weight > MAX_WEIGHT_GRAMS || length > MAX_SIDE_CM || width > MAX_SIDE_CM || height > MAX_SIDE_CM) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "SHIPPING_PARCEL_TOO_LARGE",
                    "A shop parcel exceeds 50 kg or 200 cm per side; split this purchase into smaller orders");
        }
        return new ShippingPlan("MOCK", carrierCode, (int) weight, length, width, (int) height,
                fee((int) weight, length, width, (int) height));
    }

    private static int cm(Integer millimetres, int fallback) {
        int value = millimetres == null ? fallback : millimetres;
        if (value < 1 || value > MAX_SIDE_CM * 10) throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "SHIPPING_PACKAGE_INVALID", "Product package dimensions must be between 1 mm and 200 cm");
        return (value + 9) / 10;
    }

    public static long billableGrams(int weightGram, int lengthCm, int widthCm, int heightCm) {
        long volume = Math.multiplyExact(Math.multiplyExact((long) lengthCm, widthCm), heightCm);
        return Math.max(weightGram, (volume + 4) / 5);
    }

    public static long fee(int weightGram, int lengthCm, int widthCm, int heightCm) {
        long steps = (billableGrams(weightGram, lengthCm, widthCm, heightCm) - 1) / 500;
        return Math.addExact(16_500, Math.multiplyExact(2_500, steps));
    }
}
