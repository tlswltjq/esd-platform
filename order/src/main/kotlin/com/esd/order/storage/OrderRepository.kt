package com.esd.order.storage

import com.esd.order.domain.AccountId
import com.esd.order.domain.DuplicateOrderRequestException
import com.esd.order.domain.Order
import com.esd.order.domain.OrderId
import com.esd.order.domain.OrderPage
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

    // 행을 잠그고 읽는다(select ... for update). 트랜잭션이 끝날 때까지 같은 주문의 다른 전환과 만료는 여기서 기다린다.
    // 잠금 조회라 지금 값을 본다. 구매자는 가리지 않는다. 호출한 쪽이 확인한다.
    fun lock(orderId: OrderId): Order? = orderJpaRepository.findForUpdate(orderId.value)?.toOrder()

    // 바뀔 수 있는 값(상태, 주문을 잡은 결제, PAID가 된 시각)을 저장한다. lock으로 잠근 주문을 같은 트랜잭션에서 넘긴다.
    fun update(order: Order) {
        val entity = orderJpaRepository.findById(order.id.value).orElseThrow { IllegalStateException("잠근 주문이 없다") }
        entity.status = order.status.name
        entity.paymentId = order.paymentId?.value
        entity.paidAt = order.paidAt
    }

    // 만료 시각이 지난 PENDING 주문을 모두 EXPIRED로 바꾼다. 바꾼 수를 돌려준다.
    fun expirePending(now: Instant): Int = orderJpaRepository.expirePending(now)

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
        paymentId = paymentId?.let { PaymentId(it) },
        paidAt = paidAt,
    )
}
