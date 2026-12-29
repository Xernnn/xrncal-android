package com.xern.xrncal.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/** The links in an event's notes. The laptop's text-links.test.ts holds the same samples. */
class TextLinksTest {
    private val samples = listOf(
        "Agenda: https://example.com/a?b=1#c." to listOf("https://example.com/a?b=1#c"),
        "(see https://example.com/wiki/Tea_(drink)), or HTTP://Example.com" to listOf("https://example.com/wiki/Tea_(drink)", "http://example.com"),
        "www.example.com/menu, www.no and awww.example.com" to listOf("https://www.example.com/menu"),
        "Thực đơn: https://example.com/phở?q=bò!" to listOf("https://example.com/phở?q=bò"),
        "twice https://example.com https://example.com" to listOf("https://example.com"),
        "[https://bank.example](https://evil.example/x)" to listOf("https://bank.example", "https://evil.example/x"),
        "<a href=\"https://evil.example/?a=1&amp;b=2\">https://bank.example</a>" to listOf("https://evil.example/?a=1&b=2", "https://bank.example"),
        "mailto:alex@example.com?attach=/etc/passwd or tel:+61-2-5550-1234" to listOf("mailto:alex@example.com", "tel:+61-2-5550-1234"),
        "https://example.com:8443/x" to listOf("https://example.com:8443/x"),
        // A lookalike letter shows as what it is.
        "https://ex\u0430mple.com/login" to listOf("https://xn--exmple-4nf.com/login"),
        // One site made to read as another, and what is never opened.
        "https://bank.example@evil.example/" to emptyList(),
        "https://bank%2eexample/ https:///x https://" to emptyList(),
        "file:///etc/passwd javascript:alert(1) intent://x#Intent;end smb://nas/share content://a/1 data:text/html,x" to emptyList(),
        "ftp://example.com xhttps://example.com tel:*%2306%23 tel:12 mailto:alex mailto:a%0ab@example.com" to emptyList(),
        "https://example.com\\@evil.example" to listOf("https://example.com"),
        "https://example.com/a\u202egpj.exe" to listOf("https://example.com/a"),
        // A row of brackets nobody opened: counted once, not again for each one taken off.
        "https://example.com/a" + ")".repeat(100_000) to listOf("https://example.com/a"),
        "https://example.com/((a" + ")".repeat(100_000) + "." to listOf("https://example.com/((a))"),
        "Hotel: 555 1234, 3pm. No links here" to emptyList(),
        "" to emptyList(),
    )

    @Test(timeout = 5_000)
    fun findsWhatTheLaptopFinds() {
        for ((text, links) in samples) assertEquals(text, links, TextLinks.of(text))
    }

    @Test
    fun aHostThatWouldReadAsAnotherIsLeftOut() {
        // An address written as one number, and a letter that is one site by the old rule and another by the new.
        assertEquals(emptyList<String>(), TextLinks.of("http://2130706433/ http://0x7f.1/ https://fa\u00df.example/ http\u017f://example.com"))
        assertEquals(listOf("http://192.0.2.7/x"), TextLinks.of("http://192.0.2.7/x"))
    }

    @Test
    fun anAddressTooLongToBeOneIsLeftOut() = assertEquals(emptyList<String>(), TextLinks.of("https://example.com/" + "a".repeat(4000)))

    @Test
    fun aLinkIsShownWithItsWholeHostHoweverLongTheRest() {
        val host = "https://" + "login.".repeat(12) + "example.com"
        assertEquals(host + "/" + "a".repeat(59) + "…", TextLinks.shown(host + "/" + "a".repeat(100)))
        assertEquals("https://example.com/a", TextLinks.shown("https://example.com/a"))
        assertEquals("mailto:alex@example.com", TextLinks.shown("mailto:alex@example.com"))
    }
}
