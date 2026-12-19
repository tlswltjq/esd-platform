package com.esd.outbox

import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.AbstractPlatformTransactionManager
import org.springframework.transaction.support.DefaultTransactionStatus
import org.springframework.transaction.support.TransactionTemplate

class OutboxInstantDelivererTest {
    private val transactionManager = FakeTransactionManager()
    private val outboxDeliverer = mock(OutboxDeliverer::class.java)
    private val transactionTemplate = TransactionTemplate(transactionManager)
    private val instantDeliverer = OutboxInstantDeliverer(outboxDeliverer, transactionTemplate, Clock.systemUTC())

    // 전달은 다른 thread에서 한다. 닫으면 넘긴 전달이 끝날 때까지 기다리므로, 닫은 뒤에 확인한다.
    private fun awaitDeliveries() = instantDeliverer.close()

    // commit된 뒤 다른 thread에서 그 key를 남은 것이 없을 때까지 전달한다.
    @Test
    fun deliversOnAnotherThreadAfterCommit() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.DELIVERED, Delivery.NOTHING)

        transactionTemplate.executeWithoutResult {
            instantDeliverer.deliverAfterCommit("k1")
            verify(outboxDeliverer, never()).deliverNextOf(key("k1"), anyValue())
        }
        awaitDeliveries()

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
        awaitDeliveries()

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
        verify(outboxDeliverer, times(1)).deliverNextOf(key("k2"), anyValue())
    }

    // deliverNow는 호출한 thread에서 기다리는 방식으로 전달하고, 끝난 뒤에 돌아온다.
    @Test
    fun deliverNowDeliversOnCallerThreadWaiting() {
        `when`(outboxDeliverer.deliverNextOfWaiting(key("k1"), anyValue())).thenReturn(Delivery.DELIVERED, Delivery.NOTHING)

        instantDeliverer.deliverNow("k1")

        // 다른 thread를 기다리지 않고 바로 확인한다.
        verify(outboxDeliverer, times(2)).deliverNextOfWaiting(key("k1"), anyValue())
        verify(outboxDeliverer, never()).deliverNextOf(anyValue(), anyValue())
        assertEquals(2, transactionManager.committed)
    }

    // deliverNow는 실패해도 예외를 내지 않는다.
    @Test
    fun deliverNowSwallowsFailure() {
        `when`(outboxDeliverer.deliverNextOfWaiting(key("k1"), anyValue())).thenThrow(IllegalStateException("db"))

        instantDeliverer.deliverNow("k1")

        verify(outboxDeliverer, times(1)).deliverNextOfWaiting(key("k1"), anyValue())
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
        awaitDeliveries()

        verify(outboxDeliverer, never()).deliverNextOf(anyValue(), anyValue())
    }

    // 전달하지 못하면 멈춘다.
    @Test
    fun stopsWhenPostponed() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.POSTPONED)

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }
        awaitDeliveries()

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
    }

    // 한 번에 10건까지만 전달한다.
    @Test
    fun deliversAtMostTen() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenReturn(Delivery.DELIVERED)

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }
        awaitDeliveries()

        verify(outboxDeliverer, times(10)).deliverNextOf(key("k1"), anyValue())
    }

    // 전달 중 예외가 나도 밖으로 내지 않는다.
    @Test
    fun swallowsException() {
        `when`(outboxDeliverer.deliverNextOf(key("k1"), anyValue())).thenThrow(IllegalStateException("db"))

        transactionTemplate.executeWithoutResult { instantDeliverer.deliverAfterCommit("k1") }
        awaitDeliveries()

        verify(outboxDeliverer, times(1)).deliverNextOf(key("k1"), anyValue())
        assertEquals(1, transactionManager.rolledBack)
    }

    // transaction 밖에서는 등록하지 않는다.
    @Test
    fun ignoresOutsideTransaction() {
        instantDeliverer.deliverAfterCommit("k1")
        awaitDeliveries()

        verify(outboxDeliverer, never()).deliverNextOf(anyValue(), anyValue())
    }

    // Mockito의 matcher는 null을 돌려준다. Kotlin의 null 아닌 parameter에 넘기려고 감싼다.
    private fun key(value: String): String = ArgumentMatchers.eq(value) ?: value

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyValue(): T = ArgumentMatchers.any<T>() as T

    // DB 없이 transaction의 시작, 중단(suspend), commit, rollback만 센다.
    private class FakeTransactionManager : AbstractPlatformTransactionManager() {
        private val begunCount = AtomicInteger()
        private val committedCount = AtomicInteger()
        private val rolledBackCount = AtomicInteger()
        val begun get() = begunCount.get()
        val committed get() = committedCount.get()
        val rolledBack get() = rolledBackCount.get()
        private val activeOnThread = ThreadLocal.withInitial { false }
        private var active: Boolean
            get() = activeOnThread.get()
            set(value) = activeOnThread.set(value)

        override fun doGetTransaction(): Any = Any()

        override fun isExistingTransaction(transaction: Any): Boolean = active

        override fun doBegin(transaction: Any, definition: TransactionDefinition) {
            active = true
            begunCount.incrementAndGet()
        }

        override fun doSuspend(transaction: Any): Any {
            active = false
            return true
        }

        override fun doResume(transaction: Any?, suspendedResources: Any) {
            active = true
        }

        override fun doCommit(status: DefaultTransactionStatus) {
            committedCount.incrementAndGet()
        }

        override fun doRollback(status: DefaultTransactionStatus) {
            rolledBackCount.incrementAndGet()
        }

        override fun doCleanupAfterCompletion(transaction: Any) {
            active = false
        }
    }
}
