package com.esd.outbox

// 전달 결과를 듣는 쪽이다. 서비스가 필요할 때만 구현해 bean으로 등록한다. 없어도 된다.
// 전달 결과에 따라 업무 상태를 바꿔야 할 때 쓴다(예: 출시 요청을 COMPLETED나 FAILED로).
// 두 메서드는 outbox 행에 결과를 적는 것과 같은 transaction 안에서 호출된다. 업무 상태와 outbox 행이 함께 바뀐다.
// 여기서 예외를 던지면 그 transaction이 되돌려지고, 그 건은 끝나지 않은 채 남아 다시 전달된다.
// 모든 종류(type)의 결과가 오므로 구현은 자기가 맡은 type인지 먼저 확인한다.
interface OutboxListener {
    // 전달에 성공했다. reply는 OutboxSender.send가 돌려준 값이다.
    fun delivered(message: OutboxMessage, reply: String?) {}

    // 받는 쪽이 4xx로 거절했다. 다시 전달하지 않는다.
    fun rejected(message: OutboxMessage, status: Int) {}
}
