package ee.tlu.partnerservice

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication
import org.springframework.scheduling.annotation.EnableScheduling

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
class PartnerServiceApplication

fun main(args: Array<String>) {
    runApplication<PartnerServiceApplication>(*args)
}
