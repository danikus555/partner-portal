package ee.tlu.partnerservice.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

/** Clean architecture rules, enforced on every build. */
@AnalyzeClasses(packages = ["ee.tlu.partnerservice", "ee.tlu.platform"], importOptions = [ImportOption.DoNotIncludeTests::class])
class ArchitectureTest {
    @ArchTest
    val `domain is framework free`: ArchRule = noClasses().that().resideInAPackage("..domain..")
        .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..", "tools.jackson..", "com.fasterxml..", "org.hibernate..")

    @ArchTest
    val `domain does not know application, adapters or the API`: ArchRule = noClasses().that().resideInAPackage("..domain..")
        .should().dependOnClassesThat().resideInAnyPackage("..application..", "..adapter..", "ee.tlu.partnerservice.api..")

    @ArchTest
    val `application does not depend on adapters, web or persistence`: ArchRule = noClasses().that().resideInAPackage("..application..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "..adapter..", "ee.tlu.partnerservice.api..", "org.springframework.web..", "org.springframework.data..", "jakarta.persistence..",
        )

    @ArchTest
    val `generated API DTOs stay in the web adapters`: ArchRule = noClasses().that().resideOutsideOfPackages("..adapter.web..", "ee.tlu.partnerservice.api..")
        .should().dependOnClassesThat().resideInAPackage("ee.tlu.partnerservice.api..")

    @ArchTest
    val `modules do not reach into other modules' adapters`: ArchRule = noClasses().that().resideInAnyPackage("..partner..", "..agreement..", "..accountsync..")
        .should().dependOnClassesThat().resideInAnyPackage("..access.adapter..", "..identity.adapter..")

    @ArchTest
    val `the account sync module does not know the business modules`: ArchRule = noClasses().that().resideInAPackage("..accountsync..")
        .should().dependOnClassesThat().resideInAnyPackage("..partnerservice.access..", "..partnerservice.agreement..", "..partnerservice.partner..")

    @ArchTest
    val `the shared platform kernel is framework free`: ArchRule = noClasses().that().resideInAPackage("ee.tlu.platform.kernel..")
        .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..")
}
