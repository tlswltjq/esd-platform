package com.esd.outbox

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.slf4j.LoggerFactory
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate

// outbox에 넣은 것을 그 transaction이 commit된 직후 한 번 바로 전달한다(instant = 즉시).
// relay의 주기를 기다리지 않게 하려는 것이다. OutboxStore.append가 등록하므로 서비스는 이것을 위해 이 class를 호출하지 않는다(서비스가 직접 쓰는 것은 deliverNow뿐이다).
// esd.outbox.enabled=false(주기 실행 끔)여도 이 전달은 한다.
//
// 전달은 요청을 처리하던 thread가 아니라 이 class의 thread에서 한다.
//   commit 직후의 요청 thread는 앞 transaction의 DB 연결을 아직 반납하지 않았다. 거기서 전달하면 연결을 둘 쥔 채 받는 쪽의 답을 기다린다.
//   동시 요청이 connection pool 크기에 이르면 모두 둘째 연결을 기다리며 멈춘다. 그래서 다른 thread에 넘긴다.
//   응답은 받는 쪽을 기다리지 않고 나간다. 응답이 나간 시점에 전달이 끝났다는 보장은 없다.
// thread는 2개, 대기열은 100건이다. 대기열이 가득 차면 버린다. 버린 것과 실패한 것은 relay가 전달한다.
class OutboxInstantDeliverer(
    private val outboxDeliverer: OutboxDeliverer,
    private val transactionTemplate: TransactionTemplate,
    private val clock: Clock,
) : AutoCloseable {
    private val log = LoggerFactory.getLogger(javaClass)

    private val threadNumber = AtomicInteger()

    // 넘겼지만 아직 끝나지 않은 전달의 수.
    private val waiting = AtomicInteger()
    private val executor: ExecutorService = ThreadPoolExecutor(
        THREADS,
        THREADS,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(QUEUE),
        { task -> Thread(task, "outbox-instant-${threadNumber.incrementAndGet()}").apply { isDaemon = true } },
        // 대기열이 가득 찼다. 버린다. relay가 전달한다.
        { _, _ -> waiting.decrementAndGet() },
    )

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

    // 넘긴 전달이 모두 끝날 때까지 기다린다. 끝났으면 true, 시간 안에 끝나지 않았으면 false다.
    // 업무 코드는 쓰지 않는다. 테스트가 응답 뒤의 전달 결과를 확인하기 전에 쓴다.
    fun awaitIdle(timeout: Duration): Boolean {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (waiting.get() > 0) {
            if (System.nanoTime() > deadline) {
                return false
            }
            Thread.sleep(5)
        }
        return true
    }

    // 서비스가 내려갈 때 Spring이 호출한다. 새 전달을 받지 않고, 하던 전달은 잠깐 기다린다. 못 끝낸 것은 relay가 전달한다.
    override fun close() {
        executor.shutdown()
        if (!executor.awaitTermination(CLOSE_WAIT_SECONDS, TimeUnit.SECONDS)) {
            executor.shutdownNow()
        }
    }

    // 그 key에 남은 것을 호출한 thread에서 지금 전달하고, 끝난 뒤에 돌아온다. 실패해도 예외를 내지 않는다.
    // 그 key의 건을 다른 곳(이 class의 thread, relay)에서 전달하는 중이면 끝나기를 기다린다. 건너뛰지 않는다.
    // 돌아왔을 때 그 key에 남은 것이 있으면 받는 쪽이 받지 못한 것이다.
    // 서비스가 "앞의 것이 전달된 뒤에만 다음 일을 할 수 있을 때" 쓴다. transaction 밖에서 호출한다. 한 건마다 transaction 하나를 연다.
    fun deliverNow(key: String) = deliver(key) { now -> outboxDeliverer.deliverNextOfWaiting(key, now) }

    // 그 key에 남은 것을 넣은 순서대로 지금 전달한다. 한 건마다 transaction 하나다.
    // 전달할 것이 없거나 전달하지 못하면 멈춘다. 한 번에 10건까지만 한다.
    private fun deliver(key: String, deliverNext: (Instant) -> Delivery) {
        try {
            repeat(LIMIT) {
                // DB(timestamptz)는 마이크로초까지 담는다.
                val now = Instant.now(clock).truncatedTo(ChronoUnit.MICROS)
                val delivery = transactionTemplate.execute { deliverNext(now) }
                if (delivery == Delivery.NOTHING || delivery == Delivery.POSTPONED) {
                    return
                }
            }
        } catch (e: Exception) {
            // 전달 결과를 적지 못했다(DB 오류 등). relay가 다시 전달한다.
            log.warn("outbox 즉시 전달에 실패했다. key={} {}", key, e.javaClass.simpleName)
        }
    }

    // transaction 하나에 하나 등록되는 동기화 객체. 그 transaction에서 넣은 key를 모아 두었다가 commit 뒤 전달 thread에 넘긴다.
    private inner class AfterCommit : TransactionSynchronization {
        val keys = LinkedHashSet<String>()

        override fun afterCommit() {
            keys.forEach { key ->
                waiting.incrementAndGet()
                executor.execute {
                    try {
                        // relay나 다른 thread가 같은 행을 잡고 있으면 건너뛴다(for update skip locked). 같은 건을 함께 보내지 않는다.
                        deliver(key) { now -> outboxDeliverer.deliverNextOf(key, now) }
                    } finally {
                        waiting.decrementAndGet()
                    }
                }
            }
        }
    }

    private companion object {
        const val LIMIT = 10
        const val THREADS = 2
        const val QUEUE = 100
        const val CLOSE_WAIT_SECONDS = 5L
    }
}
