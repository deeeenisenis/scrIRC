package com.scrirc.app.ui.onboarding

import com.scrirc.app.data.HostFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnboardingLogicTest {

    @Test
    fun validNickAcceptsCleanNamesAndRejectsUnsafeInput() {
        assertEquals("denis", OnboardingViewModel.validNick("  denis "))
        assertEquals("кириллица", OnboardingViewModel.validNick("кириллица"))
        assertEquals("nick_1", OnboardingViewModel.validNick("nick_1"))

        assertNull(OnboardingViewModel.validNick(""))
        assertNull(OnboardingViewModel.validNick("   "))
        assertNull(OnboardingViewModel.validNick("bad nick"))
        assertNull(OnboardingViewModel.validNick("bad\tnick"))
        assertNull(OnboardingViewModel.validNick("a,b"))
        assertNull(OnboardingViewModel.validNick("a:b"))
        // Status prefixes would be silently stripped by the sanitizer; reject instead.
        assertNull(OnboardingViewModel.validNick("@denis"))
    }

    @Test
    fun normalizeHostStripsSchemeAndPathAndValidates() {
        assertEquals("irc.libera.chat", OnboardingViewModel.normalizeHost("  IRC://irc.libera.chat/ "))
        assertEquals("example.org", OnboardingViewModel.normalizeHost("example.org"))
        assertEquals("localhost", OnboardingViewModel.normalizeHost("localhost"))
        // Ports are not part of the host; the engine picks the endpoint itself.
        assertNull(OnboardingViewModel.normalizeHost("ircs://irc.example.org:6697"))

        assertNull(OnboardingViewModel.normalizeHost(""))
        assertNull(OnboardingViewModel.normalizeHost("   "))
        assertNull(OnboardingViewModel.normalizeHost("bad host"))
        assertNull(OnboardingViewModel.normalizeHost("-bad.org"))
        assertNull(OnboardingViewModel.normalizeHost("a..b"))
    }

    @Test
    fun parsesFullWebSocketAddressAndRejectsUnsafeUrls() {
        assertEquals(
            "wss://irc.example.org:8443/irc?token=a%2Fb",
            HostFormat.parseServerAddress("WSS://IRC.example.org:8443/irc?token=a%2Fb")?.webSocketUrl,
        )
        assertEquals("irc.example.org", HostFormat.parseServerAddress("wss://irc.example.org/irc")?.host)
        assertNull(HostFormat.parseServerAddress("wss://user@irc.example.org/irc"))
        assertNull(HostFormat.parseServerAddress("ftp://irc.example.org/irc"))
        assertNull(HostFormat.parseServerAddress("wss://irc.example.org:70000/irc"))
    }
}
