package com.gmart.dto;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PageResponseTest {

    @Test
    void computesPaginationMetadataAccurately() {
        PageResponse<String> first = PageResponse.of(List.of("a", "b"), 0, 2, 5);
        assertEquals(0, first.getPage());
        assertEquals(2, first.getSize());
        assertEquals(5, first.getTotalElements());
        assertEquals(3, first.getTotalPages());
        assertTrue(first.isFirst());
        assertFalse(first.isLast());

        PageResponse<String> middle = PageResponse.of(List.of("c", "d"), 1, 2, 5);
        assertFalse(middle.isFirst());
        assertFalse(middle.isLast());

        PageResponse<String> last = PageResponse.of(List.of("e"), 2, 2, 5);
        assertFalse(last.isFirst());
        assertTrue(last.isLast());
    }

    @Test
    void handlesEmptyResultSet() {
        PageResponse<String> empty = PageResponse.of(List.of(), 0, 20, 0);
        assertEquals(0, empty.getTotalElements());
        assertEquals(0, empty.getTotalPages());
        assertTrue(empty.isFirst());
        assertTrue(empty.isLast());
    }

    @Test
    void clampsPageAndSizeSafely() {
        assertEquals(0, PageResponse.clampPage(-5));
        assertEquals(3, PageResponse.clampPage(3));
        assertEquals(PageResponse.DEFAULT_SIZE, PageResponse.clampSize(0));
        assertEquals(PageResponse.DEFAULT_SIZE, PageResponse.clampSize(-10));
        assertEquals(PageResponse.MAX_SIZE, PageResponse.clampSize(999));
        assertEquals(25, PageResponse.clampSize(25));
    }
}
