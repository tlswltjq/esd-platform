package com.esd.outbox

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionTemplate

class OutboxInstantDelivererTest {
    private val transactionManager = FakeTransactionManager()
    private val outboxDeliverer = mock(OutboxDeliverer::class.java)
    private val instantDeliverer = OutboxInstantDeliverer(outboxDeliverer, transactionManager)
    private val transactionTemplate = TransactionTemplate(transactionManager)

    // commit된 뒤 새 transaction에서 그 key를 남은 것이 없을 때까지 전달한다.
    @Test
    fun deliversInNewTransactionsAfterCommit() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.DELIVERED, Delivery.NOTHING)

        transactionTemplate.executeWithoutResult {
            instantDeliverer.deliverAfterCommit("k1")
            verify(outboxDeliverer, never()).deliverNextOf(key("k1"), anyValue())
        }

        verify(outboxDeliverer, times(2)).deliverNextOf(key("k1"), anyValue())
        // 업무 transaction 하나 + 전달 한 건마다 하나.
        assertEquals(3, transactionManager.begun)
        assertEquals(3, transactionManager.committed)
    }

    // 한 transaction에서 같은 key는 한 번만 전달한다.
    @Test
    fun deliversSameKeyOnce() {
        `when`(outboxDeliverer.deliverNextOf(anyValue(), anyValue())).thenReturn(Delivery.NOTHING)

        transactionTemplate.executeWithoutResult {
            instantDeliverer.deliverAfterCommit("k1")
            instantDeliverer.deliverAfterCommit("k1")
            instantDeliverer.deliverAfterCommit("k2")
        }

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
        verify(outboxDeliverer, times(1)).deliverNextOf(key("k2"), anyValue())
    }

    // rollback되면 전달하지 않는다.
    @Test
    fun skipsOnRollback() {
        assertThrows(IllegalStateException::class.java) {
            transactionTemplate.executeWithoutResult {
                instantDeliverer.deliverAfterCommit("k1")
                throw IllegalStateException("rollback")
            }
        }

        verify(outboxDeliverer, never()).deliverNextOf(anyValue(), anyValue())
    }

    // 전달하지 못하면 멈춘다.
    @Test
    fun stopsWhenPostponed() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.POSTPONED)

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
    }

    // 한 번에 10건까지만 전달한다.
    @Test
    fun deliversAtMostTen() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.DELIVERED)

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }

        verify(outboxDeliverer, times(10)).deliverNextOf(key("k1"), anyValue())
    }

    // 전달 중 예외가 나도 밖으로 내지 않는다.
    @Test
    fun swallowsException() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenThrow(IllegalStateException("db"))

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
        assertEquals(1, transactionManager.rolledBack)
    }

    // transaction 밖에서는 등록하지 않는다.
    @Test
    fun ignoresOutsideTransaction() {
        instantDeliverer.deliverAfterCommit("k1")

        verify(outboxDeliverer, never()).deliverNextOf(anyValue(), anyValue())
    }

    // Mockito의 matcher는 null을 돌려준다. Kotlin의 null 아닌 parameter에 넘기려고 감싼다.
    private fun key(value: String): String = ArgumentMatchers.eq(value) ?: value

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyValue(): T = ArgumentMatchers.any<T>() as T

    // DB 없이 transaction의 시작, 중단(suspend), commit, rollback만 센다.
    private class FakeTransactionManager : AbstractPlatformTransactionManager() {
        var begun = 0
        var committed = 0
        var rolledBack = 0
        private var active = false

        override fun doGetTransaction(): Any = Any()

        override fun isExistingTransaction(transaction: Any): Boolean = active

        override fun doBegin(transaction: Any, definition: TransactionDefinition) {
            active = true
            begun++
        }

        override fun doSuspend(transaction: Any): Any {
            active = false
            return true
        }

        override fun doResume(transaction: Any?, suspendedResources: Any) {
            active = true
        }

        override fun doCommit(status: DefaultTransactionStatus) {
            committed++
        }

        override fun doRollback(status: DefaultTransactionStatus) {
            rolledBack++
        }

        override fun doCleanupAfterCompletion(transaction: Any) {
            active = false
        }
    }
}
