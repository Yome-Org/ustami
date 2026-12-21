package org.ustami

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class UstamiApiApplication

fun main(args: Array<String>) {
	runApplication<UstamiApiApplication>(*args)
}
