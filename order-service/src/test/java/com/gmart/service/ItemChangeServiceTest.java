package com.gmart.service;

import com.gmart.client.CatalogClient;
import com.gmart.client.CatalogClient.ProductInfo;
import com.gmart.client.OrderEmail;
import com.gmart.client.PaymentClient;
import com.gmart.client.PaymentClient.PartRefund;
import com.gmart.client.UserClient;
import com.gmart.entity.*;
import com.gmart.repository.*;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.ItemChangeService.ChangeRequest;
import com.gmart.service.ItemChangeService.Result;
import com.gmart.web.BusinessException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ItemChangeServiceTest {

    private static final CurrentUser OWNER = new CurrentUser("owner", Roles.STORE_OWNER, 1);
    private static final CurrentUser STAFF = new CurrentUser("staff", Roles.STAFF, 1);
    private static final CurrentUser OTHER_STORE = new CurrentUser("other", Roles.STORE_OWNER, 2);

    private final OrderDetailRepository orders = mock(OrderDetailRepository.class);
    private final CartItemRepository cartItems = mock(CartItemRepository.class);
    private final OrderRefundRepository refunds = mock(OrderRefundRepository.class);
    private final ItemChangeRepository changes = mock(ItemChangeRepository.class);
    private final PaymentClient payments = mock(PaymentClient.class);
    private final CatalogClient catalog = mock(CatalogClient.class);
    private final StockReleaseService stockReleases = mock(StockReleaseService.class);
    private final UserClient users = mock(UserClient.class);
    private final PlatformTransactionManager txm = mock(PlatformTransactionManager.class);

    private final List<CartItem> lines = new ArrayList<>();
    private final List<OrderRefund> savedRefunds = new ArrayList<>();
    private final List<ItemChange> savedChanges = new ArrayList<>();
    private final OrderDetail order = new OrderDetail();
    private RefundService refundService;
    private ItemChangeService service;

    @BeforeEach
    void setUp() {
        order.setOrderId(7);
        order.setUsername("asha");
        order.setStoreId(1);
        order.setStatus(OrderStatus.CONFIRMED);
        order.setPaymentStatus("PAID");
        order.setTrans("razorpay");
        order.setRazorpayPaymentId("pay_1");
        order.setCommissionPercent(BigDecimal.TEN);
        // 2 x 50 + 1 x 100 = 200, coupon 50, handling 5: paid 155
        order.setItemTotal(new BigDecimal("200.00"));
        order.setDiscount(new BigDecimal("50.00"));
        order.setHandlingFee(new BigDecimal("5.00"));
        order.setTotalAmount(new BigDecimal("155.00"));
        lines.add(line(1, 11, "Milk", 2, "50.00"));
        lines.add(line(2, 12, "Rice", 1, "100.00"));

        when(orders.lockForUpdate(7)).thenReturn(Optional.of(order));
        when(orders.findById(7)).thenReturn(Optional.of(order));
        when(cartItems.findByOrderId(7)).thenAnswer(i -> List.copyOf(lines));
        when(cartItems.save(any())).thenAnswer(i -> {
            CartItem c = i.getArgument(0);
            if (c.getCartItemId() == null) {
                c.setCartItemId(100 + lines.size());
                lines.add(c);
            }
            return c;
        });
        doAnswer(i -> lines.remove((CartItem) i.getArgument(0))).when(cartItems).delete(any());
        when(refunds.save(any())).thenAnswer(i -> {
            OrderRefund r = i.getArgument(0);
            if (r.getId() == null) {
                r.setId(savedRefunds.size() + 1L);
                savedRefunds.add(r);
            }
            return r;
        });
        when(refunds.findById(any())).thenAnswer(i -> savedRefunds.stream().filter(r -> r.getId().equals(i.getArgument(0))).findFirst());
        when(refunds.findOrderId(any())).thenReturn(7);
        when(refunds.findByOrderIdOrderByIdAsc(7)).thenAnswer(i -> List.copyOf(savedRefunds));
        when(changes.save(any())).thenAnswer(i -> {
            ItemChange c = i.getArgument(0);
            c.setId(savedChanges.size() + 1L);
            savedChanges.add(c);
            return c;
        });
        when(changes.findById(any())).thenAnswer(i -> savedChanges.stream().filter(c -> c.getId().equals(i.getArgument(0))).findFirst());
        when(changes.findByRequestId(any())).thenAnswer(i -> savedChanges.stream().filter(c -> c.getRequestId().equals(i.getArgument(0))).findFirst());
        when(changes.findByOrderIdOrderByIdAsc(7)).thenAnswer(i -> List.copyOf(savedChanges));
        when(payments.refundPart(any(), anyLong(), anyLong(), any())).thenReturn(new PartRefund("rfnd_1", false));

        refundService = new RefundService(orders, cartItems, refunds, mock(OrderComplaintRepository.class), payments, txm,
                new SimpleMeterRegistry());
        refundService.setUserClient(users);
        service = new ItemChangeService(orders, cartItems, changes, refundService, catalog, stockReleases, txm);
        service.setUserClient(users);
    }

    private static CartItem line(int id, int product, String name, int quantity, String price) {
        CartItem i = new CartItem();
        i.setCartItemId(id);
        i.setProductId(product);
        i.setProductName(name);
        i.setQuantity(quantity);
        i.setPrice(new BigDecimal(price));
        i.setUserName("asha");
        i.setPaymentStatus("P");
        return i;
    }

    private void product(int id, String name, String price, int store) {
        ProductInfo p = new ProductInfo(id, name, new BigDecimal(price), null, "1 pc", 10, null, store, "Store");
        when(catalog.product(id)).thenReturn(p);
        when(catalog.reserve(any())).thenReturn(List.of(p));
    }

    private static ChangeRequest remove(String id, int line, int quantity) {
        return new ChangeRequest(id, line, quantity, null, null, false);
    }

    private static ChangeRequest replace(String id, int line, int quantity, int product, int newQuantity) {
        return new ChangeRequest(id, line, quantity, product, newQuantity, false);
    }

    private void cash() {
        order.setTrans("cod");
        order.setRazorpayPaymentId(null);
        order.setPaymentStatus("PENDING");
    }

    private void bill(String items, String discount, String total) {
        assertThat(order.getItemTotal()).isEqualByComparingTo(items);
        assertThat(order.getDiscount()).isEqualByComparingTo(discount);
        assertThat(order.getTotalAmount()).isEqualByComparingTo(total);
    }

    @Test
    void takingOneOffRefundsItLessItsCouponShare() {
        Result r = service.change(STAFF, 7, remove("request-0001", 1, 1));
        // 50 of 200 with a 50 coupon: 37.50 ; the store's 90% of it
        assertThat(r.saved()).isEqualByComparingTo("37.50");
        assertThat(r.refundPending()).isFalse();
        bill("150", "37.50", "117.50");
        assertThat(lines.get(0).getQuantity()).isEqualTo(1);
        assertThat(order.getItemsSummary()).isEqualTo("Milk x1, Rice x1");
        verify(payments).refundPart(eq("pay_1"), eq(3750L), eq(3375L), any());
        // the bill itself is lower, so it must not be counted as refunded as well
        assertThat(order.getRefundedAmount()).isNull();
        assertThat(order.getRefundReversedAmount()).isNull();
        verify(stockReleases, never()).enqueue(any(), argThat(l -> !l.isEmpty()));

        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(users, times(1)).notify(eq("asha"), any(), eq("Order #7 changed"), message.capture(), eq("/orders/7"));
        assertThat(message.getValue()).contains("Milk × 1 isn't available", "took it off", "₹37.50 is going back");
        ArgumentCaptor<OrderEmail> mail = ArgumentCaptor.forClass(OrderEmail.class);
        verify(users, times(1)).email(mail.capture());
        assertThat(mail.getValue().event()).isEqualTo(OrderEmail.Event.CHANGED);
        assertThat(mail.getValue().total()).isEqualByComparingTo("117.50");
    }

    @Test
    void cashOrderJustCostsLess() {
        cash();
        service.change(OWNER, 7, remove("request-0001", 2, 1));
        bill("100", "25", "80");
        assertThat(lines).extracting(CartItem::getProductName).containsExactly("Milk");
        verifyNoInteractions(payments);
        assertThat(savedRefunds).isEmpty();
        verify(users).notify(any(), any(), any(), contains("You now pay ₹80.00 on delivery"), any());
    }

    @Test
    void dearerReplacementCostsTheSame() {
        product(20, "Fancy milk", "70.00", 1);
        Result r = service.change(OWNER, 7, replace("request-0001", 1, 2, 20, 2));
        assertThat(r.saved()).isEqualByComparingTo("0");
        bill("200", "50", "155");
        CartItem added = lines.get(1);
        assertThat(added.getProductName()).isEqualTo("Fancy milk");
        assertThat(added.getPrice()).isEqualByComparingTo("50");
        assertThat(added.getMrp()).isEqualByComparingTo("70");
        verifyNoInteractions(payments);
        verify(users).notify(any(), any(), any(), contains("Fancy milk × 2 instead. The price stays the same."), any());
    }

    @Test
    void morePiecesOfASmallerPackNeverCostMore() {
        product(20, "Small milk", "40.00", 1);
        // 3 small packs for 2 missing ones (100): 33.33 each, one paisa in the customer's favour
        cash();
        Result r = service.change(OWNER, 7, replace("request-0001", 1, 2, 20, 3));
        assertThat(lines.get(1).getPrice()).isEqualByComparingTo("33.33");
        assertThat(order.getItemTotal()).isEqualByComparingTo("199.99");
        assertThat(r.saved().signum()).isGreaterThanOrEqualTo(0);
        assertThat(order.getTotalAmount()).isLessThanOrEqualTo(new BigDecimal("155.00"));
    }

    @Test
    void cheaperReplacementRefundsTheDifferenceAndAtLeastOneRupeeOnline() {
        product(20, "Other milk", "49.80", 1);
        Result r = service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1));
        assertThat(r.saved()).isEqualByComparingTo("1"); // 0.15 can't be refunded
        assertThat(order.getTotalAmount()).isEqualByComparingTo("154");
        verify(payments).refundPart(any(), eq(100L), eq(0L), any());
    }

    @Test
    void sameRequestTwiceChangesOnce() {
        product(20, "Other milk", "40.00", 1);
        service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1));
        BigDecimal total = order.getTotalAmount();
        service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1));
        assertThat(order.getTotalAmount()).isEqualByComparingTo(total);
        assertThat(savedChanges).hasSize(1);
        verify(catalog, times(1)).reserve(any());
        verify(payments, times(1)).refundPart(any(), anyLong(), anyLong(), any());
        verify(users, times(1)).email(any());
    }

    @Test
    void twoRequestsAtOnceGiveTheSecondReservationBack() {
        product(20, "Other milk", "40.00", 1);
        service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1));
        // The second one looked before the first was saved
        ItemChange first = savedChanges.get(0);
        when(changes.findByRequestId("request-0001")).thenReturn(Optional.empty()).thenReturn(Optional.of(first));
        service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1));
        assertThat(savedChanges).hasSize(1);
        verify(stockReleases).enqueue(null, List.of(new CatalogClient.StockLine(20, null, 1)));
    }

    @Test
    void replacementStockGoesBackWhenSavingFails() {
        product(20, "Other milk", "40.00", 1);
        when(orders.save(any())).thenThrow(new IllegalStateException("database"));
        assertThatThrownBy(() -> service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1))).hasMessage("database");
        verify(stockReleases).enqueue(null, List.of(new CatalogClient.StockLine(20, null, 1)));
        verifyNoInteractions(payments, users);
    }

    @Test
    void refusesWhatMakesNoSense() {
        assertThatThrownBy(() -> service.change(OTHER_STORE, 7, remove("request-0001", 1, 1))).hasMessage("Order not found");
        assertThatThrownBy(() -> service.change(OWNER, 7, remove("request-0001", 1, 3))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.change(OWNER, 7, remove("request-0001", 1, 0))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.change(OWNER, 7, remove("request-0001", 9, 1))).hasMessageContaining("no longer part");
        product(20, "Elsewhere", "40.00", 2);
        assertThatThrownBy(() -> service.change(OWNER, 7, replace("request-0001", 1, 1, 20, 1))).hasMessage("Choose a product of this store");
        assertThatThrownBy(() -> service.change(OWNER, 7, replace("request-0001", 1, 1, 11, 1))).hasMessage("Choose a different product");
        for (OrderStatus s : List.of(OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED, OrderStatus.CANCELLED)) {
            order.setStatus(s);
            assertThatThrownBy(() -> service.change(OWNER, 7, remove("request-0001", 1, 1))).hasMessageContaining("before the order is sent out");
        }
        verify(catalog, never()).reserve(any());
        verifyNoInteractions(payments, users);
    }

    @Test
    void theLastItemCanBeReplacedButNotTakenOff() {
        service.change(OWNER, 7, remove("request-0001", 2, 1));
        assertThatThrownBy(() -> service.change(OWNER, 7, remove("request-0002", 1, 2))).hasMessageContaining("Cancel the order instead");
        product(20, "Other milk", "50.00", 1);
        service.change(OWNER, 7, replace("request-0003", 1, 2, 20, 2));
        assertThat(lines).extracting(CartItem::getProductName).containsExactly("Other milk");
        assertThat(order.getCartItemId()).isEqualTo(lines.get(0).getCartItemId());
    }

    @Test
    void failedRefundKeepsTheChangeAndWaits() {
        when(payments.refundPart(any(), anyLong(), anyLong(), any())).thenThrow(new RuntimeException("down"));
        Result r = service.change(OWNER, 7, remove("request-0001", 1, 1));
        assertThat(r.refundPending()).isTrue();
        assertThat(order.getTotalAmount()).isEqualByComparingTo("117.50");
        assertThat(savedRefunds.get(0).getNextAttemptAt()).isNotNull();
    }

    @Test
    void soldOutProblemsDontUndoTheChange() {
        doThrow(new RuntimeException("down")).when(catalog).soldOut(11);
        Result r = service.change(OWNER, 7, new ChangeRequest("request-0001", 1, 1, null, null, true));
        assertThat(r.soldOutFailed()).isTrue();
        assertThat(order.getItemTotal()).isEqualByComparingTo("150");
    }

    @Test
    void refundAfterDeliveryStillAddsUpToWhatWasPaidForItems() {
        service.change(OWNER, 7, remove("request-0001", 1, 1));
        order.setStatus(OrderStatus.DELIVERED);
        refundService.refund(OWNER, 7, new RefundService.RefundRequest("request-0002",
                List.of(new RefundService.Line(1, 1), new RefundService.Line(2, 1)), null, null));
        assertThat(order.getRefundedAmount()).isEqualByComparingTo("112.50"); // 150 paid for items - 37.50
        assertThat(order.getRefundReversedAmount()).isEqualByComparingTo("101.25"); // 135 - 33.75
    }

    @Test
    void cancellingAfterwardsRefundsOnlyTheRest() {
        service.change(OWNER, 7, remove("request-0001", 1, 1));
        when(payments.refundPart(any(), anyLong(), anyLong(), startsWith("cancel-"))).thenReturn(new PartRefund("rfnd_2", true));
        OrderService orderService = new OrderService(orders, cartItems, mock(PricingService.class), mock(ApplicationEventPublisher.class),
                catalog, payments, txm, stockReleases, new SimpleMeterRegistry(), mock(com.gmart.client.StoreClient.class), 30);
        orderService.setItemChanges(refundService, changes);
        orderService.cancelOrder(7, OWNER);
        // 155 - 37.50 to the customer, 135 - 33.75 back from the store
        verify(payments).refundPart("pay_1", 11750L, 10125L, "cancel-pay_1");
        verify(payments, never()).refund(any(), anyLong());
        assertThat(order.getRazorpayRefundId()).isEqualTo("rfnd_2");
        // the store's share is still outstanding, so it is retried, without showing the customer another refund
        assertThat(savedRefunds).hasSize(2);
        assertThat(savedRefunds.get(1).isOpen()).isTrue();
        assertThat(refundService.summary(OWNER, 7).refunds()).hasSize(1);
        // only what was still in the order goes back into stock
        verify(stockReleases).enqueue(eq(7), eq(List.of(new CatalogClient.StockLine(11, "Milk", 1), new CatalogClient.StockLine(12, "Rice", 1))));
    }
}
