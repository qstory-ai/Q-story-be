package com.qstory.backend.identity.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.qstory.backend.common.error.ApiException;
import com.qstory.backend.common.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class AuthValidatorTest {

    private final AuthValidator validator = new AuthValidator();

    @Test
    void passwordUpTo72BytesIsAcceptedAndEncodable() {
        String ascii72 = "a".repeat(72);
        String korean24 = "가".repeat(24);
        assertDoesNotThrow(() -> validator.validatePassword(ascii72));
        assertDoesNotThrow(() -> validator.validatePassword(korean24));
        assertDoesNotThrow(() -> new BCryptPasswordEncoder().encode(korean24));
    }

    @Test
    void passwordOver72BytesIsRejectedAs400InsteadOfReachingBcrypt() {
        // Spring Security 6.5의 BCryptPasswordEncoder.encode는 72바이트를 넘으면 IllegalArgumentException(=500)을 던진다.
        assertThrows(IllegalArgumentException.class, () -> new BCryptPasswordEncoder().encode("가".repeat(25)));

        ApiException ascii = assertThrows(ApiException.class, () -> validator.validatePassword("a".repeat(73)));
        ApiException korean = assertThrows(ApiException.class, () -> validator.validatePassword("가".repeat(25)));
        assertEquals(ErrorCode.VALIDATION_FAILED, ascii.code());
        assertEquals(ErrorCode.VALIDATION_FAILED, korean.code());
    }

    @Test
    void workPhoneKeepsDigitsOnlyAndBlankMeansNone() {
        assertEquals("0212345678", AuthValidator.normalizeWorkPhone("02-1234-5678"));
        assertEquals("01012345678", AuthValidator.normalizeWorkPhone(" 010 1234 5678 "));
        assertEquals("0311234567", AuthValidator.normalizeWorkPhone("(031)123-4567"));
        assertEquals(null, AuthValidator.normalizeWorkPhone(null));
        assertEquals(null, AuthValidator.normalizeWorkPhone("   "));
    }

    @Test
    void workPhoneThatIsNotAKoreanNumberIsRejected() {
        for (String bad : new String[] {"777", "12-3456-7890", "010-1234-56789", "02-abcd-5678"}) {
            ApiException e = assertThrows(ApiException.class, () -> AuthValidator.normalizeWorkPhone(bad), bad);
            assertEquals(ErrorCode.VALIDATION_FAILED, e.code());
            // 입력값은 오류 문구에 되돌려 싣지 않는다.
            org.junit.jupiter.api.Assertions.assertFalse(e.getMessage() != null && e.getMessage().contains(bad));
        }
    }
}
