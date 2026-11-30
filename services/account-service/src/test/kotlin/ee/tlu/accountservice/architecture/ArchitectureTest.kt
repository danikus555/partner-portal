package ee.tlu.accountservice.architecture

import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.junit.AnalyzeClasses
import com.tngtech.archunit.junit.ArchTest
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses

@AnalyzeClasses(packages = ["ee.tlu.accountservice"], importOptions = [ImportOption.DoNotIncludeTests::class])
class ArchitectureTest {
    @ArchTest
    val `domain is framework free`: ArchRule = noClasses().that().resideInAPackage("..domain..")
        .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta..", "tools.jackson..", "org.hibernate..")

    @ArchTest
    val `application does not depend on adapters or the API`: ArchRule = noClasses().that().resideInAPackage("..application..")
        .should().dependOnClassesThat().resideInAnyPackage("..adapter..", "ee.tlu.accountservice.api..", "jakarta.persistence..", "org.springframework.web..")

    @ArchTest
    val `the account service does not know the partner service`: ArchRule = noClasses().that().resideInAPackage("ee.tlu.accountservice..")
        .should().dependOnClassesThat().resideInAPackage("ee.tlu.partnerservice..")
}
