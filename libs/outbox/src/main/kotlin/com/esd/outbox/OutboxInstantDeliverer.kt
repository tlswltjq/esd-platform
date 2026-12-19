package com.esd.outbox

import java.time.Instant
import java.time.temporal.ChronoUnit
import org.slf4j.LoggerFactory
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate

// outbox에 넣은 것을 그 transaction이 commit된 직후 한 번 바로 전달한다(instant = 즉시).
// relay의 주기를 기다리지 않게 하려는 것이다. 서비스는 이 class를 호출하지 않는다. OutboxStore.append가 등록한다.
// esd.outbox.enabled=false(주기 실행 끔)여도 이 전달은 한다.
//
// 전달은 요청을 처리하던 thread에서 한다. 응답은 받는 쪽의 답(또는 타임아웃)까지 기다린 뒤 나간다.
// 전달하는 동안 앞 transaction의 DB 연결이 아직 반납되지 않아 연결을 둘 쥔다.
// 실패해도 예외를 밖으로 내지 않는다. 업무 변경은 이미 commit됐고, 남은 것은 relay가 전달한다.
class OutboxInstantDeliverer(
    private val outboxDeliverer: OutboxDeliverer,
    transactionManager: PlatformTransactionManager,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // commit 직후에는 앞 transaction의 자원이 thread에 아직 묶여 있다. 새 transaction을 따로 연다.
    private val newTransaction = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    // 지금 transaction이 commit되면 그 key를 전달하도록 등록한다. 한 transaction에서 같은 key는 한 번만 등록된다.
    // transaction 밖에서 넣은 것은 등록하지 않는다. relay가 전달한다.
    fun deliverAfterCommit(key: String) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return
        }
        val registered = TransactionSynchronizationManager.getSynchronizations().filterIsInstance<AfterCommit>().firstOrNull()
        val afterCommit = registered ?: AfterCommit().also { TransactionSynchronizationManager.registerSynchronization(it) }
        afterCommit.keys.add(key)
    }

    // 그 key에 남은 것을 넣은 순서대로 지금 전달한다. 한 건마다 transaction 하나다.
    // 전달할 것이 없거나 전달하지 못하면 멈춘다. 한 번에 10건까지만 한다.
    private fun deliver(key: String) {
        try {
            repeat(LIMIT) {
                // DB(timestamptz)는 마이크로초까지 담는다.
                val now = Instant.now().truncatedTo(ChronoUnit.MICROS)
                val delivery = newTransaction.execute { outboxDeliverer.deliverNextOf(key, now) }
                if (delivery == Delivery.NOTHING || delivery == Delivery.POSTPONED) {
                    return
                }
            }
        } catch (e: Exception) {
            // 전달 결과를 적지 못했다(DB 오류 등). relay가 다시 전달한다.
            log.warn("outbox 즉시 전달에 실패했다. key={} {}", key, e.javaClass.simpleName)
        }
    }

    // transaction 하나에 하나 등록되는 동기화 객체. 그 transaction에서 넣은 key를 모아 두었다가 commit 뒤 전달한다.
    private inner class AfterCommit : TransactionSynchronization {
        val keys = LinkedHashSet<String>()

        override fun afterCommit() {
            keys.forEach { deliver(it) }
        }
    }

    private companion object {
        const val LIMIT = 10
    }
}
