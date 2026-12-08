package com.qstory.backend.parent.child.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.qstory.backend.common.error.ApiException;
import org.junit.jupiter.api.Test;

class ChildBirthMonthTest {

    @Test
    void birthMonthIsOptionalAndOnlyOneToTwelve() {
        assertNull(ChildService.validateBirthMonth(null));
        assertEquals(1, ChildService.validateBirthMonth(1));
        assertEquals(12, ChildService.validateBirthMonth(12));
        assertThrows(ApiException.class, () -> ChildService.validateBirthMonth(0));
        assertThrows(ApiException.class, () -> ChildService.validateBirthMonth(13));
    }
}
