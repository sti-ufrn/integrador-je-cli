package br.ufrn.sti.je.cli;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTest {
    @Test
    void keepsHexagonalBoundariesAndNoServerRuntime() {
        var classes =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("br.ufrn.sti.je");
        noClasses()
                .that()
                .resideInAPackage("..domain..")
                .should()
                .dependOnClassesThat()
                .resideOutsideOfPackages("java..", "br.ufrn.sti.je.domain..")
                .check(classes);
        noClasses()
                .that()
                .resideInAPackage("..application..")
                .should()
                .dependOnClassesThat()
                .resideOutsideOfPackages(
                        "java..", "br.ufrn.sti.je.application..", "br.ufrn.sti.je.domain..")
                .check(classes);
        for (String adapter : new String[] {"source", "je", "state"}) {
            for (String other : new String[] {"source", "je", "state"}) {
                if (!adapter.equals(other)) {
                    noClasses()
                            .that()
                            .resideInAPackage("br.ufrn.sti.je.adapter.out." + adapter + "..")
                            .should()
                            .dependOnClassesThat()
                            .resideInAPackage("br.ufrn.sti.je.adapter.out." + other + "..")
                            .check(classes);
                }
            }
        }
        noClasses()
                .that()
                .resideInAPackage("..adapter.out..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("br.ufrn.sti.je.cli..")
                .check(classes);
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "jakarta.servlet..",
                        "org.springframework.web.servlet..",
                        "org.springframework.web.reactive..")
                .check(classes);
        slices().matching("br.ufrn.sti.je.(*)..").should().beFreeOfCycles().check(classes);
    }
}
