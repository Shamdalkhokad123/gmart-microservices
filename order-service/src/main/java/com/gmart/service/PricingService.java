package com.gmart.service;

import com.gmart.dto.BillDetails;
import com.gmart.entity.CartItem;
import com.gmart.entity.CouponEntity;
import com.gmart.entity.OrderStatus;
import com.gmart.entity.PricingSettings;
import com.gmart.repository.CouponRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.PricingSettingsRepository;
import com.gmart.web.BusinessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Single source of truth for cart pricing: fees, free-delivery threshold and coupons.
 * Reads live DB rows when repositories are wired (Spring Boot), with hardcoded defaults
 * fallback for unit tests that construct PricingService with 1 argument.
 */
@Service
public class PricingService {

    public static final BigDecimal FREE_DELIVERY_THRESHOLD = rupees(199);
    public static final BigDecimal DELIVERY_FEE = rupees(30);
    public static final BigDecimal HANDLING_FEE = rupees(5);

    public enum CouponType { FLAT, PERCENT, FREE_DELIVERY }

    public record Coupon(String code, String title, String description, CouponType type,
                         BigDecimal value, BigDecimal maxDiscount, BigDecimal minOrder, boolean firstOrderOnly) {
    }

    public record CouponInput(String code, String title, String description, CouponEntity.Type type,
                              BigDecimal value, BigDecimal maxDiscount, BigDecimal minOrder,
                              Boolean firstOrderOnly, Boolean active, Date expiresAt, Integer usageLimit) {
    }

    public record SettingsInput(BigDecimal freeDeliveryThreshold, BigDecimal deliveryFee, BigDecimal handlingFee) {
    }

    private static final Map<String, Coupon> DEFAULT_COUPONS = new LinkedHashMap<>();

    static {
        addDefault(new Coupon("WELCOME100", "₹100 off your first order", "On orders above ₹399. New customers only.",
                CouponType.FLAT, rupees(100), rupees(100), rupees(399), true));
        addDefault(new Coupon("GMART50", "Flat ₹50 off", "On orders above ₹299.",
                CouponType.FLAT, rupees(50), rupees(50), rupees(299), false));
        addDefault(new Coupon("SAVE20", "20% off up to ₹120", "On orders above ₹499.",
                CouponType.PERCENT, BigDecimal.valueOf(20), rupees(120), rupees(499), false));
        addDefault(new Coupon("FREEDEL", "Free delivery", "No minimum order value.",
                CouponType.FREE_DELIVERY, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, false));
    }

    private static void addDefault(Coupon c) {
        DEFAULT_COUPONS.put(c.code(), c);
    }

    private final OrderDetailRepository orderDetailRepository;
    private final CouponRepository couponRepository;
    private final PricingSettingsRepository settingsRepository;

    /** Used by unit tests that test core pricing math without DB repositories. */
    public PricingService(OrderDetailRepository orderDetailRepository) {
        this(orderDetailRepository, null, null);
    }

    @Autowired
    public PricingService(OrderDetailRepository orderDetailRepository,
                          CouponRepository couponRepository,
                          PricingSettingsRepository settingsRepository) {
        this.orderDetailRepository = orderDetailRepository;
        this.couponRepository = couponRepository;
        this.settingsRepository = settingsRepository;
    }

    /** Public active, non-expired, under-limit coupons. */
    public List<Coupon> getCoupons() {
        if (couponRepository == null) {
            return List.copyOf(DEFAULT_COUPONS.values());
        }
        Date now = new Date();
        return couponRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(c -> isUsable(c, now))
                .map(this::toPublic)
                .toList();
    }

    /** Admin: all coupons including paused, expired and exhausted ones. */
    public List<CouponEntity> getAllCouponEntities() {
        if (couponRepository == null) return List.of();
        return couponRepository.findAllByOrderByCreatedAtDesc();
    }

    public PricingSettings getSettings() {
        if (settingsRepository == null) {
            PricingSettings def = new PricingSettings();
            def.setFreeDeliveryThreshold(FREE_DELIVERY_THRESHOLD);
            def.setDeliveryFee(DELIVERY_FEE);
            def.setHandlingFee(HANDLING_FEE);
            return def;
        }
        return settingsRepository.findById(1).orElseGet(() -> {
            PricingSettings def = new PricingSettings();
            def.setId(1);
            def.setFreeDeliveryThreshold(FREE_DELIVERY_THRESHOLD);
            def.setDeliveryFee(DELIVERY_FEE);
            def.setHandlingFee(HANDLING_FEE);
            def.setUpdatedAt(new Date());
            return def;
        });
    }

    @Transactional
    public PricingSettings updateSettings(String actor, SettingsInput in) {
        if (in == null || in.freeDeliveryThreshold() == null || in.deliveryFee() == null || in.handlingFee() == null) {
            throw new BusinessException("All three fee values are required", 400);
        }
        if (in.freeDeliveryThreshold().signum() < 0 || in.deliveryFee().signum() < 0 || in.handlingFee().signum() < 0) {
            throw new BusinessException("Fee amounts cannot be negative", 400);
        }
        PricingSettings s = getSettings();
        s.setId(1);
        s.setFreeDeliveryThreshold(money(in.freeDeliveryThreshold()));
        s.setDeliveryFee(money(in.deliveryFee()));
        s.setHandlingFee(money(in.handlingFee()));
        s.setUpdatedAt(new Date());
        s.setUpdatedBy(actor);
        return settingsRepository.save(s);
    }

    @Transactional
    public CouponEntity createCoupon(CouponInput in) {
        String code = normalizeCode(in != null ? in.code() : null);
        if (couponRepository.existsByCodeIgnoreCase(code)) {
            throw new BusinessException("Coupon code \"" + code + "\" already exists", 409);
        }
        CouponEntity c = new CouponEntity();
        c.setCode(code);
        c.setCreatedAt(new Date());
        applyCoupon(c, in);
        return couponRepository.save(c);
    }

    @Transactional
    public CouponEntity updateCoupon(Long id, CouponInput in) {
        CouponEntity c = couponRepository.findById(id)
                .orElseThrow(() -> new BusinessException("Coupon not found", 404));
        if (in != null && in.code() != null && !in.code().isBlank()) {
            String nextCode = normalizeCode(in.code());
            if (!nextCode.equalsIgnoreCase(c.getCode()) && couponRepository.existsByCodeIgnoreCase(nextCode)) {
                throw new BusinessException("Coupon code \"" + nextCode + "\" already exists", 409);
            }
            c.setCode(nextCode);
        }
        applyCoupon(c, in);
        return couponRepository.save(c);
    }

    @Transactional
    public void deleteCoupon(Long id) {
        if (!couponRepository.existsById(id)) {
            throw new BusinessException("Coupon not found", 404);
        }
        couponRepository.deleteById(id);
    }

    @Transactional
    public void recordCouponUse(String code) {
        if (couponRepository == null || code == null || code.isBlank()) return;
        couponRepository.findByCodeIgnoreCase(code.trim()).ifPresent(c -> {
            c.setUsedCount(c.getUsedCount() + 1);
            couponRepository.save(c);
        });
    }

    public BillDetails calculate(List<CartItem> items, String couponCode, String username) {
        PricingSettings settings = getSettings();
        BigDecimal freeThreshold = nz(settings.getFreeDeliveryThreshold());
        BigDecimal stdDeliveryFee = nz(settings.getDeliveryFee());
        BigDecimal stdHandlingFee = nz(settings.getHandlingFee());

        BillDetails bill = new BillDetails();
        BigDecimal itemTotal = BigDecimal.ZERO;
        BigDecimal mrpTotal = BigDecimal.ZERO;
        for (CartItem item : items) {
            BigDecimal price = nz(item.getPrice());
            BigDecimal qty = BigDecimal.valueOf(item.getQuantity());
            itemTotal = itemTotal.add(price.multiply(qty));
            BigDecimal mrp = item.getMrp() != null && item.getMrp().compareTo(price) > 0 ? item.getMrp() : price;
            mrpTotal = mrpTotal.add(mrp.multiply(qty));
        }
        boolean empty = items.isEmpty();

        bill.setItemTotal(money(itemTotal));
        bill.setMrpTotal(money(mrpTotal));
        bill.setProductSavings(money(mrpTotal.subtract(itemTotal)));
        bill.setFreeDeliveryThreshold(money(freeThreshold));

        BigDecimal deliveryFee = empty || itemTotal.compareTo(freeThreshold) >= 0 ? BigDecimal.ZERO : stdDeliveryFee;
        if (deliveryFee.signum() == 0 && !empty && stdDeliveryFee.signum() > 0) {
            bill.setDeliveryFeeWaived(money(stdDeliveryFee));
        }
        bill.setAmountForFreeDelivery(money(freeThreshold.subtract(itemTotal).max(BigDecimal.ZERO)));
        bill.setHandlingFee(empty ? money(BigDecimal.ZERO) : money(stdHandlingFee));

        // --- Coupon ---
        BigDecimal couponDiscount = BigDecimal.ZERO;
        if (couponCode != null && !couponCode.isBlank() && !empty) {
            String code = couponCode.trim().toUpperCase(Locale.ROOT);
            Coupon coupon = null;
            String invalidReason = null;

            if (couponRepository != null) {
                Optional<CouponEntity> opt = couponRepository.findByCodeIgnoreCase(code);
                if (opt.isEmpty()) {
                    invalidReason = "\"" + code + "\" is not a valid coupon";
                } else {
                    CouponEntity ce = opt.get();
                    if (!ce.isActive()) {
                        invalidReason = code + " is currently paused";
                    } else if (ce.getExpiresAt() != null && ce.getExpiresAt().before(new Date())) {
                        invalidReason = code + " has expired";
                    } else if (ce.getUsageLimit() != null && ce.getUsedCount() >= ce.getUsageLimit()) {
                        invalidReason = code + " usage limit has been reached";
                    } else {
                        coupon = toPublic(ce);
                    }
                }
            } else {
                coupon = DEFAULT_COUPONS.get(code);
                if (coupon == null) invalidReason = "\"" + code + "\" is not a valid coupon";
            }

            if (invalidReason != null) {
                bill.setCouponMessage(invalidReason);
            } else if (itemTotal.compareTo(coupon.minOrder()) < 0) {
                bill.setCouponMessage("Add items worth ₹" + whole(coupon.minOrder().subtract(itemTotal)) + " more to use " + code);
            } else if (coupon.type() == CouponType.FREE_DELIVERY && deliveryFee.signum() == 0) {
                bill.setCouponMessage("Delivery is already free on this order");
            } else if (coupon.firstOrderOnly() && username != null
                    && orderDetailRepository.countByUsernameAndStatusNot(username, OrderStatus.CANCELLED) > 0) {
                bill.setCouponMessage(code + " is only valid on your first order");
            } else {
                switch (coupon.type()) {
                    case FLAT -> couponDiscount = coupon.value().min(itemTotal);
                    case PERCENT -> {
                        BigDecimal raw = itemTotal.multiply(coupon.value())
                                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                        couponDiscount = (coupon.maxDiscount().signum() > 0 ? raw.min(coupon.maxDiscount()) : raw)
                                .setScale(0, RoundingMode.HALF_UP);
                    }
                    case FREE_DELIVERY -> {
                        if (deliveryFee.signum() > 0) {
                            bill.setDeliveryFeeWaived(deliveryFee);
                            deliveryFee = BigDecimal.ZERO;
                        }
                    }
                }
                bill.setCouponApplied(true);
                bill.setCouponCode(code);
                bill.setCouponMessage(coupon.type() == CouponType.FREE_DELIVERY
                        ? code + " applied: delivery is free"
                        : code + " applied: you save ₹" + whole(couponDiscount));
            }
        }

        bill.setDeliveryFee(money(deliveryFee));
        bill.setCouponDiscount(money(couponDiscount));
        BigDecimal toPay = empty ? BigDecimal.ZERO
                : itemTotal.add(deliveryFee).add(bill.getHandlingFee()).subtract(couponDiscount);
        bill.setToPay(money(toPay.max(BigDecimal.ZERO)));
        bill.setTotalSavings(money(bill.getProductSavings().add(couponDiscount).add(nz(bill.getDeliveryFeeWaived()))));
        return bill;
    }

    private void applyCoupon(CouponEntity c, CouponInput in) {
        if (in == null || in.title() == null || in.title().trim().isEmpty()) {
            throw new BusinessException("Coupon title is required", 400);
        }
        if (in.type() == null) {
            throw new BusinessException("Coupon type is required", 400);
        }
        BigDecimal value = nz(in.value());
        BigDecimal maxDiscount = nz(in.maxDiscount());
        BigDecimal minOrder = nz(in.minOrder());
        if (value.signum() < 0 || maxDiscount.signum() < 0 || minOrder.signum() < 0) {
            throw new BusinessException("Amounts cannot be negative", 400);
        }
        if (in.type() == CouponEntity.Type.PERCENT && (value.signum() <= 0 || value.compareTo(BigDecimal.valueOf(90)) > 0)) {
            throw new BusinessException("Percent discount must be between 1% and 90%", 400);
        }
        if (in.type() == CouponEntity.Type.FLAT && value.signum() <= 0) {
            throw new BusinessException("Flat discount must be greater than ₹0", 400);
        }
        if (in.usageLimit() != null && in.usageLimit() < 1) {
            throw new BusinessException("Usage limit must be at least 1 (or blank for unlimited)", 400);
        }
        c.setTitle(in.title().trim().length() > 120 ? in.title().trim().substring(0, 120) : in.title().trim());
        c.setDescription(in.description() == null || in.description().isBlank() ? null :
                (in.description().trim().length() > 300 ? in.description().trim().substring(0, 300) : in.description().trim()));
        c.setType(in.type());
        c.setValue(money(value));
        c.setMaxDiscount(in.type() == CouponEntity.Type.FLAT ? money(value) : money(maxDiscount));
        c.setMinOrder(money(minOrder));
        c.setFirstOrderOnly(Boolean.TRUE.equals(in.firstOrderOnly()));
        if (in.active() != null) c.setActive(in.active());
        c.setExpiresAt(in.expiresAt());
        c.setUsageLimit(in.usageLimit());
    }

    private String normalizeCode(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException("Coupon code is required", 400);
        }
        String code = raw.trim().toUpperCase(Locale.ROOT).replaceAll("\\s+", "");
        if (!code.matches("[A-Z0-9_-]{3,40}")) {
            throw new BusinessException("Coupon code must be 3–40 letters, numbers, - or _", 400);
        }
        return code;
    }

    private boolean isUsable(CouponEntity c, Date now) {
        if (!c.isActive()) return false;
        if (c.getExpiresAt() != null && c.getExpiresAt().before(now)) return false;
        return c.getUsageLimit() == null || c.getUsedCount() < c.getUsageLimit();
    }

    private Coupon toPublic(CouponEntity c) {
        return new Coupon(
                c.getCode(),
                c.getTitle(),
                c.getDescription() != null ? c.getDescription() : "",
                CouponType.valueOf(c.getType().name()),
                nz(c.getValue()),
                nz(c.getMaxDiscount()),
                nz(c.getMinOrder()),
                c.isFirstOrderOnly()
        );
    }

    private static BigDecimal rupees(int amount) {
        return BigDecimal.valueOf(amount).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String whole(BigDecimal v) {
        return v.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }
}
