package com.fashioncommerce.fashioncommercebackend.finance.bank;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Ngân hàng nhận chuyển khoản trong nước, mã theo tên viết tắt của VietQR/Napas. */
public final class VietnamBanks {
    private VietnamBanks() { }

    public record Bank(String code, String name) { }

    private static final Map<String, String> BANKS = new LinkedHashMap<>();

    static {
        add("VCB", "Vietcombank");
        add("BIDV", "BIDV");
        add("ICB", "VietinBank");
        add("VBA", "Agribank");
        add("MB", "MB Bank");
        add("TCB", "Techcombank");
        add("ACB", "ACB");
        add("VPB", "VPBank");
        add("TPB", "TPBank");
        add("STB", "Sacombank");
        add("HDB", "HDBank");
        add("VIB", "VIB");
        add("SHB", "SHB");
        add("EIB", "Eximbank");
        add("MSB", "MSB");
        add("OCB", "OCB");
        add("SCB", "SCB");
        add("SEAB", "SeABank");
        add("LPB", "LPBank");
        add("NAB", "Nam A Bank");
        add("BAB", "Bac A Bank");
        add("PGB", "PGBank");
        add("VCCB", "BVBank");
        add("KLB", "KienlongBank");
        add("ABB", "ABBANK");
        add("VAB", "VietABank");
        add("NCB", "NCB");
        add("BVB", "BaoVietBank");
        add("VIETBANK", "Vietbank");
        add("SGICB", "Saigonbank");
        add("PVCB", "PVcomBank");
        add("GPB", "GPBank");
        add("CBB", "CBBank");
        add("VRB", "VRB");
        add("SHBVN", "Shinhan Bank");
        add("WVN", "Woori Bank");
        add("HLBVN", "Hong Leong Bank");
        add("PBVN", "Public Bank");
        add("UOB", "UOB");
        add("CIMB", "CIMB");
        add("HSBC", "HSBC");
        add("SCVN", "Standard Chartered");
        add("CAKE", "CAKE by VPBank");
        add("UBANK", "Ubank by VPBank");
        add("TIMO", "Timo by BVBank");
    }

    private static void add(String code, String name) { BANKS.put(code, name); }

    public static boolean supports(String code) { return code != null && BANKS.containsKey(code); }

    public static String name(String code) { return code == null ? null : BANKS.get(code); }

    public static List<Bank> all() {
        return BANKS.entrySet().stream().map(entry -> new Bank(entry.getKey(), entry.getValue())).toList();
    }
}
