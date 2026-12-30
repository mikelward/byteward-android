package com.x8bit.bitwarden.data.platform.manager.bugreport

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BugReportMaskTest {

    @Test
    fun `maskSecrets should mask secret fields of a Kotlin class and keep the others`() {
        assertMasked(
            input = "LoginRoute(email=a@example.com, password=p, w) = 1, orgIdentifier=null)",
            expected = "LoginRoute(email=a@example.com, password=•••, orgIdentifier=null)",
        )
        assertMasked(
            input = "Login(password=hunter2) failed",
            expected = "Login(password=•••) failed",
        )
        assertMasked(
            input = "[Start, Register(verificationToken=abc123, fromEmail=true), End]",
            expected = "[Start, Register(verificationToken=•••, fromEmail=true), End]",
        )
        assertMasked(
            input = "LoginView(username=bob, password=correct horse, totp=JBSWY3DP)",
            expected = "LoginView(username=bob, password=•••, totp=•••)",
        )
        assertMasked(
            input = "SshKey(privateKey=line one, unlockPin=1234, masterPasswordHash=abc)",
            expected = "SshKey(privateKey=•••, unlockPin=•••, masterPasswordHash=•••)",
        )
    }

    @Test
    fun `maskSecrets should mask card numbers to their last four digits and security codes`() {
        assertMasked(
            input = "CardView(brand=Visa, number=4111111111111111, code=123, expYear=2030)",
            expected = "CardView(brand=Visa, number=•••1111, code=•••, expYear=2030)",
        )
        assertMasked(input = "saw 4111 1111 1111 1111 twice", expected = "saw •••1111 twice")
        assertMasked(input = "amex 3782-822463-10005.", expected = "amex •••0005.")
        // Named as a card number, so masked even with a mistyped digit.
        assertMasked(
            input = """{"cardNumber":"4111111111111112","cvv":"987"}""",
            expected = """{"cardNumber":"•••1112","cvv":"•••"}""",
        )
    }

    @Test
    fun `maskSecrets should mask secret fields of JSON and keep the others`() {
        assertMasked(
            input = """{"username":"bob","password":"a\"b","totp":null,"pin":1234,"uris":[]}""",
            expected = """{"username":"bob","password":"•••","totp":null,"pin":"•••","uris":[]}""",
        )
        assertMasked(
            input = """{"access_token":"abc","token_type":"Bearer","expires_in":3600}""",
            expected = """{"access_token":"•••","token_type":"Bearer","expires_in":3600}""",
        )
        assertMasked(
            input = """"password":{"fieldType":"concealed-string","value":"p"},"id":"1"""",
            expected = """"password":"•••","id":"1"""",
        )
        assertMasked(
            input = """{"name":"Door","value":"0000","type":1},{"value":"kept","type":0}""",
            expected = """{"name":"Door","value":"•••","type":1},{"value":"kept","type":0}""",
        )
        assertMasked(
            input = """{"value":"0000","name":"Door","type":1},{"value":"kept","type":0}""",
            expected = """{"value":"•••","name":"Door","type":1},{"value":"kept","type":0}""",
        )
        assertMasked(
            input = """{"type":1,"name":"Door","value":"0000"},{"type":0,"value":"kept"}""",
            expected = """{"type":1,"name":"Door","value":"•••"},{"type":0,"value":"kept"}""",
        )
        assertMasked(
            input = """{"privateKey":[1,2,3],"id":7}""",
            expected = """{"privateKey":"•••","id":7}""",
        )
        assertMasked(
            input = """{\"code\":\"123\",\"id\":7}""",
            expected = """{\"code\":"•••",\"id\":7}""",
        )
    }

    @Test
    fun `maskSecrets should mask values cut short in an error that quotes JSON`() {
        assertMasked(
            input = """at offset 9 JSON input: .....ter2","username":"bob","password":"hun.....""",
            expected = """at offset 9 JSON input: .....•••","username":"bob","password":"•••"""",
        )
    }

    @Test
    fun `maskSecrets should mask secrets in URLs and keep the rest of the request`() {
        assertMasked(
            input = "<-- 200 https://example.com/hub?access_token=a.b&id=7 (12ms, 5-byte body)",
            expected = "<-- 200 https://example.com/hub?access_token=•••&id=7 (12ms, 5-byte body)",
        )
        assertMasked(
            input = "bitwarden://sso-callback?code=ABC&state=x",
            expected = "bitwarden://sso-callback?code=•••&state=x",
        )
        assertMasked(
            input = "https://bob:hunter2@example.com/",
            expected = "https://bob:•••@example.com/",
        )
        assertMasked(
            input = "scanned otpauth://totp/Site:bob?secret=ABC&issuer=Site ok",
            expected = "scanned otpauth://••• ok",
        )
    }

    @Test
    fun `maskSecrets should mask secrets by their shape`() {
        assertMasked(
            input = "bad cipher 2.aGVsbG8gd29ybGQhIQ==|c2VjcmV0|bWFj in vault",
            expected = "bad cipher ••• in vault",
        )
        assertMasked(input = "got eyJhbGciOi.eyJzdWIi.c2ln here", expected = "got ••• here")
        assertMasked(
            input = "hash r5CFRR+n9NQI8a525FY+0BPR0HGOjVJX0cR1KEMnIOo= sent",
            expected = "hash ••• sent",
        )
        assertMasked(
            input = "-----BEGIN PRIVATE KEY-----\nMIIE\nabc\n-----END PRIVATE KEY----- end",
            expected = "-----BEGIN PRIVATE KEY-----••• end",
        )
    }

    @Test
    fun `maskSecrets should mask other long numbers to their last four digits`() {
        assertMasked(input = "started at 1767088000000 ok", expected = "started at •••0000 ok")
        assertMasked(input = "account 123456789", expected = "account •••6789")
        assertMasked(input = "saw 4111 1111 1111 1112", expected = "saw •••1112")
    }

    @Test
    fun `maskSecrets should mask words with symbols that passwords have`() {
        assertMasked(input = "filled hunter2! in field", expected = "filled ••• in field")
        assertMasked(input = "value 'Pa\$\$word1' rejected", expected = "value '•••' rejected")
        assertMasked(input = """{"note":"x7#kQ/9z"}""", expected = """{"note":"•••"}""")
        assertMasked(input = "saw aB3&kk^z.", expected = "saw •••")
    }

    @Test
    fun `maskSecrets should mask generated passwords and passphrases with a start character`() {
        "/!\$_&+-#*".forEach { start ->
            assertMasked(input = "saw ${start}x7QkT9zLwp2aBc here", expected = "saw ••• here")
            assertMasked(input = "saw '${start}correct-horse-battery'", expected = "saw '•••'")
        }
        assertMasked(input = "saw /Correct_Horse4_Battery.", expected = "saw •••")
        assertMasked(input = "saw _x7Qk@9zLwp2aBc", expected = "saw •••")
    }

    @Test
    fun `maskSecrets should mask secrets in plain text`() {
        assertMasked(input = "Password: hunter2", expected = "Password: •••")
        assertMasked(
            input = "Password: correct horse battery staple, id 7\nnext line",
            expected = "Password: •••, id 7\nnext line",
        )
        assertMasked(input = "Token: abc123 has expired", expected = "Token: ••• has expired")
        assertMasked(input = "Authorization: Bearer abc", expected = "Authorization: •••")
    }

    @Test
    fun `maskSecrets should keep what helps to find a bug`() {
        listOf(
            "logout reason=Timeout",
            "hasUsername=true hasPassword=false item=Login",
            "Unlock with PIN: Enabled",
            "Copy TOTP automatically: Disabled",
            "Failed to decrypt value for key: bwSecureStorage:refreshToken_user",
            "partition=Card mapping=3 shipping=4",
            "LoginView(username=bob, password=, totp=null)",
            """{"error":{"code":404},"isPasswordless":false}""",
            "HTTP failed code=500",
            "processExit reason=ANR status=0 timestamp=2026-12-30T10:00:00Z",
            "Sync failed! Try again? It took 0.123456789 s",
            "id 5f0c5a1e-9b1d-4c55-8f0e-0123456789ab",
            "com.bitwarden.WrongPassword: decryption failed at step 3",
            "\tat com.x8bit.bitwarden.data.autofill.AutofillProcessorImpl.fill(Processor.kt:63)",
            "sha256 9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08",
            "    at com.example.Foo\$fill\$1.invoke(Foo.kt:12)",
            "started by AutofillProcessorImpl\$fill\$1",
            "com.example.Foo\$Bar, version 2026.11.0+4890, image/*, *.example.com, View#draw",
            "bob+shop@example.com https://example.com/a?b=c&state=d#e /data/user/0/files/log.txt",
            "opened /data/user/0/files/log1.txt in /accounts/revision-date from /vault-export",
            "field _binding, --verbose --no-daemon-mode, -> done -- ok",
            "--> GET https://vault.example.com/api/accounts/revision-date",
        )
            .forEach { assertEquals(it, maskSecrets(it)) }
    }

    /**
     * Also checks that masking twice is safe, since saved log lines are masked again when read.
     */
    private fun assertMasked(input: String, expected: String) {
        assertEquals(expected, maskSecrets(input))
        assertEquals(expected, maskSecrets(expected))
    }
}
