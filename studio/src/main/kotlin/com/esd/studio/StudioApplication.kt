package com.esd.studio

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class StudioApplication

fun main(args: Array<String>) {
    runApplication<StudioApplication>(*args)
}
