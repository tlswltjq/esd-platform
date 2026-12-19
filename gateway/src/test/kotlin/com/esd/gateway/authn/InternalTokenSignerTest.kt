package com.esd.gateway.authn

import com.nimbusds.jose.crypto.MACVerifier
import com.nimbusds.jwt.SignedJWT
import java.time.Clock
import java.util.Base64
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

// Spring을 쓰지 않는다.
class InternalTokenSignerTest {
    private val keyA = Base64.getEncoder().encodeToString(ByteArray(32) { 1 })
    private val keyB = Base64.getEncoder().encodeToString(ByteArray(32) { 2 })

    @Test
    @DisplayName("받는 서비스마다 대상(aud)과 키가 다르다. 한 서비스의 키로는 다른 서비스에게 간 토큰이 확인되지 않는다")
    fun signsPerService() {
        val caller = Caller(accountId = "usr_00000000000000000000000000000001", accountType = "MEMBER")
        val forAuth = SignedJWT.parse(InternalTokenSigner("auth", "k-auth", keyA, Clock.systemUTC()).sign(caller))
        val forOrder = SignedJWT.parse(InternalTokenSigner("order", "k-order", keyB, Clock.systemUTC()).sign(caller))

        assertEquals(listOf("auth"), forAuth.jwtClaimsSet.audience)
        assertEquals("k-auth", forAuth.header.keyID)
        assertEquals(listOf("order"), forOrder.jwtClaimsSet.audience)
        assertTrue(forAuth.verify(MACVerifier(Base64.getDecoder().decode(keyA))))
        assertFalse(forOrder.verify(MACVerifier(Base64.getDecoder().decode(keyA))))
    }

    @Test
    @DisplayName("키 식별자가 비었거나, 키가 base64가 아니거나, 32바이트보다 짧으면 만들 수 없다. 메시지에 키 값을 싣지 않는다")
    fun refusesBadKeys() {
        val shortKey = Base64.getEncoder().encodeToString(ByteArray(31) { 1 })
        val notBase64 = "not base64 !!"

        assertThrows(IllegalArgumentException::class.java) { InternalTokenSigner("auth", " ", keyA, Clock.systemUTC()) }
        listOf(shortKey, notBase64, "").forEach { key ->
            val e = assertThrows(IllegalArgumentException::class.java) { InternalTokenSigner("auth", "k", key, Clock.systemUTC()) }
            if (key.isNotEmpty()) {
                assertFalse(e.message!!.contains(key), e.message)
            }
        }
    }
}
