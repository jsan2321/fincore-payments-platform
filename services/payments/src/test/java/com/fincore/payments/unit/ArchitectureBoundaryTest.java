package com.fincore.payments.unit;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/**
 * Enforces hexagonal layering (NFR-MNT-001) and the internal {@code accounts} module boundary so
 * Phase 4 service extraction stays mechanical (03-bounded-contexts-and-services.md).
 */
@AnalyzeClasses(
    packages = "com.fincore.payments",
    importOptions = ImportOption.DoNotIncludeTests.class)
public class ArchitectureBoundaryTest {

  @ArchTest
  static final ArchRule domain_has_no_framework_or_aws_dependencies =
      noClasses()
          .that()
          .resideInAPackage("..domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..",
              "software.amazon..",
              "java.sql..",
              "jakarta.servlet..",
              "tools.jackson..");

  @ArchTest
  static final ArchRule non_accounts_modules_never_import_accounts =
      noClasses()
          .that()
          .resideOutsideOfPackages("..accounts..", "..config..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..accounts..");
}
