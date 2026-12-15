package com.esd.studio.api

// 로그인은 했지만 창작자 계정이 아니다.
class CreatorOnlyException : RuntimeException("CREATOR_ONLY")
