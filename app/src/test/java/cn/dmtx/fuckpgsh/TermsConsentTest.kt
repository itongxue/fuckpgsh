package cn.dmtx.fuckpgsh

import org.junit.Assert.*
import org.junit.Test

class TermsConsentTest {
    @Test fun allThreeActionsAreRequired(){
        val phrase=TermsConsent.phrase
        assertFalse(TermsConsent.ready(false,true,phrase))
        assertFalse(TermsConsent.ready(true,false,phrase))
        assertFalse(TermsConsent.ready(true,true,"我同意"))
        assertFalse(TermsConsent.ready(true,true,""))
        assertTrue(TermsConsent.ready(true,true,phrase))
    }
}
