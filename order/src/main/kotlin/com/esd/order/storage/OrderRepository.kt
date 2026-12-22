package com.esd.order.storage

import com.esd.order.domain.AccountId
import com.esd.order.domain.DuplicateOrderRequestException
import com.esd.order.domain.Order
import com.esd.order.domain.OrderId
import com.esd.order.domain.OrderPage
import com.esd.order.domain.OrderPaymentState
import com.esd.order.domain.OrderStatus
import com.esd.order.domain.PageQuery
import com.esd.order.domain.PaymentId
import java.time.Instant
import org.hibernate.exception.ConstraintViolationException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Repository

// Data Access 레이어. 주문의 저장소다(store = 저장소). table orders를 읽고 쓴다.
// domain 값(Order)을 받고 돌려준다. Entity와 JPA repository는 이 패키지 밖에서 쓰지 않는다.
@Repository
class OrderRepository(
    private val orderJpaRepository: OrderJpaRepository,
) {
    // 새 주문을 저장한다. 같은 멱등 키의 주문이 이미 있으면 DuplicateOrderRequestException이다.
    fun append(order: Order) {
        val entity = OrderEntity(
            orderId = order.id.value,
            buyerId = order.buyerId.value,
            requestId = order.requestId,
            productCode = order.productCode,
            title = order.title,
            contentVersion = order.contentVersion,
            amount = order.amount,
            currency = order.currency,
            status = order.status.name,
            createdAt = order.createdAt,
            expiresAt = order.expiresAt,
        )
        try {
            // 유일 제약 위반을 여기서 알아채려고 바로 DB에 보낸다. 이 저장 하나가 트랜잭션이다.
            orderJpaRepository.saveAndFlush(entity)
        } catch (e: DataIntegrityViolationException) {
            val violated = (e.cause as? ConstraintViolationException)?.constraintName.orEmpty()
            if (violated.contains(OrderEntity.UNIQUE_REQUEST_CONSTRAINT)) {
                throw DuplicateOrderRequestException()
            }
            throw e
        }
    }

    // 그 구매자가 그 멱등 키로 만든 주문. 많아야 하나다.
    fun findByRequest(buyerId: AccountId, requestId: String): Order? =
        orderJpaRepository.findByBuyerIdAndRequestId(buyerId.value, requestId)?.toOrder()

    // 그 구매자의 주문 하나.
    fun find(orderId: OrderId, buyerId: AccountId): Order? =
        orderJpaRepository.findByOrderIdAndBuyerId(orderId.value, buyerId.value)?.toOrder()

    // 그 구매자의 주문을 최근 순으로 한 페이지 읽는다. 생성 시각이 같으면 id 역순이다.
    fun findPage(buyerId: AccountId, query: PageQuery): OrderPage {
        val sort = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("orderId"))
        val page = orderJpaRepository.findByBuyerId(buyerId.value, PageRequest.of(query.page, query.size, sort))
        return OrderPage(page.content.map { it.toOrder() }, query.page, query.size, page.totalElements)
    }

    // 주문의 지금 상태와 그 주문을 잡은 결제.
    fun findPaymentState(orderId: OrderId): OrderPaymentState? =
        orderJpaRepository.findById(orderId.value).map { it.toPaymentState() }.orElse(null)

    // 그 구매자의 주문일 때만 돌려준다.
    fun findPaymentState(orderId: OrderId, buyerId: AccountId): OrderPaymentState? =
        orderJpaRepository.findByOrderIdAndBuyerId(orderId.value, buyerId.value)?.toPaymentState()

    // 아래 다섯은 "지금 상태를 보고 바꾼다"를 DB의 한 문장(조건부 update)으로 한다.
    // 같은 주문에 동시에 온 전환은 먼저 닿은 하나만 통과한다. 바꿨으면 true다.

    // 그 구매자의 PENDING이고 만료 전인 주문을 그 결제의 몫으로 잡는다(PAYMENT_PROCESSING).
    fun admitIfPending(orderId: OrderId, buyerId: AccountId, paymentId: PaymentId, now: Instant): Boolean =
        orderJpaRepository.admitIfPending(orderId.value, buyerId.value, paymentId.value, now) == 1

    // 그 구매자의 주문이 앞 결제들(replaces) 가운데 하나로 결제 중이고 만료 전이면 새 결제의 몫으로 바꿔 잡는다. 상태는 그대로 PAYMENT_PROCESSING이다.
    fun replacePayment(orderId: OrderId, buyerId: AccountId, replaces: List<PaymentId>, paymentId: PaymentId, now: Instant): Boolean =
        orderJpaRepository.replacePayment(orderId.value, buyerId.value, replaces.map { it.value }, paymentId.value, now) == 1

    // 그 결제로 결제 중인 주문을 PAID나 FAILED로 끝낸다.
    fun closeIfProcessing(orderId: OrderId, paymentId: PaymentId, status: OrderStatus): Boolean =
        orderJpaRepository.closeIfProcessing(orderId.value, paymentId.value, status.name) == 1

    // 그 결제로 결제 중인 주문을 PENDING으로 되돌린다. 결제 id를 비운다.
    fun reopenIfProcessing(orderId: OrderId, paymentId: PaymentId): Boolean =
        orderJpaRepository.reopenIfProcessing(orderId.value, paymentId.value) == 1

    // 만료 시각이 지난 PENDING 주문을 모두 EXPIRED로 바꾼다. 바꾼 수를 돌려준다.
    fun expirePending(now: Instant): Int = orderJpaRepository.expirePending(now)

    private fun OrderEntity.toPaymentState(): OrderPaymentState =
        OrderPaymentState(OrderStatus.valueOf(status), paymentId?.let { PaymentId(it) })

    private fun OrderEntity.toOrder(): Order = Order(
        id = OrderId(orderId),
        buyerId = AccountId(buyerId),
        requestId = requestId,
        productCode = productCode,
        title = title,
        contentVersion = contentVersion,
        amount = amount,
        currency = currency,
        status = OrderStatus.valueOf(status),
        createdAt = createdAt,
        expiresAt = expiresAt,
    )
}
