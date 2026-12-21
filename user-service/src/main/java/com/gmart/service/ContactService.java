package com.gmart.service;

import com.gmart.dto.PageResponse;
import com.gmart.entity.ContactDetail;
import com.gmart.repository.ContactDetailRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ContactService {

    @Autowired
    private ContactDetailRepository contactDetailRepository;

    public ContactDetail saveContact(ContactDetail contact) {
        return contactDetailRepository.save(contact);
    }

    public List<ContactDetail> getAllInquiries() {
        return contactDetailRepository.findAllByOrderByCreatedAtDesc();
    }

    public PageResponse<ContactDetail> getInquiriesPaged(String search, int page, int size) {
        String q = (search == null || search.isBlank()) ? null : search.trim();
        Page<ContactDetail> p = contactDetailRepository.searchPaged(
                q, PageRequest.of(PageResponse.clampPage(page), PageResponse.clampSize(size)));
        return PageResponse.of(p.getContent(), p.getNumber(), p.getSize(), p.getTotalElements());
    }
}
