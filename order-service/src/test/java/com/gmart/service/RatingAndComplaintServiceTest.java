package com.gmart.service;

import com.gmart.entity.*;
import com.gmart.repository.CartItemRepository;
import com.gmart.repository.OrderComplaintRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.repository.OrderRatingRepository;
import com.gmart.repository.ProductRatingRepository;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class RatingAndComplaintServiceTest {

    @Test
    void ratingEnforcesOwnershipDeliveredStatusAndDuplicateGuard() {
        OrderDetailRepository orders = Mockito.mock(OrderDetailRepository.class);
        CartItemRepository cartItems = Mockito.mock(CartItemRepository.class);
        OrderRatingRepository orderRatings = Mockito.mock(OrderRatingRepository.class);
        ProductRatingRepository productRatings = Mockito.mock(ProductRatingRepository.class);
        RatingService svc = new RatingService(orders, cartItems, orderRatings, productRatings);

        OrderDetail o = new OrderDetail();
        o.setOrderId(1);
        o.setUsername("alice");
        o.setStoreId(10);
        o.setStoreName("Fresh Mart");
        o.setRiderUsername("rider1");
        o.setStatus(OrderStatus.OUT_FOR_DELIVERY);
        when(orders.findById(1)).thenReturn(Optional.of(o));

        CurrentUser alice = new CurrentUser("alice", Roles.CUSTOMER, null);
        CurrentUser bob = new CurrentUser("bob", Roles.CUSTOMER, null);

        // Wrong owner -> 403
        assertEquals(403, assertThrows(BusinessException.class,
                () -> svc.submit(bob, 1, new RatingService.SubmitRatingRequest(5, 5, "ok", List.of()))).getStatus());

        // Not delivered -> 400
        assertEquals(400, assertThrows(BusinessException.class,
                () -> svc.submit(alice, 1, new RatingService.SubmitRatingRequest(5, 5, "ok", List.of()))).getStatus());

        // Delivered -> succeeds & saves product rating only for ordered items
        o.setStatus(OrderStatus.DELIVERED);
        CartItem ci = new CartItem();
        ci.setProductId(5);
        ci.setProductName("Strawberry");
        when(cartItems.findByOrderId(1)).thenReturn(List.of(ci));
        when(orderRatings.save(any(OrderRating.class))).thenAnswer(inv -> inv.getArgument(0));
        when(productRatings.save(any(ProductRating.class))).thenAnswer(inv -> inv.getArgument(0));

        // Product not in order -> 400
        assertEquals(400, assertThrows(BusinessException.class,
                () -> svc.submit(alice, 1, new RatingService.SubmitRatingRequest(5, 4, "great",
                        List.of(new RatingService.ProductRatingInput(99, 5, "yum"))))).getStatus());

        var bundle = svc.submit(alice, 1, new RatingService.SubmitRatingRequest(5, 4, "fast!",
                List.of(new RatingService.ProductRatingInput(5, 5, "fresh"))));
        assertEquals(5, bundle.orderRating().getStoreRating());
        assertEquals(4, bundle.orderRating().getDeliveryRating());
        assertEquals(1, bundle.productRatings().size());
        assertEquals("Strawberry", bundle.productRatings().get(0).getProductName());

        // Duplicate -> 409
        when(orderRatings.existsByOrderId(1)).thenReturn(true);
        assertEquals(409, assertThrows(BusinessException.class,
                () -> svc.submit(alice, 1, new RatingService.SubmitRatingRequest(5, 5, "again", List.of()))).getStatus());
    }

    @Test
    void complaintEnforcesStoreScopeAndStatusTransition() {
        OrderDetailRepository orders = Mockito.mock(OrderDetailRepository.class);
        OrderComplaintRepository complaints = Mockito.mock(OrderComplaintRepository.class);
        ComplaintService svc = new ComplaintService(orders, complaints);

        OrderDetail o = new OrderDetail();
        o.setOrderId(2);
        o.setUsername("alice");
        o.setStoreId(10);
        o.setStoreName("Fresh Mart");
        when(orders.findById(2)).thenReturn(Optional.of(o));
        when(complaints.save(any(OrderComplaint.class))).thenAnswer(inv -> {
            OrderComplaint c = inv.getArgument(0);
            c.setId(42L);
            return c;
        });

        CurrentUser alice = new CurrentUser("alice", Roles.CUSTOMER, null);
        CurrentUser store10Owner = new CurrentUser("owner10", Roles.STORE_OWNER, 10);
        CurrentUser store20Owner = new CurrentUser("owner20", Roles.STORE_OWNER, 20);

        OrderComplaint c = svc.create(alice, 2,
                new ComplaintService.CreateComplaintRequest(OrderComplaint.Category.DAMAGED, "Crushed box", "Two apples were bruised"));
        assertEquals(OrderComplaint.Status.OPEN, c.getStatus());
        assertEquals(10, c.getStoreId());

        when(complaints.findById(42L)).thenReturn(Optional.of(c));

        // Wrong store owner -> 403
        assertEquals(403, assertThrows(BusinessException.class,
                () -> svc.updateStatus(store20Owner, 42L,
                        new ComplaintService.UpdateComplaintStatusRequest(OrderComplaint.Status.RESOLVED, "done"))).getStatus());

        // Right store owner -> resolves
        OrderComplaint resolved = svc.updateStatus(store10Owner, 42L,
                new ComplaintService.UpdateComplaintStatusRequest(OrderComplaint.Status.RESOLVED, "Issued partial refund"));
        assertEquals(OrderComplaint.Status.RESOLVED, resolved.getStatus());
        assertEquals("owner10", resolved.getHandledBy());
        assertNotNull(resolved.getResolvedAt());
    }

    @Test
    void maskHidesMiddleCharacters() {
        assertEquals("a***e", RatingService.mask("alice"));
        assertEquals("a*", RatingService.mask("al"));
    }
}
