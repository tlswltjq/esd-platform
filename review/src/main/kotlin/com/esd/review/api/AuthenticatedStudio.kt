package com.esd.review.api

// 내부 토큰으로 확인한, 이 요청을 보낸 studio 서비스. 컨트롤러 메서드가 이 타입의 파라미터를 받으면
// AuthenticatedStudioResolver가 내부 토큰을 확인해 채운다. 확인에 실패하거나 studio가 아니면 컨트롤러는 불리지 않는다.
// 담을 값은 없다. 이 타입을 받았다는 것이 "studio가 불렀다"는 뜻이다.
class AuthenticatedStudio
