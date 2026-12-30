package co.com.corebank360;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Límites entre paquetes de negocio (ADR-005). A diferencia de ArchitectureTest, aquí una violación sí falla. */
class BusinessPackagesTest {
    private static final String ROOT = "co.com.corebank360.";
    private static final String[] BASE = {"java..", "reactor..", "org.reactivestreams.."};
    private static final JavaClasses DOMAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT + "model", ROOT + "usecase");

    @ParameterizedTest
    @ValueSource(strings = {"customer", "account", "transfer", "ledger", "idempotency", "event", "audit", "reconciliation"})
    void aBusinessPackageOnlyKnowsItselfAndShared(String name) {
        classes().that().resideInAPackage(ROOT + "model." + name + "..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        with(ROOT + "model." + name + "..", ROOT + "model.shared.."))
                .check(DOMAIN);
    }

    @Test
    void sharedKnowsNoBusinessPackage() {
        classes().that().resideInAPackage(ROOT + "model.shared..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(with(ROOT + "model.shared.."))
                .check(DOMAIN);
    }

    @Test
    void useCasesOnlyKnowTheModel() {
        classes().that().resideInAPackage(ROOT + "usecase..")
                .should().onlyDependOnClassesThat().resideInAnyPackage(with(ROOT + "usecase..", ROOT + "model.."))
                .check(DOMAIN);
    }

    private static String[] with(String... packages) {
        return java.util.stream.Stream.of(BASE, packages).flatMap(java.util.Arrays::stream).toArray(String[]::new);
    }
}
