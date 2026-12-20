package com.gmart.service;

import com.gmart.entity.CartItem;
import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderRating;
import com.gmart.entity.OrderStatus;
import com.gmart.entity.ProductRating;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.OrderRatingRepository;
import com.gmart.repository.ProductRatingRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class RatingService {

    public record ProductRatingInput(Integer productId, Integer rating, String comment) {}
    public record SubmitRatingRequest(Integer storeRating, Integer deliveryRating, String comment,
                                      List<ProductRatingInput> products) {}

    public record Summary(double avg, long count) {}
    public record PublicReview(String author, int rating, String comment, Date createdAt) {}
    public record ProductReviewsResponse(int productId, double avg, long count, List<PublicReview> reviews) {}
    public record OrderRatingBundle(OrderRating orderRating, List<ProductRating> productRatings) {}
    public record RiderSummaryResponse(String riderUsername, double avg, long count, List<OrderRating> recent) {}
    public record ManageRatingsResponse(double avgStoreRating, double avgDeliveryRating, long totalOrderRatings,
                                        long totalProductRatings, List<OrderRating> orderRatings,
                                        List<ProductRating> productRatings) {}

    private final OrderDetailRepository orders;
    private final CartItemRepository cartItems;
    private final OrderRatingRepository orderRatings;
    private final ProductRatingRepository productRatings;

    public RatingService(OrderDetailRepository orders,
                         CartItemRepository cartItems,
                         OrderRatingRepository orderRatings,
                         ProductRatingRepository productRatings) {
        this.orders = orders;
        this.cartItems = cartItems;
        this.orderRatings = orderRatings;
        this.productRatings = productRatings;
    }

    @Transactional
    public OrderRatingBundle submit(CurrentUser user, Integer orderId, SubmitRatingRequest req) {
        OrderDetail order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404));
        if (!user.username().equals(order.getUsername())) {
            throw new BusinessException("You can only rate your own orders", 403);
        }
        if (order.getStatus() != OrderStatus.DELIVERED) {
            throw new BusinessException("You can rate an order after it has been delivered", 400);
        }
        if (orderRatings.existsByOrderId(orderId)) {
            throw new BusinessException("You have already rated this order", 409);
        }
        if (req == null || req.storeRating() == null) {
            throw new BusinessException("Please give a star rating for the store/order", 400);
        }
        int storeStars = validateStars(req.storeRating(), "Store rating");
        Integer deliveryStars = req.deliveryRating() != null ? validateStars(req.deliveryRating(), "Delivery rating") : null;

        OrderRating or = new OrderRating();
        or.setOrderId(orderId);
        or.setUsername(user.username());
        or.setStoreId(order.getStoreId());
        or.setStoreName(order.getStoreName());
        or.setRiderUsername(order.getRiderUsername());
        or.setStoreRating(storeStars);
        or.setDeliveryRating(deliveryStars);
        or.setComment(cleanComment(req.comment()));
        or.setCreatedAt(new Date());
        orderRatings.save(or);

        List<ProductRating> savedProducts = new ArrayList<>();
        if (req.products() != null && !req.products().isEmpty()) {
            Map<Integer, CartItem> orderProducts = cartItems.findByOrderId(orderId).stream()
                    .filter(ci -> ci.getProductId() != null)
                    .collect(Collectors.toMap(CartItem::getProductId, ci -> ci, (a, b) -> a));

            Set<Integer> seen = new HashSet<>();
            for (ProductRatingInput pi : req.products()) {
                if (pi == null || pi.productId() == null || pi.rating() == null) continue;
                if (!seen.add(pi.productId())) continue;
                CartItem item = orderProducts.get(pi.productId());
                if (item == null) {
                    throw new BusinessException("Product #" + pi.productId() + " is not part of this order", 400);
                }
                int stars = validateStars(pi.rating(), "Product rating");
                ProductRating pr = new ProductRating();
                pr.setOrderId(orderId);
                pr.setProductId(pi.productId());
                pr.setProductName(item.getProductName());
                pr.setStoreId(order.getStoreId());
                pr.setUsername(user.username());
                pr.setRating(stars);
                pr.setComment(cleanComment(pi.comment()));
                pr.setCreatedAt(new Date());
                savedProducts.add(productRatings.save(pr));
            }
        }
        return new OrderRatingBundle(or, savedProducts);
    }

    public OrderRatingBundle getForOrder(CurrentUser user, Integer orderId) {
        OrderDetail order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404));
        boolean allowed = user.username().equals(order.getUsername())
                || user.canManage(order.getStoreId())
                || (user.isRider() && user.username().equals(order.getRiderUsername()));
        if (!allowed) {
            throw new BusinessException("Not allowed to view ratings for this order", 403);
        }
        OrderRating or = orderRatings.findByOrderId(orderId).orElse(null);
        List<ProductRating> prs = productRatings.findByOrderId(orderId);
        return new OrderRatingBundle(or, prs);
    }

    public Map<Integer, Summary> productSummaries() {
        Map<Integer, List<ProductRating>> grouped = productRatings.findAll().stream()
                .collect(Collectors.groupingBy(ProductRating::getProductId));
        Map<Integer, Summary> out = new LinkedHashMap<>();
        grouped.forEach((pid, list) -> {
            double avg = list.stream().mapToInt(ProductRating::getRating).average().orElse(0);
            out.put(pid, new Summary(round1(avg), list.size()));
        });
        return out;
    }

    public ProductReviewsResponse productReviews(Integer productId) {
        List<ProductRating> list = productRatings.findByProductIdOrderByCreatedAtDesc(productId);
        double avg = list.stream().mapToInt(ProductRating::getRating).average().orElse(0);
        List<PublicReview> reviews = list.stream()
                .map(pr -> new PublicReview(mask(pr.getUsername()), pr.getRating(), pr.getComment(), pr.getCreatedAt()))
                .toList();
        return new ProductReviewsResponse(productId, round1(avg), list.size(), reviews);
    }

    public Map<Integer, Summary> storeSummaries() {
        Map<Integer, List<OrderRating>> grouped = orderRatings.findAll().stream()
                .filter(or -> or.getStoreId() != null)
                .collect(Collectors.groupingBy(OrderRating::getStoreId));
        Map<Integer, Summary> out = new LinkedHashMap<>();
        grouped.forEach((sid, list) -> {
            double avg = list.stream().mapToInt(OrderRating::getStoreRating).average().orElse(0);
            out.put(sid, new Summary(round1(avg), list.size()));
        });
        return out;
    }

    public RiderSummaryResponse riderMe(CurrentUser user) {
        if (!user.isRider()) {
            throw new BusinessException("Only riders can view their delivery ratings here", 403);
        }
        List<OrderRating> list = orderRatings.findByRiderUsernameOrderByCreatedAtDesc(user.username()).stream()
                .filter(or -> or.getDeliveryRating() != null)
                .toList();
        double avg = list.stream().mapToInt(OrderRating::getDeliveryRating).average().orElse(0);
        return new RiderSummaryResponse(user.username(), round1(avg), list.size(),
                list.size() > 20 ? list.subList(0, 20) : list);
    }

    public Map<String, Summary> riderSummaries(CurrentUser user) {
        if (!user.isSuperAdmin() && !user.isOwner() && !user.isStaff()) {
            throw new BusinessException("Not allowed", 403);
        }
        List<OrderRating> source = user.isSuperAdmin()
                ? orderRatings.findAll()
                : orderRatings.findByStoreIdOrderByCreatedAtDesc(user.requireStore());
        Map<String, List<OrderRating>> grouped = source.stream()
                .filter(or -> or.getRiderUsername() != null && !or.getRiderUsername().isBlank() && or.getDeliveryRating() != null)
                .collect(Collectors.groupingBy(OrderRating::getRiderUsername));
        Map<String, Summary> out = new LinkedHashMap<>();
        grouped.forEach((rider, list) -> {
            double avg = list.stream().mapToInt(OrderRating::getDeliveryRating).average().orElse(0);
            out.put(rider, new Summary(round1(avg), list.size()));
        });
        return out;
    }

    public ManageRatingsResponse manage(CurrentUser user) {
        List<OrderRating> ors;
        List<ProductRating> prs;
        if (user.isSuperAdmin()) {
            ors = orderRatings.findTop100ByOrderByCreatedAtDesc();
            prs = productRatings.findTop100ByOrderByCreatedAtDesc();
        } else {
            Integer sid = user.requireStore();
            ors = orderRatings.findTop100ByStoreIdOrderByCreatedAtDesc(sid);
            prs = productRatings.findTop100ByStoreIdOrderByCreatedAtDesc(sid);
        }
        double avgStore = ors.stream().mapToInt(OrderRating::getStoreRating).average().orElse(0);
        double avgDel = ors.stream().filter(r -> r.getDeliveryRating() != null)
                .mapToInt(OrderRating::getDeliveryRating).average().orElse(0);
        return new ManageRatingsResponse(round1(avgStore), round1(avgDel), ors.size(), prs.size(), ors, prs);
    }

    private int validateStars(Integer val, String label) {
        if (val == null || val < 1 || val > 5) {
            throw new BusinessException(label + " must be between 1 and 5 stars", 400);
        }
        return val;
    }

    private String cleanComment(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() > 1000 ? t.substring(0, 1000) : t;
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    static String mask(String username) {
        if (username == null || username.isBlank()) return "Customer";
        String u = username.trim();
        if (u.length() <= 2) return u.charAt(0) + "*";
        return u.charAt(0) + "***" + u.charAt(u.length() - 1);
    }
}
