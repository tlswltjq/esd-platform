package com.esd.e2e

import java.io.File
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// 서비스 하나를 실행 jar로 띄운 프로세스. 설정은 운영과 같이 환경 변수로 준다.
class ServiceProcess(
    private val name: String,
    private val jar: String,
    private val env: Map<String, String>,
) {
    val port: Int = ServerSocket(0).use { it.localPort }
    val url: String get() = "http://127.0.0.1:$port"
    private val log = File(System.getProperty("e2e.log.dir"), "$name.log")
    private lateinit var process: Process

    fun start() {
        check(File(jar).isFile) { "$jar 가 없다. 서비스의 bootJar를 먼저 만들어야 한다." }
        log.parentFile.mkdirs()
        val java = File(System.getProperty("java.home"), "bin/java").path
        val builder = ProcessBuilder(java, "-Xmx256m", "-jar", jar)
        builder.environment().putAll(env)
        builder.environment()["SERVER_PORT"] = port.toString()
        builder.redirectErrorStream(true)
        builder.redirectOutput(log)
        process = builder.start()
        Runtime.getRuntime().addShutdownHook(Thread { process.destroy() })
    }

    // /actuator/health가 200으로 답할 때까지 기다린다. 뜨다가 죽었거나 시간 안에 뜨지 않으면 로그의 끝을 붙여 실패한다.
    fun awaitUp() {
        val client = HttpClient.newHttpClient()
        val request = HttpRequest.newBuilder(URI.create("$url/actuator/health")).timeout(Duration.ofSeconds(2)).build()
        val deadline = System.nanoTime() + STARTUP_TIMEOUT.toNanos()
        while (System.nanoTime() < deadline) {
            check(process.isAlive) { "$name 이 뜨다가 끝났다.\n${logTail()}" }
            val up = try {
                client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200
            } catch (e: Exception) {
                false
            }
            if (up) {
                return
            }
            Thread.sleep(300)
        }
        error("$name 이 ${STARTUP_TIMEOUT.seconds}초 안에 뜨지 않았다.\n${logTail()}")
    }

    // 지표(/actuator/prometheus)의 본문. 수집기처럼 토큰 없이 읽는다.
    fun metrics(): String {
        val request = HttpRequest.newBuilder(URI.create("$url/actuator/prometheus")).timeout(Duration.ofSeconds(5)).build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() == 200) { "$name 의 지표를 읽지 못했다. status=${response.statusCode()}" }
        return response.body()
    }

    private fun logTail(): String = log.readLines().takeLast(60).joinToString("\n")

    companion object {
        private val STARTUP_TIMEOUT: Duration = Duration.ofSeconds(180)
    }
}
