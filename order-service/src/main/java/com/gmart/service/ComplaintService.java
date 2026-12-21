package com.gmart.service;

import com.gmart.dto.PageResponse;
import com.gmart.entity.OrderComplaint;
import com.gmart.entity.OrderDetail;
import com.gmart.repository.OrderComplaintRepository;
import com.gmart.repository.OrderDetailRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

@Service
public class ComplaintService {

    public record CreateComplaintRequest(OrderComplaint.Category category, String subject, String description) {}
    public record UpdateComplaintStatusRequest(OrderComplaint.Status status, String resolutionNote) {}

    private final OrderDetailRepository orders;
    private final OrderComplaintRepository complaints;
    private com.gmart.client.UserClient userClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setUserClient(com.gmart.client.UserClient userClient) {
        this.userClient = userClient;
    }

    public ComplaintService(OrderDetailRepository orders, OrderComplaintRepository complaints) {
        this.orders = orders;
        this.complaints = complaints;
    }

    @Transactional
    public OrderComplaint create(CurrentUser user, Integer orderId, CreateComplaintRequest req) {
        OrderDetail order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404));
        if (!user.username().equals(order.getUsername())) {
            throw new BusinessException("You can only raise a complaint on your own order", 403);
        }
        if (req == null || req.category() == null) {
            throw new BusinessException("Please choose an issue category", 400);
        }
        String subject = req.subject() == null ? "" : req.subject().trim();
        String description = req.description() == null ? "" : req.description().trim();
        if (subject.isEmpty()) {
            throw new BusinessException("Please enter a short subject", 400);
        }
        if (description.length() < 5) {
            throw new BusinessException("Please describe the issue (at least 5 characters)", 400);
        }

        OrderComplaint c = new OrderComplaint();
        c.setOrderId(orderId);
        c.setUsername(user.username());
        c.setStoreId(order.getStoreId());
        c.setStoreName(order.getStoreName());
        c.setCategory(req.category());
        c.setSubject(subject.length() > 160 ? subject.substring(0, 160) : subject);
        c.setDescription(description.length() > 2000 ? description.substring(0, 2000) : description);
        c.setStatus(OrderComplaint.Status.OPEN);
        Date now = new Date();
        c.setCreatedAt(now);
        c.setUpdatedAt(now);
        OrderComplaint saved = complaints.save(c);
        if (userClient != null) {
            userClient.notify(saved.getUsername(), "COMPLAINT",
                    "Complaint received for Order #" + saved.getOrderId(),
                    saved.getSubject() + " — our team will review it shortly.",
                    "/orders/" + saved.getOrderId());
        }
        return saved;
    }

    public List<OrderComplaint> myComplaints(CurrentUser user) {
        return complaints.findByUsernameOrderByCreatedAtDesc(user.username());
    }

    public List<OrderComplaint> forOrder(CurrentUser user, Integer orderId) {
        OrderDetail order = orders.findById(orderId)
                .orElseThrow(() -> new BusinessException("Order not found", 404));
        if (!user.username().equals(order.getUsername()) && !user.canManage(order.getStoreId())) {
            throw new BusinessException("Not allowed to view complaints for this order", 403);
        }
        return complaints.findByOrderIdOrderByCreatedAtDesc(orderId);
    }

    public List<OrderComplaint> manage(CurrentUser user, OrderComplaint.Status status) {
        if (user.isSuperAdmin()) {
            return status == null
                    ? complaints.findAllByOrderByCreatedAtDesc()
                    : complaints.findByStatusOrderByCreatedAtDesc(status);
        }
        Integer storeId = user.requireStore();
        return status == null
                ? complaints.findByStoreIdOrderByCreatedAtDesc(storeId)
                : complaints.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, status);
    }

    public PageResponse<OrderComplaint> managePaged(CurrentUser user, OrderComplaint.Status status,
                                                    String search, int page, int size) {
        Integer storeId = user.isSuperAdmin() ? null : user.requireStore();
        String q = (search == null || search.isBlank()) ? null : search.trim();
        Page<OrderComplaint> p = complaints.searchPaged(
                storeId, status, q, PageRequest.of(PageResponse.clampPage(page), PageResponse.clampSize(size)));
        return PageResponse.of(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements());
    }

    @Transactional
    public OrderComplaint updateStatus(CurrentUser user, Long id, UpdateComplaintStatusRequest req) {
        OrderComplaint c = complaints.findById(id)
                .orElseThrow(() -> new BusinessException("Complaint not found", 404));
        user.requireManage(c.getStoreId());
        if (req == null || req.status() == null) {
            throw new BusinessException("Status is required", 400);
        }
        c.setStatus(req.status());
        if (req.resolutionNote() != null) {
            String note = req.resolutionNote().trim();
            c.setResolutionNote(note.isEmpty() ? null : (note.length() > 1000 ? note.substring(0, 1000) : note));
        }
        c.setHandledBy(user.username());
        Date now = new Date();
        c.setUpdatedAt(now);
        if (req.status() == OrderComplaint.Status.RESOLVED) {
            c.setResolvedAt(now);
        } else {
            c.setResolvedAt(null);
        }
        OrderComplaint saved = complaints.save(c);
        if (userClient != null) {
            String note = saved.getResolutionNote() != null ? " — " + saved.getResolutionNote() : "";
            userClient.notify(saved.getUsername(), "COMPLAINT",
                    "Complaint updated for Order #" + saved.getOrderId(),
                    "Status is now " + saved.getStatus().name().replace('_', ' ') + note,
                    "/orders/" + saved.getOrderId());
        }
        return saved;
    }
}
