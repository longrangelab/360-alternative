package org.familymap.app

import org.familymap.app.crypto.FamilyKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FamilyKeyTest {
    @Test fun roundTrip() {
        val k = FamilyKey.generate()
        val sealed = k.sealString("""{"lat":41.1,"lon":-87.6}""", "loc/abc")
        assertEquals("""{"lat":41.1,"lon":-87.6}""", k.openString(sealed, "loc/abc"))
    }

    @Test fun otherFamilyCannotRead() {
        val sealed = FamilyKey.generate().sealString("secret", "events")
        assertNull(FamilyKey.generate().openString(sealed, "events"))
    }

    @Test fun movedDataIsRejected() {
        val k = FamilyKey.generate()
        val sealed = k.sealString("hi", "loc/alice")
        assertNull(k.openString(sealed, "loc/bob"))
    }

    @Test fun tamperingIsRejected() {
        val k = FamilyKey.generate()
        val sealed = k.sealString("hello", "events").toCharArray()
        sealed[20] = if (sealed[20] == 'A') 'B' else 'A'
        assertNull(k.openString(String(sealed), "events"))
    }

    @Test fun inviteCodeRoundTrip() {
        val k = FamilyKey.generate()
        val back = FamilyKey.fromCode(FamilyKey.LINK_PREFIX + k.toCode())!!
        assertEquals(k.familyId, back.familyId)
        assertEquals(32, k.familyId.length)
        assertNotEquals(k.familyId, FamilyKey.generate().familyId)
        assertNull(FamilyKey.fromCode("not a code"))
    }

    @Test fun hkdfMatchesRfc5869Case3() {
        // RFC 5869 test case 3 (zero-length salt == 32 zero bytes for SHA-256, empty info)
        val ikm = ByteArray(22) { 0x0b }
        val okm = FamilyKey.hkdf(ikm, "", 42)
        assertEquals("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8",
            okm.joinToString("") { "%02x".format(it) })
    }
}
