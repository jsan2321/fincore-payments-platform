package com.fincore.risk.unit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

/** Enforces hexagonal purity and zero-Spring constraint inside risk-core. */
class RiskArchitectureTest {

  private static final JavaClasses CLASSES =
      new ClassFileImporter()
          .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
          .importPackages("com.fincore.risk");

  @Test
  void domainHasNoAwsJacksonOrSpringDependencies() {
    noClasses()
        .that()
        .resideInAPackage("com.fincore.risk.domain..")
        .should()
        .dependOnClassesThat()
        .resideInAnyPackage(
            "software.amazon.awssdk..",
            "com.amazonaws..",
            "com.fasterxml.jackson..",
            "org.springframework..")
        .check(CLASSES);
  }

  @Test
  void entireServiceHasNoSpringDependencies() {
    noClasses()
        .should()
        .dependOnClassesThat()
        .resideInAPackage("org.springframework..")
        .check(CLASSES);
  }
}
